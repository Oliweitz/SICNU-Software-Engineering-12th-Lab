package com.example.module.evaluate.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 远程评测客户端的降级编排与指标（技术方案 §3.1 阶段 2/4：远程失败回退本地 + 指标观测） */
class RemoteEvaluationClientTest {

    private final TrialContext context =
            TrialContext.builder().taskId(9L).scriptText("试讲稿").build();

    private final EvaluationResult fallbackResult = resultOf(80.0);

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    @Test
    @DisplayName("远程成功：直接使用远程结果，不触发本地回退，并记录 success 指标")
    void usesRemoteResult() {
        EvaluationResult remote = resultOf(92.5);
        RemoteEvaluationClient client =
                new RemoteEvaluationClient(
                        ctx -> remote, fixedLocal(fallbackResult), properties(true), meterRegistry);

        assertSame(remote, client.evaluate(context));
        assertEquals(
                1.0,
                meterRegistry
                        .get("evaluation.remote.requests")
                        .tag("outcome", "success")
                        .counter()
                        .count());
        assertTrue(meterRegistry.get("evaluation.remote.duration").timer().count() == 1);
    }

    @Test
    @DisplayName("远程异常：回退本地规则评测，提交链路不受影响，并记录 fallback 指标")
    void fallsBackOnFailure() {
        RemoteEvaluationClient client =
                new RemoteEvaluationClient(
                        ctx -> {
                            throw new BizException(ResultCode.INTERNAL_ERROR, "评测服务不可用");
                        },
                        fixedLocal(fallbackResult),
                        properties(true),
                        meterRegistry);

        EvaluationResult result = client.evaluate(context);

        assertSame(fallbackResult, result);
        assertEquals(80.0, result.getTotalScore(), 0.01);
        assertEquals(
                1.0,
                meterRegistry
                        .get("evaluation.remote.requests")
                        .tag("outcome", "fallback")
                        .counter()
                        .count());
    }

    @Test
    @DisplayName("关闭 fallback（联调排查）：远程异常直接抛出，不掩盖故障，并记录 failure 指标")
    void propagatesWhenFallbackDisabled() {
        RemoteEvaluationClient client =
                new RemoteEvaluationClient(
                        ctx -> {
                            throw new IllegalStateException("connection refused");
                        },
                        fixedLocal(fallbackResult),
                        properties(false),
                        meterRegistry);

        assertThrows(IllegalStateException.class, () -> client.evaluate(context));
        assertEquals(
                1.0,
                meterRegistry
                        .get("evaluation.remote.requests")
                        .tag("outcome", "failure")
                        .counter()
                        .count());
    }

    private EvaluateRemoteProperties properties(boolean fallback) {
        EvaluateRemoteProperties properties = new EvaluateRemoteProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://127.0.0.1:8081");
        properties.setFallback(fallback);
        return properties;
    }

    private LocalEvaluationClient fixedLocal(EvaluationResult result) {
        return new LocalEvaluationClient(null) {
            @Override
            public EvaluationResult evaluate(TrialContext ctx) {
                return result;
            }
        };
    }

    private EvaluationResult resultOf(double total) {
        return EvaluationResult.builder()
                .totalScore(total)
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.CONTENT.getKey())
                                        .name(Dimension.CONTENT.getName())
                                        .score(total)
                                        .weight(25)
                                        .build()))
                .issues(List.of())
                .build();
    }
}
