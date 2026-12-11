package com.example.module.evaluate.support;

import com.example.module.evaluate.config.PostureProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * HTTP 人体关键点识别客户端（对接本地 MediaPipe / 云端人体分析服务）
 *
 * <p>协议约定（最小契约，便于用 Python/Node 快速起一个推理服务）：
 *
 * <pre>
 * POST {app.posture.endpoint}
 * Authorization: Bearer {app.posture.token}    （可选）
 * Content-Type: multipart/form-data; file=@video
 *
 * 200 OK
 * [{"timestampMs":0,"points":{"nose":{"x":0.5,"y":0.2,"score":0.98}, ...}}, ...]
 * 或 {"frames":[ ... ]}
 * </pre>
 *
 * <p>服务不可用、超时或返回非 200 时返回空列表（由 {@code PostureEvaluator} 判定「未评测」）， 绝不让评测整体失败。
 */
@Slf4j
@Component
public class HttpPoseEstimationClient implements PoseEstimationClient {

    private final PostureProperties properties;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    public HttpPoseEstimationClient(PostureProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build();
    }

    @Override
    public boolean available() {
        return properties.isEnabled() && StringUtils.hasText(properties.getEndpoint());
    }

    @Override
    public List<PoseFrame> analyze(Path video) {
        if (!available() || video == null || !Files.isRegularFile(video)) {
            return List.of();
        }
        byte[] payload;
        try {
            payload = multipart(Files.readAllBytes(video), video.getFileName().toString());
        } catch (IOException e) {
            log.warn("读取试讲视频失败，跳过姿态评测：{}", e.getMessage());
            return List.of();
        }
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create(properties.getEndpoint()))
                        .timeout(properties.getTimeout())
                        .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(payload));
        if (StringUtils.hasText(properties.getToken())) {
            builder.header("Authorization", "Bearer " + properties.getToken());
        }
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            builder.build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("关键点识别服务返回 HTTP {}，本次姿态维度不参与评测", response.statusCode());
                return List.of();
            }
            return parseFrames(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (IOException e) {
            log.warn("关键点识别服务不可用，本次姿态维度不参与评测：{}", e.getMessage());
            return List.of();
        }
    }

    /** 解析关键点响应；兼容裸数组与 {@code {"frames":[...]}} 两种形态 */
    List<PoseFrame> parseFrames(String body) {
        if (!StringUtils.hasText(body)) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode array = root.isArray() ? root : root.path("frames");
            if (!array.isArray()) {
                return List.of();
            }
            List<PoseFrame> frames = new ArrayList<>();
            for (JsonNode item : array) {
                frames.add(
                        new PoseFrame(
                                item.path("timestampMs").asLong(0),
                                parsePoints(item.path("points"))));
            }
            return frames;
        } catch (Exception e) {
            log.warn("关键点响应解析失败，本次姿态维度不参与评测：{}", e.getMessage());
            return List.of();
        }
    }

    private Map<String, PosePoint> parsePoints(JsonNode pointsNode) {
        if (!pointsNode.isObject()) {
            return Map.of();
        }
        Map<String, PosePoint> points = new LinkedHashMap<>();
        pointsNode
                .fields()
                .forEachRemaining(
                        entry -> {
                            JsonNode value = entry.getValue();
                            if (value.isObject()) {
                                points.put(
                                        entry.getKey(),
                                        new PosePoint(
                                                value.path("x").asDouble(),
                                                value.path("y").asDouble(),
                                                value.path("score").asDouble(1.0)));
                            }
                        });
        return points;
    }

    private byte[] multipart(byte[] content, String filename) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(content.length + 512);
        out.write(
                ("--"
                                + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                                + filename
                                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        out.write(content);
        out.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static final String BOUNDARY = "----ai-trial-posture-" + UUID.randomUUID();
}
