package com.example.module.evaluate.client;

import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 本地评测实现：直接调用进程内的 {@link EvaluationEngine}
 *
 * <p>单体形态的默认实现，也是远程评测失败时的**兜底实现**（远程客户端注入它作为 fallback）。
 */
@Component
@RequiredArgsConstructor
public class LocalEvaluationClient implements EvaluationClient {

    private final EvaluationEngine evaluationEngine;

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        return evaluationEngine.evaluate(ctx);
    }
}
