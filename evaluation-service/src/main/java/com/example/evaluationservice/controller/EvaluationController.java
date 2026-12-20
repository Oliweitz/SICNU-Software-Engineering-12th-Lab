package com.example.evaluationservice.controller;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 独立评测服务接口（契约见 docs/微服务拆分方案.md §3.2）
 *
 * <p>响应体与 {@code EvaluationResult} 的 JSON 一一对应，**不包一层 Result**：这是单体 {@code HttpEvaluationTransport}
 * 已实现的内部契约，改包会导致远程客户端解析失败。
 */
@RestController
@RequestMapping("/api/v1/evaluations")
@RequiredArgsConstructor
public class EvaluationController {

    private final EvaluationEngine evaluationEngine;

    private final MeterRegistry meterRegistry;

    /**
     * 执行评测并直接返回评测结果
     *
     * <p>无任何维度产出时同样返回 200 与空维度结果，由调用方按「未评测」处理， 与单体 {@code EvaluationEngine} 的语义保持一致。
     */
    @PostMapping
    public EvaluationResult evaluate(@RequestBody TrialContext context) {
        if (context == null) {
            throw new BizException(ResultCode.BAD_REQUEST, "评测请求体不能为空");
        }
        long start = System.nanoTime();
        meterRegistry.counter("evaluation.service.requests").increment();
        try {
            return evaluationEngine.evaluate(context);
        } finally {
            meterRegistry
                    .timer("evaluation.service.duration")
                    .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }
}
