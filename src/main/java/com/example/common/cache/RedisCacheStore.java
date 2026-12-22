package com.example.common.cache;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Redis 缓存实现（{@code app.cache.type=redis}，多实例部署用）
 *
 * <p>键设计统一加业务前缀（由调用方传入，如 {@code auth:captcha:xxx}），值统一为字符串； 过期时间交给 Redis 的 {@code
 * EX}，不依赖应用进程，实例重启后验证码与锁定状态仍然有效。
 *
 * <p>Redis 不可用时**直接抛出异常**而不是静默降级：认证状态静默丢失会导致「验证码永远校验失败」这类难排查问题， 让故障显性化更安全；需要降级时把 {@code
 * app.cache.type} 切回 {@code memory}。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.cache.type", havingValue = "redis")
public class RedisCacheStore implements CacheStore {

    /*
     * 代码导读（认证缓存的 Redis 实现）：
     * - CacheStore 的 Redis 实现，只在 app.cache.type=redis 时装配；默认由内存实现兜底；
     * - 图形验证码用 getAndRemove（GETDEL）保证一次消费；短信/邮箱验证码用 Lua 比较并删除；
     * - Lua 把“比较 + 删除”放在 Redis 单线程中原子执行，避免并发请求同时消费同一验证码；
     * - increment 首次自增时设置 TTL，供登录失败计数；重发冷却使用 putIfAbsent 占位；
     * - 只存字符串，命令与 CacheStore 方法一一对应，便于在答辩时对照 Redis 命令说明。
     */
    /** 原子比较并删除（Lua 在 Redis 端单线程执行，保证并发下只有一个请求校验成功） */
    private static final DefaultRedisScript<Long> COMPARE_AND_REMOVE_SCRIPT =
            new DefaultRedisScript<>(
                    "if redis.call('get', KEYS[1]) == ARGV[1] then "
                            + "redis.call('del', KEYS[1]) return 1 else return 0 end",
                    Long.class);

    private final StringRedisTemplate redisTemplate;

    public RedisCacheStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        log.info("认证缓存使用 Redis 实现（app.cache.type=redis）");
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    @Override
    public boolean putIfAbsent(String key, String value, Duration ttl) {
        Boolean ok = redisTemplate.opsForValue().setIfAbsent(key, value, ttl);
        return Boolean.TRUE.equals(ok);
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(key));
    }

    @Override
    public Optional<String> getAndRemove(String key) {
        // Spring Data Redis 3.x 提供 GETDEL 语义；低版本回退为「读 + 删」
        return Optional.ofNullable(redisTemplate.opsForValue().getAndDelete(key));
    }

    @Override
    public boolean compareAndRemove(String key, String expected) {
        Long result =
                redisTemplate.execute(
                        COMPARE_AND_REMOVE_SCRIPT, List.of(key), expected == null ? "" : expected);
        return result != null && result == 1L;
    }

    @Override
    public void remove(String key) {
        redisTemplate.delete(key);
    }

    @Override
    public long increment(String key, Duration ttl) {
        Long value = redisTemplate.opsForValue().increment(key);
        if (value != null && value == 1L) {
            // 首次自增时设置过期时间，保证计数窗口有限
            redisTemplate.expire(key, ttl);
        }
        return value == null ? 0L : value;
    }

    @Override
    public Optional<Duration> ttl(String key) {
        Long millis = redisTemplate.getExpire(key, java.util.concurrent.TimeUnit.MILLISECONDS);
        return millis == null || millis <= 0
                ? Optional.empty()
                : Optional.of(Duration.ofMillis(millis));
    }
}
