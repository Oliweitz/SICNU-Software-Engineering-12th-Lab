package com.example.module.user.controller;

import com.example.common.BizException;
import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.config.AuthProperties;
import com.example.module.user.dto.CasExchangeRequest;
import com.example.module.user.dto.LoginResponse;
import com.example.module.user.service.AuthService;
import com.example.module.user.service.CasIdentity;
import com.example.module.user.service.CasService;
import com.example.module.user.service.MockLoginResult;
import com.example.module.user.service.MockSsoSession;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 统一身份认证（CAS）接口
 *
 * <ul>
 *   <li>GET /api/v1/auth/cas/login —— 跳转统一身份认证
 *   <li>GET /api/v1/auth/cas/mock-login —— 模拟 IdP 登录页（已有登录态时显示已登录）
 *   <li>POST /api/v1/auth/cas/mock-login —— 模拟 IdP 登录提交（独立模拟学校账号）
 *   <li>POST /api/v1/auth/cas/mock-login/authorize —— 已有模拟 IdP 登录态时免密继续
 *   <li>POST /api/v1/auth/cas/mock-login/logout —— 退出模拟 IdP 登录态 / 切换账号
 *   <li>GET /api/v1/auth/cas/callback —— CAS 回调，换发一次性本地票据
 *   <li>POST /api/v1/auth/cas/exchange —— 用一次性票据换取 JWT
 * </ul>
 */
@Controller
@RequestMapping("/api/v1/auth/cas")
@RequiredArgsConstructor
public class CasController {

    /** 模拟 IdP 登录态 Cookie（HttpOnly；仅发送到 /api/v1/auth/cas） */
    private static final String MOCK_SESSION_COOKIE = "MOCK_SSO_SESSION";

    /** Cookie 作用路径：模拟 IdP 自己的端点，不下发给业务页面 */
    private static final String MOCK_COOKIE_PATH = "/api/v1/auth/cas";

    private final CasService casService;

    private final AuthService authService;

    private final AuthProperties authProperties;

    /** 跳转统一身份认证（mock 模式跳内置 IdP，real 模式跳学校 CAS） */
    @GetMapping("/login")
    public ResponseEntity<Void> login() {
        return redirect(casService.startLogin());
    }

    /** 模拟 IdP 登录页；若浏览器还持有有效的 MOCK_SSO_SESSION，则展示已登录状态 */
    @GetMapping("/mock-login")
    public ResponseEntity<String> mockLoginPage(
            @RequestParam String service,
            @RequestParam String state,
            @CookieValue(name = MOCK_SESSION_COOKIE, required = false) String sessionId) {
        requireMockMode();
        Optional<MockSsoSession> session = casService.findMockSession(sessionId);
        return html(renderMockLoginPage(service, state, null, session.orElse(null)));
    }

    /** 模拟 IdP 登录提交：只校验独立的模拟学校账号，不校验本地 sys_user 密码 */
    @PostMapping("/mock-login")
    public ResponseEntity<?> mockLoginSubmit(
            @RequestParam String username,
            @RequestParam String password,
            @RequestParam String service,
            @RequestParam String state,
            HttpServletResponse response) {
        requireMockMode();
        try {
            MockLoginResult result = casService.mockLogin(username, password, service);
            response.addHeader(
                    HttpHeaders.SET_COOKIE, mockSessionCookie(result.sessionId()).toString());
            return redirect(result.location());
        } catch (BizException e) {
            // 浏览器表单提交，直接回显错误页；仍返回 200，避免浏览器显示默认错误页
            return html(renderMockLoginPage(service, state, e.getMessage(), null));
        }
    }

    /** 模拟 IdP 已登录状态下免密继续：签发一次性 CAS ticket 并回跳业务回调 */
    @PostMapping("/mock-login/authorize")
    public ResponseEntity<?> mockAuthorize(
            @RequestParam String service,
            @RequestParam String state,
            @CookieValue(name = MOCK_SESSION_COOKIE, required = false) String sessionId) {
        requireMockMode();
        try {
            return redirect(casService.authorizeMockSession(sessionId, service));
        } catch (BizException e) {
            return html(renderMockLoginPage(service, state, e.getMessage(), null));
        }
    }

