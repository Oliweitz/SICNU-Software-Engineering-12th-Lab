package com.example.module.evaluate.client;

import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;

/**
 * 远程评测传输层：把「怎么调用独立评测服务」与「调用失败如何降级」分开
 *
 * <p>单独抽一层是为了可测：{@code RemoteEvaluationClient} 只负责编排（调用 + 超时 + 回退）， HTTP
 * 细节（地址、序列化、状态码）放在实现里，单测可用桩替换而不需要真起服务。
 */
public interface RemoteEvaluationTransport {

    /**
     * 调用远程评测服务
     *
     * @param ctx 试讲上下文
     * @return 评测结果
     * @throws RuntimeException 服务不可用、超时、返回非 200 或响应无法解析
     */
    EvaluationResult evaluate(TrialContext ctx);
}
