package com.example.gatewayservice.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 网关过滤器纯逻辑：TraceId 解析、路由映射、限流器与阈值解析 */
class GatewayFiltersTest {

    @Test
    @DisplayName("TraceId：优先合法 X-Trace-Id，其次 W3C traceparent，否则生成 32 位十六进制")
    void resolvesTraceId() {
        assertEquals("trace-abc_123", TraceRoutingFilter.resolveTraceId("trace-abc_123", null));

        String fromTraceparent =
                TraceRoutingFilter.resolveTraceId(
                        "bad trace id", "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01");
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", fromTraceparent);

        String generated = TraceRoutingFilter.resolveTraceId(null, null);
        assertTrue(generated.matches("[0-9a-f]{32}"), generated);

        String invalid =
                TraceRoutingFilter.resolveTraceId(
                        "x".repeat(100), "00-00000000000000000000000000000000-00f067aa0ba902b7-01");
        assertTrue(invalid.matches("[0-9a-f]{32}"), "非法 header 与全 0 trace-id 都应回退生成");
    }

    @Test
    @DisplayName("路由 id 到 Nacos 服务名映射")
    void mapsRouteToService() {
        assertEquals("evaluation-service", TraceRoutingFilter.serviceNameOf("evaluation-service"));
        assertEquals("monolith-service", TraceRoutingFilter.serviceNameOf("monolith-service"));
        assertEquals("monolith-service", TraceRoutingFilter.serviceNameOf("monolith-ws"));
        assertNull(TraceRoutingFilter.serviceNameOf("unknown"));
        assertNull(TraceRoutingFilter.serviceNameOf(null));
    }

    @Test
    @DisplayName("固定窗口限流：同秒超过阈值拒绝，跨秒重置，0 表示不限制")
    void fixedWindowLimiterWorks() {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter();

        assertTrue(limiter.tryAcquire("evaluation", 2, 1_000));
        assertTrue(limiter.tryAcquire("evaluation", 2, 1_100));
        assertFalse(limiter.tryAcquire("evaluation", 2, 1_200), "同秒第 3 次应被限流");
        assertTrue(limiter.tryAcquire("evaluation", 2, 2_000), "跨秒后窗口重置");
        assertTrue(limiter.tryAcquire("evaluation", 0, 2_001), "0 表示不限制");
        assertTrue(limiter.tryAcquire("other", 1, 2_002), "不同 key 互不影响");
    }

    @Test
    @DisplayName("限流阈值解析：非法/负数/空视为 0（不限制）")
    void parsesQps() {
        assertEquals(2, RateLimitFilter.parseQps("2"));
        assertEquals(5, RateLimitFilter.parseQps(" 5 "));
        assertEquals(0, RateLimitFilter.parseQps("0"));
        assertEquals(0, RateLimitFilter.parseQps("-3"));
        assertEquals(0, RateLimitFilter.parseQps("abc"));
        assertEquals(0, RateLimitFilter.parseQps(""));
        assertEquals(0, RateLimitFilter.parseQps(null));
    }
}
