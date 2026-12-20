package com.example.gatewayservice.filter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 固定窗口限流器（按 key 每秒限额，纯逻辑便于单测）
 *
 * <p>{@code limitPerSecond <= 0} 表示不限制；窗口按自然秒（{@code nowMillis / 1000}）切换。
 */
public class FixedWindowRateLimiter {

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /** 使用系统时钟尝试获取令牌 */
    public boolean tryAcquire(String key, int limitPerSecond) {
        return tryAcquire(key, limitPerSecond, System.currentTimeMillis());
    }

    /** 使用指定毫秒时间戳尝试获取令牌（便于单测） */
    public boolean tryAcquire(String key, int limitPerSecond, long nowMillis) {
        if (limitPerSecond <= 0) {
            return true;
        }
        long second = nowMillis / 1000;
        Window window =
                windows.compute(
                        key,
                        (name, previous) ->
                                previous == null || previous.second != second
                                        ? new Window(second, 1)
                                        : new Window(second, previous.count + 1));
        return window.count <= limitPerSecond;
    }

    private record Window(long second, int count) {}
}
