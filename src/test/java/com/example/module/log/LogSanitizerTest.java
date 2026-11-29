package com.example.module.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.log.support.LogSanitizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 日志脱敏测试：凭证类字段必须打码，手机号 / 邮箱按 MaskUtil 脱敏 */
class LogSanitizerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("密码 / 验证码 / 令牌 / 票据均被打码")
    void masksCredentials() {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("username", "student");
        root.put("password", "plain-password");
        root.put("newPassword", "another-password");
        root.put("smsCode", "123456");
        root.put("accessToken", "jwt-token");
        root.put("ticket", "ST-123");
        root.put("captchaId", "captcha-id");

        JsonNode sanitized = LogSanitizer.sanitize(root);

        assertEquals("student", sanitized.get("username").asText());
        assertEquals("******", sanitized.get("password").asText());
        assertEquals("******", sanitized.get("newPassword").asText());
        assertEquals("******", sanitized.get("smsCode").asText());
        assertEquals("******", sanitized.get("accessToken").asText());
        assertEquals("******", sanitized.get("ticket").asText());
        assertEquals("captcha-id", sanitized.get("captchaId").asText());
    }

    @Test
    @DisplayName("手机号与邮箱脱敏，嵌套对象同样生效")
    void masksContactsRecursively() {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode source =
                assertDoesNotThrowParse(
                        """
                        {"phone":"13800000000","email":"student@example.com",
                         "nested":{"contact":"13900000000","password":"x"}}
                        """);

        JsonNode sanitized = LogSanitizer.sanitize(source);

        assertEquals("138****0000", sanitized.get("phone").asText());
        assertEquals("s***@example.com", sanitized.get("email").asText());
        assertEquals("139****0000", sanitized.get("nested").get("contact").asText());
        assertEquals("******", sanitized.get("nested").get("password").asText());
    }

    @Test
    @DisplayName("超长文本截断且保留省略号")
    void truncatesLongText() {
        String truncated = LogSanitizer.truncate("0123456789", 6);
        assertEquals(6, truncated.length());
        assertTrue(truncated.endsWith("..."));
        assertEquals("short", LogSanitizer.truncate("short", 10));
    }

    private JsonNode assertDoesNotThrowParse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new AssertionError("测试 JSON 解析失败", e);
        }
    }
}
