package com.example.common.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.PageResult;
import com.example.module.dict.dto.DictItemVO;
import com.example.module.resource.dto.QuestionBankVO;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 业务热点缓存策略：Cache-Aside、空值防穿透、锁防击穿、TTL 抖动防雪崩、事务后失效与降级 */
class HotDataCacheTest {

    private static final TypeReference<List<DictItemVO>> LIST_TYPE = new TypeReference<>() {};

    private static final TypeReference<DictItemVO> ITEM_TYPE = new TypeReference<>() {};

    private static final TypeReference<PageResult<QuestionBankVO>> PAGE_TYPE =
            new TypeReference<>() {};

    private final AtomicLong clock = new AtomicLong(1_000_000L);

    private final InMemoryCacheStore store = new InMemoryCacheStore(clock::get);

    private final HotCacheProperties properties = new HotCacheProperties();

    private final HotDataCache cache = new HotDataCache(store, new ObjectMapper(), properties);

    @Test
    @DisplayName("Cache-Aside：首次回源，第二次命中缓存，TTL 已设置")
    void cachesLoadedValue() {
        AtomicInteger loads = new AtomicInteger();
        List<DictItemVO> expected =
                List.of(DictItemVO.builder().value("math").label("数学").sortNo(1).build());
        java.util.function.Supplier<List<DictItemVO>> loader =
                () -> {
                    loads.incrementAndGet();
                    return expected;
                };

        List<DictItemVO> first = cache.getOrLoadStatic("cache:test:items", LIST_TYPE, loader);
        List<DictItemVO> second = cache.getOrLoadStatic("cache:test:items", LIST_TYPE, loader);

        assertEquals(1, loads.get(), "第二次读取应命中缓存，不再回源");
        assertEquals("math", first.get(0).getValue());
        assertEquals(first, second);
        assertTrue(store.ttl("cache:test:items").isPresent(), "命中缓存的键应带 TTL");
    }

    @Test
    @DisplayName("缓存穿透防护：空列表/空结果写入短 TTL 空值哨兵，后续请求不再回源")
    void cachesEmptyResultWithShortTtl() {
        AtomicInteger listLoads = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            List<DictItemVO> result =
                    cache.getOrLoadStatic(
                            "cache:test:empty-list",
                            LIST_TYPE,
                            () -> {
                                listLoads.incrementAndGet();
                                return List.of();
                            });
            assertTrue(result.isEmpty());
        }
        assertEquals(1, listLoads.get(), "空列表缓存后不应反复穿透到数据库");
        assertEquals(Optional.of("[]"), store.get("cache:test:empty-list"));
        Duration ttl = store.ttl("cache:test:empty-list").orElseThrow();
        assertTrue(
                !ttl.isNegative() && ttl.compareTo(properties.getEmptyTtl()) <= 0,
                "空值缓存 TTL 应使用较短的 empty-ttl：" + ttl);

