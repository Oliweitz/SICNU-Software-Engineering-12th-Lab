package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.config.LlmProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 大模型评测器单元测试：本地 HttpServer 模拟 OpenAI 兼容接口 */
class LlmEvaluatorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final AtomicReference<String> authorization = new AtomicReference<>();

    private HttpServer server;

    private int port;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private LlmProperties properties() {
        LlmProperties properties = new LlmProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://127.0.0.1:" + port + "/v1/");
        properties.setApiKey("test-key");
        properties.setModel("test-model");
        properties.setTimeout(Duration.ofSeconds(5));
        return properties;
    }

    private void respond(int status, String modelContent) throws IOException {
        String body =
                objectMapper.writeValueAsString(
                        Map.of(
                                "choices",
                                List.of(Map.of("message", Map.of("content", modelContent)))));
        respondRaw(status, body);
    }

    private void respondRaw(int status, String body) {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(bytes);
                    }
                });
    }

    private static TrialContext context() {
        return TrialContext.builder()
                .taskId(1L)
                .scriptText("[导入] 同学们，今天我们来学习分数的初步认识。")
                .knowledgePoints(List.of("平均分", "分数单位"))
                .build();
    }

    private static double scoreOf(EvaluationResult result, Dimension dimension) {
        return result.getDimensions().stream()
                .filter(item -> dimension.getKey().equals(item.getKey()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少维度 " + dimension.getKey()))
                .getScore();
    }

    @Test
    @DisplayName("贡献契约：教学内容 30 / 教学表达 20 / 课堂互动 30")
    void contributionsAreDeclared() {
        assertEquals(
                Map.of(
                        Dimension.CONTENT, 30,
                        Dimension.EXPRESSION, 20,
                        Dimension.INTERACTION, 30),
                new LlmEvaluator(properties(), objectMapper).contributions());
    }

    @Test
    @DisplayName("未配置接口地址：直接返回空结果，不发起请求")
    void unconfiguredReturnsEmpty() {
        LlmEvaluator evaluator = new LlmEvaluator(new LlmProperties(), objectMapper);

        EvaluationResult result = evaluator.evaluate(context());

        assertFalse(result.evaluated());
        assertTrue(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("正常响应：解析三维分数与问题建议，并携带 Bearer Token")
    void parsesScoresAndIssues() throws Exception {
        respond(
                200,
                """
                {"content":85,"expression":90,"interaction":80,
                 "issues":[{"dimension":"content","level":"warn","title":"讲解深度不足",
                           "detail":"新授环节缺少推导","suggestion":"补充推导过程"}]}
                """);

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertTrue(result.evaluated());
        assertEquals(3, result.getDimensions().size());
        assertEquals(85.0, scoreOf(result, Dimension.CONTENT));
        assertEquals(90.0, scoreOf(result, Dimension.EXPRESSION));
        assertEquals(80.0, scoreOf(result, Dimension.INTERACTION));
        assertEquals("Bearer test-key", authorization.get());
        IssueItem issue = result.getIssues().get(0);
        assertEquals("content", issue.getDimension());
        assertEquals(IssueLevel.WARN, issue.getLevel());
        assertEquals("讲解深度不足", issue.getTitle());
    }

    @Test
    @DisplayName("模型返回 Markdown 代码块：截取 JSON 正常解析")
    void acceptsMarkdownFence() throws Exception {
        respond(
                200,
                """
                ```json
                {"content":88,"expression":90,"interaction":85}
                ```
                """);

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertEquals(88.0, scoreOf(result, Dimension.CONTENT));
        assertEquals(85.0, scoreOf(result, Dimension.INTERACTION));
    }

    @Test
    @DisplayName("分数越界：自动截断到 0~100，非数字字段跳过")
    void clampsOutOfRangeScores() throws Exception {
        respond(
                200,
                """
                {"content":150,"expression":-5,"interaction":"88"}
                """);

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertEquals(100.0, scoreOf(result, Dimension.CONTENT));
        assertEquals(0.0, scoreOf(result, Dimension.EXPRESSION));
        assertEquals(88.0, scoreOf(result, Dimension.INTERACTION));
    }

    @Test
    @DisplayName("接口返回 5xx：回退空结果，不影响核心闭环")
    void httpErrorFallsBackToEmpty() throws Exception {
        respondRaw(500, "{\"error\":\"boom\"}");

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertFalse(result.evaluated());
        assertTrue(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("模型返回非 JSON：回退空结果")
    void malformedContentFallsBackToEmpty() throws Exception {
        respond(200, "抱歉，我无法完成本次评测。");

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertFalse(result.evaluated());
    }

    @Test
    @DisplayName("模型漏返回维度：只使用有效维度，其余由引擎归一化")
    void missingDimensionIsSkipped() throws Exception {
        respond(200, "{\"content\":82}");

        EvaluationResult result = new LlmEvaluator(properties(), objectMapper).evaluate(context());

        assertEquals(1, result.getDimensions().size());
        DimensionScore score = result.getDimensions().get(0);
        assertEquals("content", score.getKey());
        assertEquals(0, score.getWeight(), "维度权重应由 EvaluationEngine 注入");
    }
}
