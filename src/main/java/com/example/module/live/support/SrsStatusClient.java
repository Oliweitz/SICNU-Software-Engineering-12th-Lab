package com.example.module.live.support;

import com.example.module.live.config.LiveProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * SRS HTTP API 查询：用于前端展示「直播中 / 等待推流」
 *
 * <p>调用 SRS 6 的 {@code GET /api/v1/streams/}，在返回的活跃流里查找 {@code app + name}。 SRS
 * 未部署、超时或返回异常时一律视为「未开播」，不影响页面其它功能。
 */
@Slf4j
@Component
public class SrsStatusClient {

    /** 状态查询超时：页面主流程不应被流媒体服务拖慢 */
    private static final Duration TIMEOUT = Duration.ofMillis(800);

    private final LiveProperties properties;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    public SrsStatusClient(LiveProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    /**
     * 查询指定流是否正在直播
     *
     * @param app SRS 应用名（如 {@code live}）
     * @param streamName 流名（如 {@code trial-12}）
     * @return true 表示 SRS 中存在该活跃流；任何异常均返回 false
     */
    public boolean isStreaming(String app, String streamName) {
        if (properties == null
                || !StringUtils.hasText(properties.getSrsApiBaseUrl())
                || !StringUtils.hasText(streamName)) {
            return false;
        }
        String url = trimSlash(properties.getSrsApiBaseUrl()) + "/api/v1/streams/";
        try {
            HttpRequest request =
                    HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.debug("SRS 状态查询返回 HTTP {}", response.statusCode());
                return false;
            }
            return isStreamingIn(response.body(), app, streamName, objectMapper);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.debug("SRS 状态查询失败（视为未开播）：{}", e.getMessage());
            return false;
        }
    }

    /**
     * 解析 SRS {@code /api/v1/streams} 响应（纯函数便于单测）
     *
     * @param body 响应 JSON：{@code {"code":0,"streams":[{"name":"trial-12","app":"live",...}]}}
     */
    public static boolean isStreamingIn(
            String body, String app, String streamName, ObjectMapper objectMapper) {
        if (!StringUtils.hasText(body) || !StringUtils.hasText(streamName)) {
            return false;
        }
        try {
            JsonNode streams = objectMapper.readTree(body).path("streams");
            if (!streams.isArray()) {
                return false;
            }
            for (JsonNode stream : streams) {
                boolean nameMatches = streamName.equals(stream.path("name").asText());
                boolean appMatches =
                        !StringUtils.hasText(app) || app.equals(stream.path("app").asText());
                if (nameMatches && appMatches) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static String trimSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
