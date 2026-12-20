package com.example.module.live.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 直播推流令牌（HMAC-SHA256）与流名解析 */
class LivePushTokenTest {

    private static final String SECRET = "unit-test-secret";

    @Test
    @DisplayName("签名：确定性 64 位十六进制，绑定 trialId 与过期时间")
    void signIsDeterministicAndBound() {
        long exp = 2_000_000_000L;
        String token = LivePushToken.sign(SECRET, 12L, exp);

        assertEquals(64, token.length());
        assertTrue(token.matches("[0-9a-f]{64}"));
        assertEquals(token, LivePushToken.sign(SECRET, 12L, exp));
        assertNotEquals(token, LivePushToken.sign(SECRET, 13L, exp));
        assertNotEquals(token, LivePushToken.sign(SECRET, 12L, exp + 1));
        assertNotEquals(token, LivePushToken.sign("other-secret", 12L, exp));
        assertThrows(IllegalArgumentException.class, () -> LivePushToken.sign(" ", 12L, exp));
    }

    @Test
    @DisplayName("query 与 verify：有效期内的令牌通过，支持带前导 ? 的 SRS param")
    void verifyRoundTrip() {
        long now = 1_700_000_000L;
        long exp = now + 3600;
        String query = LivePushToken.query(SECRET, 12L, exp);

        assertTrue(LivePushToken.verify(SECRET, 12L, query, now));
        assertTrue(LivePushToken.verify(SECRET, 12L, "?" + query, now));
        assertTrue(LivePushToken.verify(SECRET, 12L, "&" + query + "&foo=bar", now));
        assertTrue(LivePushToken.verify(SECRET, 12L, query, exp), "到期时刻仍有效");
    }

    @Test
    @DisplayName("verify：过期 / 猜错试讲 / 篡改 token / 缺字段 / 密钥为空一律不通过")
    void verifyRejectsInvalid() {
        long now = 1_700_000_000L;
        long exp = now + 3600;
        String query = LivePushToken.query(SECRET, 12L, exp);

        assertFalse(LivePushToken.verify(SECRET, 12L, query, exp + 1), "过期");
        assertFalse(LivePushToken.verify(SECRET, 13L, query, now), "挪用到别的试讲");
        assertFalse(
                LivePushToken.verify(SECRET, 12L, query.replace("token=", "token=0"), now),
                "篡改 token");
        assertFalse(LivePushToken.verify(SECRET, 12L, "exp=" + exp, now), "缺 token");
        assertFalse(LivePushToken.verify(SECRET, 12L, "token=abc", now), "缺 exp");
        assertFalse(LivePushToken.verify(SECRET, 12L, "exp=notanumber&token=abc", now));
        assertFalse(LivePushToken.verify("", 12L, query, now), "密钥为空 fail closed");
        assertFalse(LivePushToken.verify(SECRET, 12L, null, now));
        assertFalse(LivePushToken.verify(SECRET, 12L, "?a=1", now));
    }

    @Test
    @DisplayName("parseQuery：兼容 ? / & / 无前缀，且做 URL 解码")
    void parsesQuery() {
        Map<String, String> parsed = LivePushToken.parseQuery("?exp=123&token=abc%20def&flag");
        assertEquals("123", parsed.get("exp"));
        assertEquals("abc def", parsed.get("token"));
        assertEquals("", parsed.get("flag"));
        assertTrue(LivePushToken.parseQuery(null).isEmpty());
    }

    @Test
    @DisplayName("parseTrialId：只接受 trial-<正整数>")
    void parsesTrialId() {
        assertEquals(12L, LivePushToken.parseTrialId("trial-12"));
        assertEquals(7L, LivePushToken.parseTrialId(" trial-7 "));
        assertNull(LivePushToken.parseTrialId("trial-0"));
        assertNull(LivePushToken.parseTrialId("trial--1"));
        assertNull(LivePushToken.parseTrialId("trial-abc"));
        assertNull(LivePushToken.parseTrialId("live"));
        assertNull(LivePushToken.parseTrialId(null));
    }
}
