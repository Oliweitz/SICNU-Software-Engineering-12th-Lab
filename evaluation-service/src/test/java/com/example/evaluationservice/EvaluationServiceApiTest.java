package com.example.evaluationservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.client.EvaluationServiceHeaders;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

/** 独立评测服务的 HTTP 契约、令牌校验与 Spring 装配冒烟测试。 */
@SpringBootTest(
        classes = EvaluationServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "app.evaluate.service.token=test-evaluation-token",
            "storage.local.base-dir=target/test-uploads",
            "app.asr.enabled=false",
            "app.posture.enabled=false",
            "evaluate.llm.enabled=false"
        })
class EvaluationServiceApiTest {

    private static final String SAMPLE_REQUEST =
            """
            {
              "taskId": 1,
              "scriptText": "[导入]同学们好，今天学习分数的意义。[新授]分数的意义是把单位1平均分……[练习]请同学们完成例题。[小结]我们回顾了分数的意义。[作业]完成课后练习。",
              "knowledgePoints": ["分数的意义"],
              "dimensionWeights": {"content": 40, "expression": 20, "interaction": 15, "board": 10, "time": 15},
              "stageTimes": {"导入": 60, "新授": 240, "练习": 150, "小结": 60, "作业": 30},
              "durationSeconds": 540,
              "selfAssessment": {"volume": 4, "posture": 4}
            }
            """;

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * 使用 JDK 原生 HttpClient 做真实 HTTP 调用：Spring Boot 4 起 TestRestTemplate 已标记弃用且需要额外引入 restclient
     * 模块，原生客户端无额外依赖，同时仍走真实内嵌 Tomcat（含过滤器链、JSON 编解码）。
     */
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    @LocalServerPort private int port;

    @Autowired private EvaluationEngine evaluationEngine;

    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("携带正确令牌：返回与本地引擎一致的结果，支持小写维度权重")
    void evaluatesWithValidToken() throws Exception {
        HttpResponse<String> response = post(SAMPLE_REQUEST, "test-evaluation-token");

        assertEquals(200, response.statusCode());
        assertNotNull(response.body());
        EvaluationResult result = objectMapper.readValue(response.body(), EvaluationResult.class);
        assertTrue(result.evaluated());
        assertTrue(result.getTotalScore() > 0);
        assertTrue(
                result.getDimensions().stream()
                        .anyMatch(dimension -> "content".equals(dimension.getKey())));
        assertFalse(result.getEvaluators().isEmpty());

        EvaluationResult local =
                evaluationEngine.evaluate(
                        objectMapper.readValue(SAMPLE_REQUEST, TrialContext.class));
        assertEquals(local.getTotalScore(), result.getTotalScore(), 0.001);
        assertEquals(local.getDimensions(), result.getDimensions());
        assertEquals(local.getEvaluators(), result.getEvaluators());
    }

    @Test
    @DisplayName("缺少或错误的令牌：HTTP 401，且不进入评测引擎")
    void rejectsInvalidToken() throws Exception {
        assertEquals(401, post(SAMPLE_REQUEST, null).statusCode());
        assertEquals(401, post(SAMPLE_REQUEST, "wrong-token").statusCode());
    }

    @Test
    @DisplayName("健康检查无需令牌")
    void healthEndpointIsPublic() throws Exception {
        HttpResponse<String> response =
                HTTP.send(
                        HttpRequest.newBuilder(uri("/actuator/health"))
                                .timeout(TIMEOUT)
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        assertEquals(200, response.statusCode());
        assertNotNull(response.body());
        assertTrue(response.body().contains("UP"));
    }

    @Test
    @DisplayName("非法 JSON：返回 400 的 Result 错误体")
    void rejectsMalformedBody() throws Exception {
        HttpResponse<String> response = post("{not-json", "test-evaluation-token");

        assertEquals(400, response.statusCode());
        assertNotNull(response.body());
        assertTrue(response.body().contains("\"code\":1001"));
    }

    private HttpResponse<String> post(String body, String token) throws Exception {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(uri("/api/v1/evaluations"))
                        .timeout(TIMEOUT)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (token != null) {
            builder.header(EvaluationServiceHeaders.TOKEN, token);
        }
        return HTTP.send(
                builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
