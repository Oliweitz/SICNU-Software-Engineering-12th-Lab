package com.example.module.user.service.impl;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.cache.CacheStore;
import com.example.config.AuthProperties;
import com.example.module.user.service.LoginAttemptService;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 登录失败锁定实现（{@link CacheStore} 计数，单机为内存、多实例为 Redis）
 *
 * <p>两个键：{@code auth:login:fail:{username}} 为失败计数（TTL = 锁定窗口）， {@code auth:login:lock:{username}}
 * 为锁定标记（TTL = 锁定时长）。 对「不存在的用户名」同样计数，避免通过锁定行为反推账号是否存在；登录成功后清零。
 */
@Service
@RequiredArgsConstructor
public class LoginAttemptServiceImpl implements LoginAttemptService {

    /*
     * 代码导读（登录失败锁定）：
     * - 失败计数存 auth:login:fail:{username}，每次 increment 时设置同一窗口 TTL；
     * - 达到阈值后写 auth:login:lock:{username}，并清掉 fail 计数；
     * - checkLocked() 用 ttl() 计算剩余锁定分钟；登录成功后 reset() 清空计数和锁；
     * - 用户名统一 trim + 小写，避免大小写或空格绕过失败计数。
     */
    /** 失败计数键前缀 */
    private static final String FAIL_PREFIX = "auth:login:fail:";

    /** 锁定标记键前缀 */
    private static final String LOCK_PREFIX = "auth:login:lock:";

    private final AuthProperties authProperties;

    private final CacheStore cacheStore;

    @Override
    public void checkLocked(String username) {
        Optional<Duration> remaining = cacheStore.ttl(LOCK_PREFIX + key(username));
        if (remaining.isPresent()) {
            long remainMinutes = Math.max(1, (remaining.get().toMillis() + 59_999) / 60_000);
            throw new BizException(
                    ResultCode.UNAUTHORIZED, "登录失败次数过多，请 " + remainMinutes + " 分钟后再试");
        }
    }

    @Override
    public void recordFailure(String username) {
        String normalized = key(username);
        AuthProperties.Login config = authProperties.getLogin();
        Duration lockDuration = Duration.ofMinutes(config.getLockMinutes());

        long failures = cacheStore.increment(FAIL_PREFIX + normalized, lockDuration);
        if (failures >= config.getMaxFailures()) {
            // 达到阈值：置锁定标记（与计数同窗口），并把计数清零，避免解锁瞬间再次触发
            cacheStore.put(LOCK_PREFIX + normalized, "1", lockDuration);
            cacheStore.remove(FAIL_PREFIX + normalized);
        }
    }

    @Override
    public void reset(String username) {
        String normalized = key(username);
        cacheStore.remove(FAIL_PREFIX + normalized);
        cacheStore.remove(LOCK_PREFIX + normalized);
    }

    private String key(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }
}
