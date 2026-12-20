package com.example.module.evaluate.client;

/**
 * 评测服务 HTTP 契约使用的请求头名称
 *
 * <p>单体远程客户端与独立 evaluation-service 共用，避免两端字符串写错。
 */
public final class EvaluationServiceHeaders {

    /** 服务间调用令牌，值来自两侧的 {@code EVALUATE_SERVICE_TOKEN} */
    public static final String TOKEN = "X-Evaluation-Token";

    /** 链路追踪标识（与单体 TraceIdFilter 的响应头 / MDC traceId 同名，跨服务透传，见微服务阶段 4） */
    public static final String TRACE_ID = "X-Trace-Id";

    private EvaluationServiceHeaders() {}
}
