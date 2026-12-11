package com.example.security;

import com.example.common.BizException;
import com.example.common.ResultCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * JWT 工具：签发与解析令牌（配置项见 application.yml 的 jwt.* 节）
 *
 * <p>载荷只放身份信息（id / username / realName）：角色与权限码由 {@code RbacService} 每请求现查， 授权调整即时生效，不会因旧令牌携带旧权限而越权。
 */
@Component
public class JwtUtil {

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expire-hours}")
    private long expireHours;

    /** 令牌有效期（秒），供登录响应回显 */
    public long getExpireSeconds() {
        return expireHours * 3600L;
    }

    /** 签发令牌（HMAC-SHA，具体 HS256/HS384/HS512 由 jwt.secret 长度决定，至少 32 字节） */
    public String generateToken(LoginUser user) {
        SecretKey key = signKey();
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("realName", user.getRealName())
                .claim("tv", user.getTokenVersion() == null ? 0 : user.getTokenVersion())
                .issuedAt(new Date(now))
                .expiration(new Date(now + expireHours * 3600_000L))
                .signWith(key)
                .compact();
    }

    /** 解析并校验令牌；签名无效 / 过期 / 格式错误统一抛 UNAUTHORIZED */
    public LoginUser parseToken(String token) {
        try {
            Claims claims =
                    Jwts.parser()
                            .verifyWith(signKey())
                            .build()
                            .parseSignedClaims(token)
                            .getPayload();
            return LoginUser.builder()
                    .id(Long.valueOf(claims.getSubject()))
                    .username(claims.get("username", String.class))
                    .realName(claims.get("realName", String.class))
                    .tokenVersion(claims.get("tv", Integer.class))
                    .build();
        } catch (JwtException | IllegalArgumentException e) {
            throw new BizException(ResultCode.UNAUTHORIZED, "令牌无效或已过期");
        }
    }

    /**
     * 令牌版本是否已失效（改密 / 重置密码后旧令牌应被拒绝）
     *
     * <p>历史令牌没有 {@code tv} 声明时按 0 处理，与数据库默认值一致；两者都为 null 视为有效。
     *
     * @param tokenVersion 令牌携带的版本（可为 null）
     * @param currentVersion 数据库当前版本（可为 null）
     * @return true 表示版本不一致，令牌应失效
     */
    public static boolean isTokenVersionStale(Integer tokenVersion, Integer currentVersion) {
        int token = tokenVersion == null ? 0 : tokenVersion;
        int current = currentVersion == null ? 0 : currentVersion;
        return token != current;
    }

    private SecretKey signKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
}
