package com.example.module.log.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 链路标识解析：合法透传、W3C 兼容、拒绝日志注入 */
class TraceIdFilterTest {

    @Test
    @DisplayName("合法的 X-Trace-Id 原样透传（去除首尾空白）")
    void keepsSafeIncomingTraceId() {
        assertEquals("abc-123", TraceIdFilter.resolveTraceId(" abc-123 ", null));
    }

    @Test
    @DisplayName("带换行等控制字符的 TraceId 会被拒绝并重新生成")
    void rejectsLogInjection() {
        String traceId = TraceIdFilter.resolveTraceId("evil\nINFO fake-log-line", null);

        assertFalse(traceId.contains("\n"));
        assertTrue(traceId.matches("[0-9a-f]{32}"), "非法输入应回退为 32 位随机 TraceId");
    }

    @Test
    @DisplayName("无 X-Trace-Id 时复用 W3C traceparent 的 trace-id")
    void usesW3cTraceParent() {
        assertEquals(
                "4bf92f3577b34da6a3ce929d0e0e4736",
                TraceIdFilter.resolveTraceId(
                        null, "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01"));
    }

    @Test
    @DisplayName("全 0 的 traceparent 视为非法并重新生成")
    void ignoresInvalidTraceParent() {
        String traceId =
                TraceIdFilter.resolveTraceId(
                        null, "00-00000000000000000000000000000000-00f067aa0ba902b7-01");

        assertTrue(traceId.matches("[0-9a-f]{32}"));
        assertFalse(traceId.chars().allMatch(c -> c == '0'));
    }
}
