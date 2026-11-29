package com.example.module.user.service;

/**
 * 模拟 IdP 的登录态（对应浏览器里的 MOCK_SSO_SESSION Cookie）
 *
 * <p>这是「统一身份认证网页自己的登录状态」：用户在模拟 IdP 登录成功后， 浏览器持有该会话；再次发起 SSO 时可以跳过密码，直接签发一次性 CAS ticket。
 *
 * @param sessionId 会话 id（Cookie 值）
 * @param externalId 模拟学校账号
 * @param displayName 模拟学校身份显示名
 * @param expireAt 过期时间戳（毫秒）
 */
public record MockSsoSession(
        String sessionId, String externalId, String displayName, long expireAt) {

    /** 会话是否已过期 */
    public boolean expired(long now) {
        return expireAt < now;
    }
}
