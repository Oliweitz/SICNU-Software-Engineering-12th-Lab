package com.example.module.live.support;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 直播推流令牌（纯函数，便于单测）
 *
 * <p>推流地址带上 {@code ?exp=<过期秒级时间戳>&token=<HMAC-SHA256>}；SRS 把查询串原样放进 http_hooks 回调的 {@code param}
 * 字段，后端用同一密钥重算比对，校验通过才允许推流（{@code on_publish}）。
 *
 * <p>签名消息为 {@code "<trialId>:<exp>"}，故 token 与具体试讲、有效期绑定，无法挪用到别的试讲流。
 */
public final class LivePushToken {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private static final String STREAM_PREFIX = "trial-";

    private LivePushToken() {}

    /**
     * 计算推流令牌
     *
     * @param secret 签名密钥（不能为空）
     * @param trialId 试讲 id
     * @param expiresAtSeconds 过期时间（Unix 秒）
     * @return 十六进制小写 HMAC-SHA256
     */
    public static String sign(String secret, long trialId, long expiresAtSeconds) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("推流令牌密钥不能为空");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest =
                    mac.doFinal(
                            (trialId + ":" + expiresAtSeconds).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 不可用", e);
        }
    }

    /** 推流地址查询串（不含前导问号）：{@code exp=...&token=...} */
    public static String query(String secret, long trialId, long expiresAtSeconds) {
        return "exp=" + expiresAtSeconds + "&token=" + sign(secret, trialId, expiresAtSeconds);
    }

    /**
     * 校验 SRS 回调携带的 {@code param} 是否合法
     *
     * @param secret 签名密钥；为空时一律不通过（fail closed）
     * @param trialId 流名解析出的试讲 id
     * @param param SRS 回调的 param（可能带前导 {@code ?}）
     * @param nowSeconds 当前 Unix 秒（由调用方传入便于单测）
     */
    public static boolean verify(String secret, long trialId, String param, long nowSeconds) {
        if (secret == null || secret.isBlank() || param == null || param.isBlank()) {
            return false;
        }
        Map<String, String> query = parseQuery(param);
        String expText = query.get("exp");
        String token = query.get("token");
        if (expText == null || token == null) {
            return false;
        }
        long expiresAt;
        try {
            expiresAt = Long.parseLong(expText.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        if (expiresAt < nowSeconds) {
            return false;
        }
        byte[] expected = sign(secret, trialId, expiresAt).getBytes(StandardCharsets.UTF_8);
        byte[] actual = token.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    /** 解析查询串（兼容 {@code ?a=1&b=2}、{@code &a=1}、{@code a=1} 三种前缀形态） */
    public static Map<String, String> parseQuery(String param) {
        Map<String, String> result = new HashMap<>();
        if (param == null) {
            return result;
        }
        String cleaned = param.trim();
        while (cleaned.startsWith("?") || cleaned.startsWith("&")) {
            cleaned = cleaned.substring(1);
        }
        for (String pair : cleaned.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            try {
                result.put(
                        URLDecoder.decode(key, StandardCharsets.UTF_8),
                        URLDecoder.decode(value, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                result.put(key, value);
            }
        }
        return result;
    }

    /**
     * 流名解析试讲 id：{@code trial-12 → 12}
     *
     * @return 不符合 {@code trial-<正整数>} 规则时返回 {@code null}
     */
    public static Long parseTrialId(String stream) {
        if (stream == null) {
            return null;
        }
        String value = stream.trim();
        if (!value.startsWith(STREAM_PREFIX)) {
            return null;
        }
        try {
            long id = Long.parseLong(value.substring(STREAM_PREFIX.length()));
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
