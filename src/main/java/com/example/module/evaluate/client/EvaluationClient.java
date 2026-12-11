package com.example.module.evaluate.client;

import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;

/**
 * 评测调用入口（技术方案 §3.1 微服务拆分「阶段 0」）
 *
 * <p>把「评测在哪里算」与「业务怎么用评测结果」解耦：
 *
 * <ul>
 *   <li>{@link LocalEvaluationClient}：进程内调用 {@code EvaluationEngine}（默认，单体交付形态）
 *   <li>{@link RemoteEvaluationClient}：调用独立评测服务（{@code app.evaluate.remote.enabled=true}），
 *       失败时**自动回退**本地规则评测，保证提交试讲不被评测服务拖垮
 * </ul>
 *
 * <p>业务侧只依赖本接口（{@code TrialServiceImpl}），拆分评测服务时无需改动业务逻辑——这就是「先抽接口、再拆服务」的第一步。
 */
public interface EvaluationClient {

    /**
     * 执行评测
     *
     * @param ctx 试讲上下文
     * @return 评测结果；无任何维度产出时返回空结果（调用方按「未评测」处理）
     */
    EvaluationResult evaluate(TrialContext ctx);
}
