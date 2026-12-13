package com.example.module.log.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    @DisplayName("自由文本中的手机号 / 邮箱 / 身份证号兜底脱敏")
    void masksPiiInFreeText() {
        String text = "联系人 13800000000，邮箱 student@example.com，证件 110101199001011234";
        String masked = LogSanitizer.maskPiiInText(text);

        assertFalse(masked.contains("13800000000"));
        assertTrue(masked.contains("138****0000"));
        assertFalse(masked.contains("student@example.com"));
        assertTrue(masked.contains("s***@example.com"));
        assertFalse(masked.contains("110101199001011234"));
        assertTrue(masked.contains("110101********1234"));
    }

    @Test
    @DisplayName("字段名不规范的 PII 也会按内容模式脱敏")
    void masksPiiUnderUnknownFieldName() {
        JsonNode source =
                assertDoesNotThrowParse(
                        """
                {"remark":"有事请拨 13900000000"}
                """);

        JsonNode sanitized = LogSanitizer.sanitize(source);

        assertEquals("有事请拨 139****0000", sanitized.get("remark").asText());
    }

    @Test
    @DisplayName("超长文本截断且保留省略号")
    void truncatesLongText() {
        String truncated = LogSanitizer.truncate("0123456789", 6);
        assertEquals(6, truncated.length());
        assertTrue(truncated.endsWith("..."));
        assertEquals("short", LogSanitizer.truncate("short", 10));
    }

    @Test
    @DisplayName("Excel 公式注入字符被前置单引号转义")
    void escapesExcelFormula() {
        assertEquals("'=1+1", LogSanitizer.escapeFormula("=1+1"));
        assertEquals("'+SUM(A1)", LogSanitizer.escapeFormula("+SUM(A1)"));
        assertEquals("'-2+3", LogSanitizer.escapeFormula("-2+3"));
        assertEquals("'@cmd", LogSanitizer.escapeFormula("@cmd"));
        assertEquals("普通文本", LogSanitizer.escapeFormula("普通文本"));
        assertEquals("/api/v1/trials", LogSanitizer.escapeFormula("/api/v1/trials"));
        assertEquals("", LogSanitizer.escapeFormula(""));
        assertEquals(null, LogSanitizer.escapeFormula(null));
    }

    private JsonNode assertDoesNotThrowParse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new AssertionError("测试 JSON 解析失败", e);
        }
    }
}
