package com.example.common.cache;

import java.time.Duration;
import java.util.Optional;

/**
 * 统一缓存抽象（技术方案 T4）
 *
 * <p>认证过程中的临时状态（图形验证码、短信/邮箱验证码、登录失败计数）都放这里，通过 {@code app.cache.type} 切换实现：
 *
 * <ul>
 *   <li>{@code memory}（默认）：进程内 {@code ConcurrentHashMap}，单机开发足够，重启即清空
 *   <li>{@code redis}：多实例部署时共享，验证码与锁定状态在实例间一致
 * </ul>
 *
 * <p>只存字符串（验证码、计数），复杂结构由调用方序列化，保持接口与 Redis 命令一一对应。
 */
public interface CacheStore {

    /** 写入并设置过期时间（覆盖同名键） */
    void put(String key, String value, Duration ttl);

    /** 值为空时写入并返回 true，否则返回 false（用于「重发冷却」这类一次性占位） */
    boolean putIfAbsent(String key, String value, Duration ttl);

    /** 读取；不存在或已过期返回 empty */
    Optional<String> get(String key);

    /** 读取并删除（一次性验证码校验） */
    Optional<String> getAndRemove(String key);

    /**
     * 原子比较并删除：仅当当前值等于 expected 时删除并返回 true
     *
     * <p>用于一次性验证码校验，保证并发请求中只有一个能校验成功。
     */
    boolean compareAndRemove(String key, String expected);

    /** 删除；键不存在时静默 */
    void remove(String key);

    /** 自增计数（不存在则从 1 开始并设置过期时间），返回自增后的值 */
    long increment(String key, Duration ttl);

    /** 剩余存活时间；键不存在返回 empty（用于「请 X 分钟后再试」的提示） */
    Optional<Duration> ttl(String key);
}
