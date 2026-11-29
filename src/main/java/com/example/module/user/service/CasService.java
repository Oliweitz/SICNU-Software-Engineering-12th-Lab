package com.example.module.user.service;

import java.util.Optional;

/**
 * 统一身份认证（CAS）服务
 *
 * <p>支持两种模式：
 *
 * <ul>
 *   <li>{@code mock}：内置模拟 IdP，使用独立的 mock_sso_account 账号与登录态 Cookie， 用于本地开发与课堂演示；账号与本地 sys_user 完全分离
 *   <li>{@code real}：对接学校 CAS Server，回调后调用 serviceValidate 校验 ticket
 * </ul>
 *
 * <p>无论哪种模式，回调成功后只向前端下发一次性本地票据，前端再用它换取 JWT， 避免把长期令牌暴露在浏览器地址栏与访问日志中。
 */
public interface CasService {

    /**
     * 开始统一身份认证
     *
     * @return 浏览器应跳转的地址（模拟登录页或真实 CAS 登录地址）
     */
    String startLogin();

    /**
     * 模拟 IdP 登录提交（仅 mock 模式）
     *
     * <p>校验的是独立的模拟学校账号，不校验本地 sys_user 密码。
     *
     * @return 携带 CAS ticket 的回调地址 + 新建的模拟 IdP 会话 id
     */
    MockLoginResult mockLogin(String username, String password, String service);

    /**
     * 处理 CAS 回调：校验 state 与 ticket
     *
     * @return 外部身份（provider + externalId + displayName）
     */
    CasIdentity completeCallback(String ticket, String state);

    /** 回调成功后签发一次性本地票据（有效期 2 分钟） */
    String issueExchangeTicket(CasIdentity identity);

    /** 前端用本地票据换取 JWT 前，消费票据并返回外部身份 */
    CasIdentity consumeExchangeTicket(String ticket);

    /** 查询模拟 IdP 登录态（Cookie 值；不存在或过期返回空） */
    Optional<MockSsoSession> findMockSession(String sessionId);

    /**
     * 模拟 IdP 已登录状态下免密继续：为当前会话签发 CAS ticket
     *
     * @return 携带 ticket 的回调地址
     */
    String authorizeMockSession(String sessionId, String service);

    /** 退出模拟 IdP 登录态（切换账号/退出 SSO） */
    void invalidateMockSession(String sessionId);

    /** 前端统一认证回调路由 */
    String getFrontendCallbackUrl();
}
