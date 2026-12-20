package com.example.evaluationservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.client.EvaluationServiceHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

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

    @Autowired private TestRestTemplate restTemplate;

    @Autowired private EvaluationEngine evaluationEngine;

    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("携带正确令牌：返回与本地引擎一致的结果，支持小写维度权重")
    void evaluatesWithValidToken() throws Exception {
        ResponseEntity<EvaluationResult> response = post(SAMPLE_REQUEST, "test-evaluation-token");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().evaluated());
        assertTrue(response.getBody().getTotalScore() > 0);
        assertTrue(
                response.getBody().getDimensions().stream()
                        .anyMatch(dimension -> "content".equals(dimension.getKey())));
        assertFalse(response.getBody().getEvaluators().isEmpty());

        EvaluationResult local =
                evaluationEngine.evaluate(
                        objectMapper.readValue(SAMPLE_REQUEST, TrialContext.class));
        assertEquals(local.getTotalScore(), response.getBody().getTotalScore(), 0.001);
        assertEquals(local.getDimensions(), response.getBody().getDimensions());
        assertEquals(local.getEvaluators(), response.getBody().getEvaluators());
    }

    @Test
    @DisplayName("缺少或错误的令牌：HTTP 401，且不进入评测引擎")
    void rejectsInvalidToken() {
        assertEquals(HttpStatus.UNAUTHORIZED, post(SAMPLE_REQUEST, null).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, post(SAMPLE_REQUEST, "wrong-token").getStatusCode());
    }

    @Test
    @DisplayName("健康检查无需令牌")
    void healthEndpointIsPublic() {
        ResponseEntity<String> response =
                restTemplate.getForEntity("/actuator/health", String.class);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("UP"));
    }

    @Test
    @DisplayName("非法 JSON：返回 400 的 Result 错误体")
    void rejectsMalformedBody() {
        HttpHeaders headers = headers("test-evaluation-token");
        ResponseEntity<String> response =
                restTemplate.exchange(
                        "/api/v1/evaluations",
                        HttpMethod.POST,
                        new HttpEntity<>("{not-json", headers),
                        String.class);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().contains("\"code\":1001"));
    }

    private ResponseEntity<EvaluationResult> post(String body, String token) {
        return restTemplate.exchange(
                "/api/v1/evaluations",
                HttpMethod.POST,
                new HttpEntity<>(body, headers(token)),
                EvaluationResult.class);
    }

    private HttpHeaders headers(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.set(EvaluationServiceHeaders.TOKEN, token);
        }
        return headers;
    }
}
