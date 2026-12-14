package com.example.common.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 进程内缓存实现（默认，单机开发/演示用）
 *
 * <p>过期采用「读时惰性判断 + 写时顺带清理」，不额外起定时线程；重启后所有临时状态清空（开发环境可接受）。 多实例部署请把 {@code app.cache.type} 设为 {@code
 * redis}。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.cache.type", havingValue = "memory", matchIfMissing = true)
public class InMemoryCacheStore implements CacheStore {

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    private final LongSupplier clock;

    public InMemoryCacheStore() {
        this(System::currentTimeMillis);
    }

    /** 供单测注入可控时钟 */
    InMemoryCacheStore(LongSupplier clock) {
        this.clock = clock;
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        store.put(key, new Entry(value, expireAt(ttl)));
    }

    @Override
    public boolean putIfAbsent(String key, String value, Duration ttl) {
        Entry entry = new Entry(value, expireAt(ttl));
        Entry existing = store.putIfAbsent(key, entry);
        if (existing == null) {
            return true;
        }
        if (existing.isExpired(clock.getAsLong())) {
            // 已过期但尚未被清理：视作不存在，替换
            return store.replace(key, existing, entry);
        }
        return false;
    }

    @Override
    public Optional<String> get(String key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.isExpired(clock.getAsLong())) {
            store.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value);
    }

    @Override
    public Optional<String> getAndRemove(String key) {
        Entry entry = store.remove(key);
        if (entry == null || entry.isExpired(clock.getAsLong())) {
            return Optional.empty();
        }
        return Optional.of(entry.value);
    }

    @Override
    public boolean compareAndRemove(String key, String expected) {
        String target = expected == null ? "" : expected;
        boolean[] matched = {false};
        store.compute(
                key,
                (k, entry) -> {
                    if (entry == null || entry.isExpired(clock.getAsLong())) {
                        return null;
                    }
                    if (MessageDigest.isEqual(
                            entry.value.getBytes(StandardCharsets.UTF_8),
                            target.getBytes(StandardCharsets.UTF_8))) {
                        matched[0] = true;
                        return null;
                    }
                    return entry;
                });
        return matched[0];
    }

    @Override
    public void remove(String key) {
        store.remove(key);
    }

    @Override
    public long increment(String key, Duration ttl) {
        long now = clock.getAsLong();
        Entry entry =
                store.compute(
                        key,
                        (k, existing) -> {
                            if (existing == null || existing.isExpired(now)) {
                                return new Entry("1", now + ttl.toMillis());
                            }
                            long next = existing.counterValue() + 1;
                            return new Entry(Long.toString(next), existing.expireAt);
                        });
        return entry.counterValue();
    }

    @Override
    public Optional<Duration> ttl(String key) {
        Entry entry = store.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        long remaining = entry.expireAt - clock.getAsLong();
        return remaining > 0 ? Optional.of(Duration.ofMillis(remaining)) : Optional.empty();
    }

    private long expireAt(Duration ttl) {
        return clock.getAsLong() + ttl.toMillis();
    }

    /** 缓存条目：值 + 绝对过期时间（毫秒） */
    private record Entry(String value, long expireAt) {

        boolean isExpired(long now) {
            return expireAt <= now;
        }

        long counterValue() {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }

    /** 仅用于测试观察：当前条目数 */
    int size() {
        return store.size();
    }

    /** 仅用于测试：清空 */
    void clear() {
        store.clear();
    }
}
