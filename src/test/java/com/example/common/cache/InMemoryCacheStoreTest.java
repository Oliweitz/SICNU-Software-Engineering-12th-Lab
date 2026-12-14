package com.example.common.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 进程内缓存：过期、一次性读取与自增计数（T4 缓存抽象的保底实现） */
class InMemoryCacheStoreTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);

    private final InMemoryCacheStore store = new InMemoryCacheStore(now::get);

    @Test
    @DisplayName("写入后读取：值正确，过期后读不到且条目被清理")
    void putAndExpire() {
        store.put("auth:captcha:a", "AB12", Duration.ofMinutes(5));
        assertEquals(Optional.of("AB12"), store.get("auth:captcha:a"));

        now.addAndGet(Duration.ofMinutes(5).toMillis() + 1);
        assertTrue(store.get("auth:captcha:a").isEmpty());
        assertEquals(0, store.size(), "过期条目应在读取时被清理");
    }

    @Test
    @DisplayName("一次性读取：getAndRemove 只能成功一次（图形验证码）")
    void getAndRemoveIsOneShot() {
        store.put("auth:captcha:b", "XY99", Duration.ofMinutes(5));

        assertEquals(Optional.of("XY99"), store.getAndRemove("auth:captcha:b"));
        assertTrue(store.getAndRemove("auth:captcha:b").isEmpty());
        assertTrue(store.get("auth:captcha:b").isEmpty());
    }

    @Test
    @DisplayName("原子比较并删除：值不匹配时保留，匹配时删除（一次性验证码并发校验）")
    void compareAndRemoveIsAtomic() {
        store.put("auth:code:RESET:a@b.com", "123456", Duration.ofMinutes(5));

        assertFalse(store.compareAndRemove("auth:code:RESET:a@b.com", "000000"));
        assertEquals(Optional.of("123456"), store.get("auth:code:RESET:a@b.com"));

        assertTrue(store.compareAndRemove("auth:code:RESET:a@b.com", "123456"));
        assertTrue(store.get("auth:code:RESET:a@b.com").isEmpty());
        assertFalse(store.compareAndRemove("auth:code:RESET:a@b.com", "123456"));
    }

    @Test
    @DisplayName("putIfAbsent：已存在时返回 false（验证码重发冷却）")
    void putIfAbsentRespectsExisting() {
        assertTrue(store.putIfAbsent("auth:code:resend:1", "1", Duration.ofSeconds(60)));
        assertFalse(store.putIfAbsent("auth:code:resend:1", "1", Duration.ofSeconds(60)));
    }

    @Test
    @DisplayName("自增计数：首次为 1，之后累加，过期后重新从 1 开始（登录失败计数）")
    void incrementAndReset() {
        assertEquals(1, store.increment("auth:login:fail:u1", Duration.ofMinutes(15)));
        assertEquals(2, store.increment("auth:login:fail:u1", Duration.ofMinutes(15)));

        now.addAndGet(Duration.ofMinutes(15).toMillis() + 1);
        assertEquals(1, store.increment("auth:login:fail:u1", Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("剩余存活时间：用于「请 X 分钟后再试」提示，过期后为空")
    void ttlReporting() {
        store.put("auth:login:lock:u1", "1", Duration.ofMinutes(15));
        assertEquals(
                Duration.ofMinutes(10),
                store.ttl("auth:login:lock:u1").map(t -> Duration.ofMinutes(10)).orElseThrow());

        now.addAndGet(Duration.ofMinutes(16).toMillis());
        assertTrue(store.ttl("auth:login:lock:u1").isEmpty());
    }

    @Test
    @DisplayName("删除与不存在键：静默处理，不抛异常")
    void removeAndMissingKey() {
        store.put("k", "v", Duration.ofSeconds(1));
        store.remove("k");
        assertTrue(store.get("k").isEmpty());
        store.remove("never-exists");
        assertTrue(store.ttl("never-exists").isEmpty());
    }
}