        AtomicInteger nullLoads = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            DictItemVO result =
                    cache.getOrLoadStatic(
                            "cache:test:null",
                            ITEM_TYPE,
                            () -> {
                                nullLoads.incrementAndGet();
                                return null;
                            });
            assertNull(result);
        }
        assertEquals(1, nullLoads.get(), "null 结果同样应被空值哨兵缓存");
        assertEquals(Optional.of(HotDataCache.EMPTY_MARKER), store.get("cache:test:null"));
    }

    @Test
    @DisplayName("缓存雪崩防护：TTL 按 key 哈希做 ±20% 确定性抖动，不同 key 过期时间错开")
    void ttlJitterIsBoundedAndDeterministic() {
        Duration base = Duration.ofSeconds(60);
        long min = (long) (base.toMillis() * 0.8);
        long max = (long) Math.ceil(base.toMillis() * 1.2);
        long first = cache.jitteredMillis("cache:key:a", base);
        long again = cache.jitteredMillis("cache:key:a", base);
        long second = cache.jitteredMillis("cache:key:b", base);

        assertEquals(first, again, "同一 key 的 TTL 抖动应确定（便于测试与排查）");
        assertTrue(first >= min && first <= max, "抖动后 TTL 应在 ±20% 范围内：" + first);
        assertTrue(second >= min && second <= max);
        assertTrue(first != second, "不同 key 的 TTL 应错开，避免集中过期");
    }

    @Test
    @DisplayName("缓存击穿防护：热点 key 过期时并发请求只允许一个线程回源，其余等待缓存")
    void concurrentMissLoadsOnlyOnce() throws Exception {
        properties.setLockWaitMillis(1500);
        properties.setLockPollMillis(10);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        List<Future<DictItemVO>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return cache.getOrLoadStatic(
                                            "cache:test:concurrent",
                                            ITEM_TYPE,
                                            () -> {
                                                loads.incrementAndGet();
                                                try {
                                                    Thread.sleep(80);
                                                } catch (InterruptedException e) {
                                                    Thread.currentThread().interrupt();
                                                }
                                                return DictItemVO.builder()
                                                        .value("v1")
                                                        .label("标签")
                                                        .build();
                                            });
                                }));
            }
            start.countDown();
            for (Future<DictItemVO> future : futures) {
                assertNotNull(future.get(5, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, loads.get(), "互斥重建锁应保证同一热点只回源数据库一次");
    }

    @Test
    @DisplayName("缓存击穿防护：热点 key 过期时复用已有锁信号，等待超时后降级直查数据库")
    void fallsBackWhenRebuildLockAlreadyHeld() {
        properties.setLockWaitMillis(30);
        properties.setLockPollMillis(5);
        store.put("cache:test:hot:lock", "another-worker", Duration.ofSeconds(5));
        AtomicInteger loads = new AtomicInteger();

        DictItemVO result =
                cache.getOrLoadStatic(
                        "cache:test:hot",
                        ITEM_TYPE,
                        () -> {
                            loads.incrementAndGet();
                            return DictItemVO.builder().value("v1").label("标签").build();
                        });

        assertNotNull(result);
        assertEquals(1, loads.get(), "未拿到重建锁时应等待后降级回源，而不是一直挂起");
    }

    @Test
    @DisplayName("缓存与数据库同步：evictAfterCommit 在事务提交后才删除缓存键")
    void evictAfterCommitRunsOnlyAfterCommit() {
        cache.getOrLoadStatic(
                "cache:test:evict",
                ITEM_TYPE,
                () -> DictItemVO.builder().value("v1").label("标签").build());
        assertTrue(store.get("cache:test:evict").isPresent());

        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.evictAfterCommit("cache:test:evict");
            assertTrue(store.get("cache:test:evict").isPresent(), "事务未提交前不应删除缓存，避免并发读把旧值写回");
            for (TransactionSynchronization synchronization :
                    TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
            }
            assertTrue(store.get("cache:test:evict").isEmpty(), "事务提交后应删除缓存键");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("查询热点版本号：版本递增后新查询落到新缓存键，旧键按 TTL 过期")
    void versionBumpSwitchesCacheKeySpace() {
        String versionKey = "cache:test:version";
        assertEquals(0L, cache.version(versionKey));
        cache.bumpVersionAfterCommit(versionKey);
        assertEquals(1L, cache.version(versionKey));
        cache.bumpVersionAfterCommit(versionKey);
        assertEquals(2L, cache.version(versionKey));
        assertTrue(store.ttl(versionKey).isPresent(), "版本号键应带长 TTL，避免无限增长后误重置");
    }

    @Test
    @DisplayName("缓存层故障降级：Redis 抛异常时直接回源数据库，不中断业务")
    void degradesWhenCacheStoreFails() {
        CacheStore failing =
                new CacheStore() {
                    @Override
                    public void put(String key, String value, Duration ttl) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public boolean putIfAbsent(String key, String value, Duration ttl) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public Optional<String> get(String key) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public Optional<String> getAndRemove(String key) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public boolean compareAndRemove(String key, String expected) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public void remove(String key) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public long increment(String key, Duration ttl) {
                        throw new IllegalStateException("redis down");
                    }

                    @Override
                    public Optional<Duration> ttl(String key) {
                        throw new IllegalStateException("redis down");
                    }
                };
        HotDataCache degraded = new HotDataCache(failing, new ObjectMapper(), properties);
        AtomicInteger loads = new AtomicInteger();

        DictItemVO result =
                degraded.getOrLoadStatic(
                        "cache:test:degraded",
                        ITEM_TYPE,
                        () -> {
                            loads.incrementAndGet();
                            return DictItemVO.builder().value("v1").label("标签").build();
                        });

        assertEquals("v1", result.getValue());
        assertEquals(1, loads.get());
    }

    @Test
    @DisplayName("总开关关闭时查询直通数据库；带 LocalDateTime 的分页结果可无损往返缓存")
    void disabledBypassesCacheAndPageResultRoundTrips() {
        properties.setEnabled(false);
        AtomicInteger loads = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            cache.getOrLoadQuery(
                    "cache:test:page:disabled",
                    PAGE_TYPE,
                    page -> page.getRecords().isEmpty(),
                    () -> {
                        loads.incrementAndGet();
                        return pageResult();
                    });
        }
        assertEquals(2, loads.get(), "总开关关闭时不应使用缓存");
        assertTrue(store.get("cache:test:page:disabled").isEmpty());

        properties.setEnabled(true);
        PageResult<QuestionBankVO> first =
                cache.getOrLoadQuery(
                        "cache:test:page:enabled",
                        PAGE_TYPE,
                        page -> page.getRecords().isEmpty(),
                        this::pageResult);
        PageResult<QuestionBankVO> second =
                cache.getOrLoadQuery(
                        "cache:test:page:enabled",
                        PAGE_TYPE,
                        page -> page.getRecords().isEmpty(),
                        this::pageResult);

        assertEquals(1, first.getTotal());
        assertEquals(
                LocalDateTime.of(2026, 12, 21, 10, 30, 0),
                second.getRecords().get(0).getCreatedAt());
        assertEquals("题目内容", second.getRecords().get(0).getContent());
    }

    private PageResult<QuestionBankVO> pageResult() {
        QuestionBankVO question =
                QuestionBankVO.builder()
                        .id(1L)
                        .subject("math")
                        .stage("primary")
                        .type("TRIAL")
                        .content("题目内容")
                        .createdAt(LocalDateTime.of(2026, 12, 21, 10, 30, 0))
                        .build();
        return new PageResult<>(1L, List.of(question));
    }
}
