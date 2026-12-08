package com.example.module.asr.client;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

/** 调用本地 SenseVoice sidecar（127.0.0.1，Bearer 鉴权）。 */
@Component
public class AsrClient {

    private final AsrProperties properties;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    public AsrClient(AsrProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build();
    }

    public AsrTranscriptVO transcribe(byte[] wav, String language) {
        String url =
                properties.getBaseUrl()
                        + "/transcribe?language="
                        + java.net.URLEncoder.encode(language, StandardCharsets.UTF_8);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(properties.getTimeout())
                        .header("Authorization", "Bearer " + properties.getToken())
                        .header("Content-Type", "audio/wav")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(wav))
                        .build();
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) {
                return objectMapper.readValue(response.body(), AsrTranscriptVO.class);
            }
            String message = errorMessage(response.body());
            if (response.statusCode() >= 400 && response.statusCode() < 500) {
                throw new BizException(ResultCode.BAD_REQUEST, "语音识别失败：" + message);
            }
            throw new BizException(
                    ResultCode.INTERNAL_ERROR,
                    "语音识别服务异常（HTTP " + response.statusCode() + "）：" + message);
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ResultCode.INTERNAL_ERROR, "语音识别被中断");
        } catch (IOException e) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "本地语音识别服务不可用：" + e.getMessage());
        }
    }

    private String errorMessage(String body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            String error = node.path("error").asText();
            return error.isBlank() ? body : error;
        } catch (Exception e) {
            return body == null || body.isBlank() ? "未知错误" : body;
        }
    }
}