    /** 退出模拟 IdP 登录态，并回到登录页以便切换学校账号 */
    @PostMapping("/mock-login/logout")
    public ResponseEntity<Void> mockLogout(
            @RequestParam String service,
            @RequestParam String state,
            @CookieValue(name = MOCK_SESSION_COOKIE, required = false) String sessionId,
            HttpServletResponse response) {
        requireMockMode();
        casService.invalidateMockSession(sessionId);
        response.addHeader(HttpHeaders.SET_COOKIE, expiredMockSessionCookie().toString());
        String location =
                UriComponentsBuilder.fromPath("/api/v1/auth/cas/mock-login")
                        .queryParam("service", service)
                        .queryParam("state", state)
                        .build()
                        .encode()
                        .toUriString();
        return redirect(location);
    }

    /** CAS 回调：校验 state + ticket，成功后向前端下发一次性本地票据 */
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String ticket,
            @RequestParam(required = false) String state) {
        try {
            CasIdentity identity = casService.completeCallback(ticket, state);
            String exchangeTicket = casService.issueExchangeTicket(identity);
            return redirect(
                    UriComponentsBuilder.fromUriString(casService.getFrontendCallbackUrl())
                            .queryParam("ticket", exchangeTicket)
                            .build()
                            .encode()
                            .toUriString());
        } catch (BizException e) {
            return redirect(
                    UriComponentsBuilder.fromUriString(casService.getFrontendCallbackUrl())
                            .queryParam("error", e.getMessage())
                            .build()
                            .encode()
                            .toUriString());
        }
    }

    /** 前端用一次性票据换取 JWT（票据 2 分钟有效、仅可使用一次） */
    @PostMapping("/exchange")
    @ResponseBody
    public Result<LoginResponse> exchange(@Valid @RequestBody CasExchangeRequest request) {
        CasIdentity identity = casService.consumeExchangeTicket(request.getTicket());
        return Result.ok(authService.loginByCas(identity));
    }

    private void requireMockMode() {
        if (!"mock".equalsIgnoreCase(authProperties.getCas().getMode())) {
            throw new BizException(ResultCode.NOT_FOUND, "模拟统一身份认证已关闭");
        }
    }

    private ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(location)).build();
    }

    private ResponseEntity<String> html(String body) {
        return ResponseEntity.ok()
                .contentType(
                        new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                .body(body);
    }

    /** 模拟 IdP 登录态 Cookie：HttpOnly + Lax，只作用于 CAS 端点；本地演示为 HTTP，故不加 Secure */
    private ResponseCookie mockSessionCookie(String sessionId) {
        return ResponseCookie.from(MOCK_SESSION_COOKIE, sessionId)
                .httpOnly(true)
                .path(MOCK_COOKIE_PATH)
                .sameSite("Lax")
                .maxAge(Duration.ofMinutes(authProperties.getCas().getMockSessionMinutes()))
                .build();
    }

    private ResponseCookie expiredMockSessionCookie() {
        return ResponseCookie.from(MOCK_SESSION_COOKIE, "")
                .httpOnly(true)
                .path(MOCK_COOKIE_PATH)
                .sameSite("Lax")
                .maxAge(Duration.ZERO)
                .build();
    }

    /** 渲染模拟 IdP 页面：没有登录态显示账号表单，有登录态显示「继续/切换账号」 */
    private String renderMockLoginPage(
            String service, String state, String error, MockSsoSession session) {
        String safeService = HtmlUtils.htmlEscape(service);
        String safeState = HtmlUtils.htmlEscape(state);
        String warning =
                """
                <div class="warning"><strong>模拟演示</strong>：本页面是课程作业用的模拟统一身份认证，
                不是四川师范大学真实登录页。请勿输入真实学校密码。</div>
                """;
        String body;
        if (session == null) {
            String errorHtml =
                    StringUtils.hasText(error)
                            ? "<div class=\"error\">" + HtmlUtils.htmlEscape(error) + "</div>"
                            : "";
            body =
                    """
                    <div class="brand">
                      <div class="logo">SSO</div>
                      <div>
                        <h1>统一身份认证 <span class="tag">模拟</span></h1>
                        <p class="sub">课程演示 · 独立模拟学校 IdP</p>
                      </div>
                    </div>
                    __WARNING__
                    __ERROR__
                    <form method="post" action="/api/v1/auth/cas/mock-login">
                      <input type="hidden" name="service" value="__SERVICE__">
                      <input type="hidden" name="state" value="__STATE__">
                      <label>学校账号 / 学号 / 工号</label>
                      <input name="username" autocomplete="username" autofocus required>
                      <label>学校账号密码</label>
                      <input name="password" type="password" autocomplete="current-password" required>
                      <button class="btn" type="submit">登录</button>
                    </form>
                    <p class="hint">模拟学校账号（与本地账号密码完全独立）：</p>
                    <div class="accounts">
                      <div><code>20240001</code> / <code>school123</code><span>→ 本地 student（师范生）</span></div>
                      <div><code>T0001</code> / <code>school123</code><span>→ 本地 teacher（教师）</span></div>
                      <div><code>admin001</code> / <code>school123</code><span>→ 本地 admin（管理员）</span></div>
                    </div>
                    """
                            .replace("__WARNING__", warning)
                            .replace("__ERROR__", errorHtml)
                            .replace("__SERVICE__", safeService)
                            .replace("__STATE__", safeState);
        } else {
            String displayName =
                    StringUtils.hasText(session.displayName()) ? session.displayName() : "模拟学校用户";
            String avatar =
                    displayName.isEmpty() ? "?" : HtmlUtils.htmlEscape(displayName.substring(0, 1));
            body =
                    """
                    <div class="brand">
                      <div class="logo">SSO</div>
                      <div>
                        <h1>统一身份认证 <span class="tag">模拟</span></h1>
                        <p class="sub">已登录的模拟学校身份</p>
                      </div>
                    </div>
                    __WARNING__
                    <div class="session">
                      <div class="avatar">__AVATAR__</div>
                      <div class="session-info">
                        <strong>__DISPLAY__</strong>
                        <span>学校账号：__EXTERNAL_ID__</span>
                      </div>
                      <span class="online">已登录</span>
                    </div>
                    <p class="hint">当前登录态保存在模拟 IdP 的 HttpOnly Cookie 中，不会下发给业务前端。
                    继续登录会签发一次性 CAS ticket，并通过 sys_user_identity 绑定到本地账号。</p>
                    <form method="post" action="/api/v1/auth/cas/mock-login/authorize">
                      <input type="hidden" name="service" value="__SERVICE__">
                      <input type="hidden" name="state" value="__STATE__">
                      <button class="btn" type="submit">继续登录到 师范专业 AI 试讲台</button>
                    </form>
                    <form method="post" action="/api/v1/auth/cas/mock-login/logout">
                      <input type="hidden" name="service" value="__SERVICE__">
                      <input type="hidden" name="state" value="__STATE__">
                      <button class="btn btn-secondary" type="submit">切换账号 / 退出模拟 SSO</button>
                    </form>
                    """
                            .replace("__WARNING__", warning)
                            .replace("__AVATAR__", avatar)
                            .replace("__DISPLAY__", HtmlUtils.htmlEscape(displayName))
                            .replace("__EXTERNAL_ID__", HtmlUtils.htmlEscape(session.externalId()))
                            .replace("__SERVICE__", safeService)
                            .replace("__STATE__", safeState);
        }
        return mockPage(body);
    }

    /** 模拟 IdP 页面外壳（样式：卡片 + 顶部/底部说明） */
    private String mockPage(String body) {
        return """
                <!doctype html>
                <html lang="zh-CN">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>统一身份认证（模拟）</title>
                  <style>
                    * { box-sizing: border-box; }
                    body { margin:0; min-height:100vh; display:flex; flex-direction:column; align-items:center; justify-content:center;
                           padding:24px; background:linear-gradient(135deg,#0b2b4a,#155574 55%,#2a8f86);
                           font-family:"Microsoft YaHei",system-ui,-apple-system,sans-serif; }
                    .card { width:100%; max-width:440px; padding:32px 34px 28px; background:#fff; border-radius:16px;
                            box-shadow:0 24px 60px rgba(0,0,0,.3); }
                    .brand { display:flex; gap:14px; align-items:center; }
                    .logo { display:grid; width:46px; height:46px; flex:none; place-items:center; font-size:13px; font-weight:700;
                            letter-spacing:.5px; color:#0b2b4a; background:linear-gradient(135deg,#d7f2ef,#9fded9); border-radius:12px; }
                    h1 { margin:0; font-size:20px; color:#17324d; }
                    .sub { margin:5px 0 0; font-size:12px; color:#8a99a8; }
                    .tag { display:inline-block; margin-left:6px; padding:2px 9px; font-size:11px; font-weight:400;
                           vertical-align:2px; color:#1b6b93; background:#e8f4ff; border-radius:20px; }
                    .warning { margin:18px 0 0; padding:10px 12px; font-size:12px; line-height:1.7; color:#8a5a00;
                               background:#fff8e6; border:1px solid #ffe0a3; border-radius:9px; }
                    .error { margin-top:12px; padding:9px 12px; font-size:13px; color:#cf1322; background:#fff1f0;
                             border:1px solid #ffccc7; border-radius:8px; }
                    label { display:block; margin:14px 0 6px; font-size:13px; color:#33475b; }
                    input { width:100%; height:42px; padding:0 12px; font-size:14px; outline:none;
                            border:1px solid #d5dee7; border-radius:8px; }
                    input:focus { border-color:#1b6b93; box-shadow:0 0 0 3px rgba(27,107,147,.12); }
                    .btn { width:100%; height:44px; margin-top:18px; font-size:14px; color:#fff; cursor:pointer;
                           background:linear-gradient(135deg,#1b6b93,#2fa5a5); border:0; border-radius:9px; }
                    .btn:hover { filter:brightness(1.05); }
                    .btn-secondary { margin-top:10px; color:#1b6b93; background:#f4f9fc; border:1px solid #d7e6ef; }
                    .hint { margin:18px 0 0; font-size:12px; line-height:1.7; color:#9aa7b4; }
                    .accounts { margin-top:10px; padding:10px 12px; font-size:12px; line-height:1.9; color:#5c6b7a;
                                background:#f8fbfd; border:1px solid #eef2f6; border-radius:9px; }
                    .accounts code { padding:1px 4px; color:#1b6b93; background:#eef6fa; border-radius:4px; }
                    .accounts span { margin-left:4px; color:#9aa7b4; }
                    .session { display:flex; gap:12px; align-items:center; margin-top:18px; padding:14px;
                               background:#f4f9fc; border:1px solid #d7e6ef; border-radius:12px; }
                    .avatar { display:grid; width:42px; height:42px; flex:none; place-items:center; font-weight:700;
                              color:#0d2b43; background:linear-gradient(135deg,#d7f2ef,#9fded9); border-radius:12px; }
                    .session-info { display:flex; flex-direction:column; gap:3px; min-width:0; }
                    .session-info strong { font-size:14px; color:#17324d; }
                    .session-info span { font-size:12px; color:#8a99a8; }
                    .online { margin-left:auto; padding:3px 9px; font-size:11px; color:#2f8f5b; background:#eaf7ef; border-radius:20px; }
                    .footer { margin:18px 0 0; font-size:11px; color:rgba(234,246,255,.58); }
                  </style>
                </head>
                <body>
                  <div class="card">
                    __BODY__
                  </div>
                  <p class="footer">师范专业 AI 试讲台 · 课程演示 · 非真实学校认证页面</p>
                </body>
                </html>
                """
                .replace("__BODY__", body);
    }
}
