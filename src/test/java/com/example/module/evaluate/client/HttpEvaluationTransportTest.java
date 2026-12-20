package com.example.module.evaluate.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/** 远程评测响应的解析（契约见 docs/微服务拆分方案.md §3.2） */
class HttpEvaluationTransportTest {

    private final HttpEvaluationTransport transport =
            new HttpEvaluationTransport(
                    new EvaluateRemoteProperties(),
                    // 与 Spring Boot 默认一致：忽略未知字段，便于评测服务先于单体升级
                    new ObjectMapper()
                            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false));

    @Test
    @DisplayName("解析评测服务响应：总分、维度、问题与引擎代号均能还原")
    void parsesEvaluationResponse() {
        String json =
                """
                {
                  "totalScore": 82.5,
                  "dimensions": [
                    {"key": "content", "name": "教学内容", "score": 85, "weight": 25},
                    {"key": "expression", "name": "教学表达", "score": 80, "weight": 25}
                  ],
                  "issues": [
                    {"dimension": "expression", "level": "WARN", "title": "口头禅过多",
                     "detail": "『那个』出现 23 次", "suggestion": "放慢语速"}
                  ],
                  "evaluators": ["RULE", "ASR"]
                }
                """;

        EvaluationResult result = transport.parse(json);

        assertEquals(82.5, result.getTotalScore(), 0.01);
        assertEquals(2, result.getDimensions().size());
        assertEquals("content", result.getDimensions().get(0).getKey());
        assertEquals(1, result.getIssues().size());
        assertEquals("WARN", result.getIssues().get(0).getLevel().name());

        assertTrue(result.evaluated());
    }

    @Test
    @DisplayName("非法 JSON：抛业务异常，交由上层决定是否回退")
    void rejectsMalformedResponse() {
        assertThrows(BizException.class, () -> transport.parse("<html>502 Bad Gateway</html>"));
    }

    @Test
    @DisplayName("真实 HTTP 调用：发送服务令牌与链路 TraceId，并按小写维度契约提交请求")
    void sendsTokenAndContractBody() throws Exception {
        AtomicReference<String> receivedToken = new AtomicReference<>();
        AtomicReference<String> receivedBody = new AtomicReference<>();
        AtomicReference<String> receivedTraceId = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/v1/evaluations",
                exchange -> {
                    receivedToken.set(
                            exchange.getRequestHeaders().getFirst(EvaluationServiceHeaders.TOKEN));
                    receivedTraceId.set(
                            exchange.getRequestHeaders()
                                    .getFirst(EvaluationServiceHeaders.TRACE_ID));
                    receivedBody.set(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    byte[] response =
                            ("{\"totalScore\":88,\"dimensions\":[{\"key\":\"content\","
                                            + "\"name\":\"教学内容\",\"score\":88,\"weight\":25}],"
                                            + "\"issues\":[],\"evaluators\":[\"RULE\"]}")
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    exchange.close();
                });
        server.start();
        MDC.put("traceId", "trace-abc-123");
        try {
            EvaluateRemoteProperties properties = new EvaluateRemoteProperties();
            properties.setEnabled(true);
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            properties.setToken("service-secret");
            HttpEvaluationTransport httpTransport =
                    new HttpEvaluationTransport(
                            properties,
                            new ObjectMapper()
                                    .configure(
                                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                                            false));

            EvaluationResult result =
                    httpTransport.evaluate(
                            TrialContext.builder()
                                    .taskId(3L)
                                    .scriptText("[导入]同学们好")
                                    .dimensionWeights(Map.of(Dimension.CONTENT, 60))
                                    .build());

            assertEquals("service-secret", receivedToken.get());
            assertEquals("trace-abc-123", receivedTraceId.get());
            assertTrue(receivedBody.get().contains("\"content\":60"));
            assertEquals(88.0, result.getTotalScore(), 0.01);
        } finally {
            MDC.remove("traceId");
            server.stop(0);
        }
    }
}
