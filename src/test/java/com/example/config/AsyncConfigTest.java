package com.example.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/** 异步日志线程必须能拿到提交线程的 TraceId，且执行完恢复现场 */
class AsyncConfigTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("TaskDecorator 把提交线程的 MDC 带进执行线程并恢复")
    void mdcTaskDecoratorPropagatesTraceId() {
        MDC.put("traceId", "trace-abc");
        AtomicReference<String> seen = new AtomicReference<>();
        Runnable decorated =
                new AsyncConfig.MdcTaskDecorator().decorate(() -> seen.set(MDC.get("traceId")));

        // 模拟“提交线程结束、执行线程运行”的时序
        MDC.clear();
        decorated.run();

        assertEquals("trace-abc", seen.get());
        assertNull(MDC.get("traceId"), "任务结束后应恢复执行线程原有（空）的 MDC");
    }
}
