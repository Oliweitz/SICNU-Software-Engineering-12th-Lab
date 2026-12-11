package com.example.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** {@link JwtUtil} 签发与解析单元测试 */
class JwtUtilTest {

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(
                jwtUtil, "secret", "unit-test-secret-key-for-jwt-signing-2026");
        ReflectionTestUtils.setField(jwtUtil, "expireHours", 24L);
    }

    @Test
    @DisplayName("签发的令牌可解析回同一身份，且不携带角色权限")
    void generateAndParse() {
        LoginUser user = LoginUser.builder().id(42L).username("2022001").realName("张三").build();

        LoginUser parsed = jwtUtil.parseToken(jwtUtil.generateToken(user));

        assertEquals(42L, parsed.getId());
        assertEquals("2022001", parsed.getUsername());
        assertEquals("张三", parsed.getRealName());
        // 角色与权限由 RbacService 每请求现查，令牌不承载
        assertNull(parsed.getRoles());
        assertNull(parsed.getPermissions());
    }

    @Test
    @DisplayName("令牌携带 token_version：改密后版本不一致即失效")
    void tokenVersionRoundTrip() {
        LoginUser user = LoginUser.builder().id(7L).username("u7").tokenVersion(3).build();

        LoginUser parsed = jwtUtil.parseToken(jwtUtil.generateToken(user));

        assertEquals(3, parsed.getTokenVersion());
        assertFalse(JwtUtil.isTokenVersionStale(parsed.getTokenVersion(), 3));
        assertTrue(JwtUtil.isTokenVersionStale(parsed.getTokenVersion(), 4), "改密后版本 +1 应使旧令牌失效");
    }

    @Test
    @DisplayName("历史令牌无 tv 声明时按 0 处理，与库中默认值一致")
    void legacyTokenTreatedAsZero() {
        LoginUser user = LoginUser.builder().id(8L).username("u8").build();

        LoginUser parsed = jwtUtil.parseToken(jwtUtil.generateToken(user));

        assertEquals(0, parsed.getTokenVersion(), "未设置时签发 claim tv=0");
        assertFalse(JwtUtil.isTokenVersionStale(parsed.getTokenVersion(), 0));
        assertTrue(JwtUtil.isTokenVersionStale(parsed.getTokenVersion(), 1));
    }

    @Test
    @DisplayName("被篡改的令牌抛出 UNAUTHORIZED")
    void tamperedTokenRejected() {
        String token = jwtUtil.generateToken(LoginUser.builder().id(1L).username("u").build());
        String tampered = token.substring(0, token.length() - 2) + "xx";

        BizException e = assertThrows(BizException.class, () -> jwtUtil.parseToken(tampered));
        assertEquals(ResultCode.UNAUTHORIZED, e.getResultCode());
    }
}
