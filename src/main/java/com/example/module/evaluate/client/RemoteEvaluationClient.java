package com.example.module.evaluate.client;

import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 远程评测客户端：调用独立评测服务，失败时按配置**自动回退本地规则评测**（技术方案 §3.1 阶段 2）
 *
 * <p>降级语义与评测引擎一致：远程不可用不影响「提交试讲 → 出报告」的核心闭环， 只是本次报告退化为纯规则评测（`evaluator_type=RULE`），并在日志里留下 WARN
 * 便于排查。
 *
 * <p>可观测性（阶段 4）：记录 {@code evaluation.remote.requests{outcome=success|failure|fallback}} 计数与 {@code
 * evaluation.remote.duration{outcome=...}} 耗时计时器，可在 {@code /actuator/prometheus} 与指标端点查看。
 *
 * <p>之所以给 {@code @Primary}：当 {@code app.evaluate.remote.enabled=true} 时容器里存在两个 {@link
 * EvaluationClient}（本地 + 远程），业务注入需要优先拿到远程实现。
 */
@Slf4j
@Primary
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.evaluate.remote.enabled", havingValue = "true")
public class RemoteEvaluationClient implements EvaluationClient {

    /*
     * 代码导读（远程评测客户端）：
     * - 仅 app.evaluate.remote.enabled=true 时装配；容器里同时存在本地实现，@Primary 保证业务注入本类；
     * - evaluate(): 调 transport；异常时 fallback=true 回退本机本地评测，fallback=false 原样抛出用于联调；
     * - success / failure / fallback 三种结果都会写入 Micrometer 指标（请求数与耗时）；
     * - 业务只依赖 EvaluationClient 接口，不关心当前是本地还是远程实现。
     */
    private final RemoteEvaluationTransport transport;

    private final LocalEvaluationClient localFallback;

    private final EvaluateRemoteProperties properties;

    private final MeterRegistry meterRegistry;

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        Objects.requireNonNull(ctx, "TrialContext 不能为空");
        long start = System.nanoTime();
        try {
            EvaluationResult result = transport.evaluate(ctx);
            record("success", start);
            return result;
        } catch (RuntimeException e) {
            if (!properties.isFallback()) {
                // 联调模式：失败即暴露，避免「看起来正常但其实一直在回退」
                record("failure", start);
                throw e;
            }
            record("fallback", start);
            log.warn("远程评测服务不可用，本次回退本地规则评测：taskId={}, reason={}", ctx.getTaskId(), e.getMessage());
            return localFallback.evaluate(ctx);
        }
    }

    private void record(String outcome, long startNanos) {
        meterRegistry.counter("evaluation.remote.requests", "outcome", outcome).increment();
        meterRegistry
                .timer("evaluation.remote.duration", "outcome", outcome)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }
}
