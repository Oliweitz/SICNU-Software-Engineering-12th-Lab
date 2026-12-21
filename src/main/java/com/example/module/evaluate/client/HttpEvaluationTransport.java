package com.example.module.evaluate.client;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 远程评测服务的 HTTP 实现（契约见 docs/微服务拆分方案.md §3.2）
 *
 * <p>{@code POST {baseUrl}/api/v1/evaluations}，请求体是 {@link TrialContext} 的 JSON， 响应体是 {@link
 * EvaluationResult} 的 JSON。任何非 200、超时或解析失败都会抛异常， 由 {@link RemoteEvaluationClient} 决定是否回退本地评测。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.evaluate.remote.enabled", havingValue = "true")
public class HttpEvaluationTransport implements RemoteEvaluationTransport {

    /*
     * 代码导读（远程评测 HTTP 契约）：
     * - 请求：POST {baseUrl}/api/v1/evaluations，JSON 序列化 TrialContext；
     * - 鉴权：X-Evaluation-Token；同时把当前 MDC traceId 透传给评测服务；
     * - 超时来自 EvaluateRemoteProperties；连接超时在构造 HttpClient 时设置；
     * - 任何非 200、网络异常、JSON 解析失败都转成 BizException，回退决策留给 RemoteEvaluationClient。
     */
    private final EvaluateRemoteProperties properties;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    public HttpEvaluationTransport(EvaluateRemoteProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build();
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        if (!StringUtils.hasText(properties.getBaseUrl())) {
            throw new BizException(
                    ResultCode.INTERNAL_ERROR, "未配置评测服务地址（app.evaluate.remote.base-url）");
        }
        String url = trimTrailingSlash(properties.getBaseUrl()) + "/api/v1/evaluations";
        String body;
        try {
            body = objectMapper.writeValueAsString(ctx);
        } catch (Exception e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "评测请求序列化失败：" + e.getMessage());
        }
        HttpRequest.Builder requestBuilder =
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(properties.getTimeout())
                        .header("Content-Type", "application/json");
        if (StringUtils.hasText(properties.getToken())) {
            requestBuilder.header(EvaluationServiceHeaders.TOKEN, properties.getToken());
        }
        // 跨服务链路追踪：把当前请求的 traceId 透传给评测服务（阶段 4）
        String traceId = MDC.get("traceId");
        if (StringUtils.hasText(traceId)) {
            requestBuilder.header(EvaluationServiceHeaders.TRACE_ID, traceId);
        }
        HttpRequest request =
                requestBuilder
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new BizException(
                        ResultCode.INTERNAL_ERROR,
                        "评测服务返回 HTTP " + response.statusCode() + "：" + abbreviate(response.body()));
            }
            return parse(response.body());
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ResultCode.INTERNAL_ERROR, "评测调用被中断");
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "评测服务不可用：" + e.getMessage());
        }
    }

    /** 解析评测响应（包一层便于单测直接喂 JSON） */
    EvaluationResult parse(String json) {
        try {
            return objectMapper.readValue(json, EvaluationResult.class);
        } catch (Exception e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "评测响应解析失败：" + e.getMessage());
        }
    }

    private String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }
}
