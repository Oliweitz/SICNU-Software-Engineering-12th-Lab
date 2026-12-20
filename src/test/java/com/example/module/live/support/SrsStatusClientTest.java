package com.example.module.live.support;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** SRS /api/v1/streams 响应解析（直播中状态判断，纯函数） */
class SrsStatusClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("语义：存在 app + name 匹配的活跃流才判为直播中")
    void matchesActiveStream() {
        String body =
                """
                {"code":0,"streams":[
                  {"id":"a1","name":"trial-12","app":"live","clients":1},
                  {"id":"a2","name":"other","app":"live","clients":1}
                ]}
                """;

        assertTrue(SrsStatusClient.isStreamingIn(body, "live", "trial-12", objectMapper));
        assertFalse(SrsStatusClient.isStreamingIn(body, "live", "trial-13", objectMapper));
        assertFalse(SrsStatusClient.isStreamingIn(body, "other-app", "trial-12", objectMapper));
    }

    @Test
    @DisplayName("异常输入：空流列表 / 非 JSON / 空串一律视为未开播")
    void handlesBadInput() {
        assertFalse(
                SrsStatusClient.isStreamingIn(
                        "{\"code\":0,\"streams\":[]}", "live", "trial-12", objectMapper));
        assertFalse(SrsStatusClient.isStreamingIn("not-json", "live", "trial-12", objectMapper));
        assertFalse(SrsStatusClient.isStreamingIn("", "live", "trial-12", objectMapper));
        assertFalse(SrsStatusClient.isStreamingIn(null, "live", "trial-12", objectMapper));
        assertFalse(
                SrsStatusClient.isStreamingIn(
                        "{\"code\":0,\"streams\":[{\"name\":\"trial-12\"}]}",
                        "live",
                        " ",
                        objectMapper));
    }

    @Test
    @DisplayName("未配置 app 时不校验 app 字段")
    void ignoresBlankApp() {
        String body = "{\"code\":0,\"streams\":[{\"name\":\"trial-12\",\"app\":\"live\"}]}";
        assertTrue(SrsStatusClient.isStreamingIn(body, "", "trial-12", objectMapper));
    }
}
