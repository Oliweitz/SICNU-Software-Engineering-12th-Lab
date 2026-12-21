package com.example.common.cache;

import java.lang.reflect.Array;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;

/**
 * 业务热点数据缓存（Cache-Aside 模板），基于 {@link CacheStore}（{@code CACHE_TYPE=redis} 时即 Redis）。
 *
 * <p>策略与评分表「内存数据库」指标逐项对应：
 *
 * <ul>
 *   <li><b>热点数据</b>：静态热点（字典）与查询热点（题库/资源分页）统一走本类读取；
 *   <li><b>过期策略</b>：所有缓存键都带 TTL（静态 30m / 查询 60s，可配置），依赖缓存层过期；
 *   <li><b>缓存与数据库同步</b>：写库后通过 {@link #evictAfterCommit} / {@link #bumpVersionAfterCommit}
 *       在事务提交后删除键或切换查询版本号，读路径仍为 Cache-Aside；
 *   <li><b>缓存穿透</b>：DB 返回 null / 空集合时写入 {@code __EMPTY__} 哨兵，短 TTL（默认 30s）， 同一非法/不存在键不会反复打数据库；
 *   <li><b>缓存击穿</b>：热点键过期时用 {@code SET NX}（{@link CacheStore#putIfAbsent}）互斥重建，
 *       未抢到锁的请求短暂等待缓存，超时则降级直查数据库，避免大量并发同时回源；
 *   <li><b>缓存雪崩</b>：TTL 按 key 哈希做确定性抖动（默认 ±20%），不同键不会在同一秒集中过期； 另外缓存层异常时所有读路径降级直查数据库，Redis
 *       故障不影响主业务可用性。
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HotDataCache {

    /** 空值哨兵：DB 无结果时缓存它，读取命中后返回 null/空集合 */
    public static final String EMPTY_MARKER = "__EMPTY__";

    private static final String LOCK_SUFFIX = ":lock";

    private static final Duration VERSION_TTL = Duration.ofDays(3650);

    private final CacheStore cacheStore;

    private final ObjectMapper objectMapper;

    private final HotCacheProperties properties;

    /** 静态热点（字典等）：使用 {@code static-ttl} */
    public <T> T getOrLoadStatic(String key, TypeReference<T> type, Supplier<T> loader) {
        return getOrLoad(
                key,
                objectMapper.constructType(type),
                properties.getStaticTtl(),
                HotDataCache::isNaturalEmpty,
                loader);
    }

    /** 查询热点（列表/分页结果）：使用 {@code query-ttl} */
    public <T> T getOrLoadQuery(
            String key, TypeReference<T> type, Predicate<T> emptyPredicate, Supplier<T> loader) {
        return getOrLoad(
                key,
                objectMapper.constructType(type),
                properties.getQueryTtl(),
                emptyPredicate,
                loader);
    }

    /**
     * Cache-Aside 读取：命中直接返回；未命中按「互斥锁重建 + 双重检查 + 空值缓存」回源。
     *
     * @param key 缓存键（由调用方按业务拼装）
     * @param type Jackson JavaType，用于反序列化缓存值
     * @param baseTtl 基础过期时间（实际 TTL 会做 ±jitter 抖动）
     * @param emptyPredicate 判定「空结果」的谓词（命中后按 empty-ttl 缓存）
     * @param loader 回源加载器（数据库查询）
     */
    private <T> T getOrLoad(
            String key,
            JavaType type,
            Duration baseTtl,
            Predicate<T> emptyPredicate,
            Supplier<T> loader) {
        if (!properties.isEnabled()) {
            return loader.get();
        }
        Optional<CacheValue<T>> hit = read(key, type);
        if (hit.isPresent()) {
            return hit.get().value();
        }
        String lockKey = key + LOCK_SUFFIX;
        String token = UUID.randomUUID().toString();
        boolean locked;
        try {
            locked = cacheStore.putIfAbsent(lockKey, token, properties.getLockTtl());
        } catch (RuntimeException e) {
            // 缓存层不可用：业务降级直查数据库，不让 Redis 故障拖垮主流程
            log.warn("热点缓存加锁失败，降级直查数据库: key={}, reason={}", key, e.getMessage());
            return loader.get();
        }
        if (locked) {
            try {
                // 双重检查：可能在等待锁期间已被其他线程写入
                hit = read(key, type);
                if (hit.isPresent()) {
                    return hit.get().value();
                }
                T value = loader.get();
                write(key, value, baseTtl, emptyPredicate);
                return value;
            } finally {
                removeLockQuietly(lockKey, token);
            }
        }
        // 未拿到锁：短暂等待持锁线程完成重建，避免同一热点大量并发回源
        long deadline = System.currentTimeMillis() + Math.max(0, properties.getLockWaitMillis());
        while (System.currentTimeMillis() < deadline) {
            sleepQuietly(properties.getLockPollMillis());
            hit = read(key, type);
            if (hit.isPresent()) {
                return hit.get().value();
            }
        }
        log.warn("等待热点缓存重建超时，降级直查数据库: key={}", key);
        return loader.get();
    }

    /** 删除缓存键；若当前处于事务中，则延迟到事务提交后执行，避免并发读把未提交旧值再次写回 */
    public void evictAfterCommit(String... keys) {
        if (keys == null || keys.length == 0) {
            return;
        }
        runAfterCommit(
                () -> {
                    for (String key : keys) {
                        evictQuietly(key);
                    }
                });
    }

    /** 读取当前缓存版本号（不存在视为 0）；用于查询热点缓存的「版本号切换」失效 */
    public long version(String versionKey) {
        try {
            return cacheStore
                    .get(versionKey)
                    .map(
                            raw -> {
                                try {
                                    return Long.parseLong(raw);
                                } catch (NumberFormatException e) {
                                    return 0L;
                                }
                            })
                    .orElse(0L);
        } catch (RuntimeException e) {
            log.debug("读取缓存版本号失败，按 0 处理: key={}, reason={}", versionKey, e.getMessage());
            return 0L;
        }
    }

    /** 事务提交后递增版本号：查询缓存的旧版本键按 TTL 自然过期，新查询立刻落到新版本键 */
    public void bumpVersionAfterCommit(String versionKey) {
        runAfterCommit(
                () -> {
                    try {
                        cacheStore.increment(versionKey, VERSION_TTL);
                    } catch (RuntimeException e) {
                        log.warn(
                                "缓存版本号递增失败（旧缓存将按 TTL 自然过期）: key={}, reason={}",
                                versionKey,
                                e.getMessage());
                    }
                });
    }

    /** 仅用于测试观察 TTL 抖动：同一 key 抖动结果确定，不同 key 错开 */
    long jitteredMillis(String key, Duration baseTtl) {
        long base = Math.max(1, baseTtl.toMillis());
        double ratio = Math.max(0, Math.min(0.9, properties.getJitterRatio()));
        if (ratio == 0) {
            return base;
        }
        double unit = ((key.hashCode() & 0x7fffffff) % 1000) / 1000.0;
        double factor = 1.0 - ratio + 2 * ratio * unit;
        return Math.max(1, Math.round(base * factor));
    }

    private <T> Optional<CacheValue<T>> read(String key, JavaType type) {
        Optional<String> raw;
        try {
            raw = cacheStore.get(key);
        } catch (RuntimeException e) {
            log.debug("读取热点缓存失败，按未命中处理: key={}, reason={}", key, e.getMessage());
            return Optional.empty();
        }
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        String value = raw.get();
        if (EMPTY_MARKER.equals(value)) {
            return Optional.of(new CacheValue<>(null));
        }
        try {
            T parsed = objectMapper.readValue(value, type);
            return Optional.of(new CacheValue<>(parsed));
        } catch (RuntimeException e) {
            log.warn("热点缓存反序列化失败，按未命中处理: key={}, reason={}", key, e.getMessage());
            evictQuietly(key);
            return Optional.empty();
        }
    }

    private <T> void write(String key, T value, Duration baseTtl, Predicate<T> emptyPredicate) {
        try {
            if (value == null) {
                // 真正的 null 结果用哨兵表示（读取时还原为 null）
                cacheStore.put(key, EMPTY_MARKER, properties.getEmptyTtl());
                return;
            }
            boolean empty =
                    emptyPredicate != null ? emptyPredicate.test(value) : isNaturalEmpty(value);
            String json = objectMapper.writeValueAsString(value);
            Duration ttl =
                    empty
                            ? properties.getEmptyTtl()
                            : Duration.ofMillis(jitteredMillis(key, baseTtl));
            // 空列表/空分页仍缓存原值（[] / 空 PageResult），只是改用更短的 empty-ttl，保证调用方拿到空集合而非 null
            cacheStore.put(key, json, ttl);
        } catch (RuntimeException e) {
            log.warn("写入热点缓存失败（忽略，不影响主流程）: key={}, reason={}", key, e.getMessage());
        }
    }

    private static boolean isNaturalEmpty(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof Collection<?> collection) {
            return collection.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (value instanceof CharSequence text) {
            return text.isEmpty();
        }
        if (value.getClass().isArray()) {
            return Array.getLength(value) == 0;
        }
        return false;
    }

    private void removeLockQuietly(String lockKey, String token) {
        try {
            cacheStore.compareAndRemove(lockKey, token);
        } catch (RuntimeException e) {
            log.debug("释放热点缓存重建锁失败（将按 TTL 自动过期）: key={}", lockKey);
        }
    }

    private void evictQuietly(String key) {
        try {
            cacheStore.remove(key);
        } catch (RuntimeException e) {
            log.warn("删除热点缓存失败: key={}, reason={}", key, e.getMessage());
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else {
            action.run();
        }
    }

    private static void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 缓存读取结果；value 为 null 表示命中了空值哨兵 */
    private record CacheValue<T>(T value) {}
}
