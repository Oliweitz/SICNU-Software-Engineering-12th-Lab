package com.example.module.log.support;

import com.example.common.util.MaskUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 日志参数脱敏工具
 *
 * <p>日志会记录请求参数，但密码、验证码、票据、令牌等凭证类字段不得落库； 手机号、邮箱按《数据库设计规范》要求脱敏。字段名大小写不敏感，按包含关系匹配， 因此 {@code
 * newPassword} / {@code smsCode} / {@code accessToken} 都能被覆盖。
 */
public final class LogSanitizer {

    /** 凭证类字段统一替换值 */
    private static final String SECRET_MASK = "******";

    /** 自由文本中的手机号 / 邮箱 / 身份证号（字段名不固定时兜底脱敏） */
    private static final Pattern ID_CARD_PATTERN =
            Pattern.compile("(?<![0-9Xx])[0-9]{17}[0-9Xx](?![0-9Xx])");

    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private LogSanitizer() {}

    /** 递归脱敏整棵 JSON 树；不修改入参 */
    public static JsonNode sanitize(JsonNode node) {
        if (node == null || node.isNull()) {
            return node;
        }
        if (node.isObject()) {
            ObjectNode result = JsonNodeFactory.instance.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                result.set(field.getKey(), sanitizeValue(field.getKey(), field.getValue()));
            }
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> result.add(sanitize(item)));
            return result;
        }
        return node;
    }

    /** 字符串截断，保证不超长（数据库列有长度上限） */
    public static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        int keep = Math.max(0, maxLength - 3);
        return value.substring(0, keep) + "...";
    }

    /**
     * Excel 公式注入防护（见安全报告 3.12.5）
     *
     * <p>日志里的 URI、参数、User-Agent 等含用户可控内容，若单元格以 {@code =}、{@code +}、{@code -}、{@code @}
     * 或制表/回车开头，Excel 会当作公式解析。导出前置单引号可让其按纯文本显示。
     */
    public static String escapeFormula(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        if (first == '='
                || first == '+'
                || first == '-'
                || first == '@'
                || first == '\t'
                || first == '\r') {
            return "'" + value;
        }
        return value;
    }

    /**
     * 自由文本 PII 兜底脱敏：手机号、邮箱、身份证号不管出现在哪个字段、哪段异常消息里都打码
     *
     * <p>字段名启发式只能覆盖命名规范的结构化参数；异常消息、拼接过的字符串等自由文本 需要按内容模式兜底，降低「日志本身泄露个人信息」的风险。
     */
    public static String maskPiiInText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked =
                ID_CARD_PATTERN
                        .matcher(text)
                        .replaceAll(
                                match ->
                                        match.group().substring(0, 6)
                                                + "********"
                                                + match.group().substring(14));
        masked =
                EMAIL_PATTERN
                        .matcher(masked)
                        .replaceAll(match -> MaskUtil.maskEmail(match.group()));
        return PHONE_PATTERN.matcher(masked).replaceAll(match -> MaskUtil.maskPhone(match.group()));
    }

    private static JsonNode sanitizeValue(String key, JsonNode value) {
        if (value == null || value.isNull()) {
            return value;
        }
        if (value.isTextual()) {
            return JsonNodeFactory.instance.textNode(maskPiiInText(maskText(key, value.asText())));
        }
        return sanitize(value);
    }

    private static String maskText(String key, String value) {
        String normalized = key.toLowerCase(Locale.ROOT).replace("_", "");
        if (normalized.contains("password")
                || normalized.equals("code")
                || normalized.endsWith("code")
                || normalized.contains("ticket")
                || normalized.contains("token")
                || normalized.contains("secret")
                || normalized.contains("apikey")
                || normalized.contains("authorization")) {
            return SECRET_MASK;
        }
        if (normalized.contains("phone") || normalized.contains("mobile")) {
            return MaskUtil.maskPhone(value);
        }
        if (normalized.contains("email")) {
            return MaskUtil.maskEmail(value);
        }
        if (normalized.equals("contact")) {
            return MaskUtil.maskContact(value);
        }
        if (normalized.contains("idcard") || normalized.contains("idnumber")) {
            return SECRET_MASK;
        }
        return value;
    }
}
