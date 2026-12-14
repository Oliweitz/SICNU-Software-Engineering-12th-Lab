package com.example.module.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.constants.IdentityProviders;
import com.example.config.AuthProperties;
import com.example.module.user.entity.MockSsoAccount;
import com.example.module.user.mapper.MockSsoAccountMapper;
import com.example.module.user.service.CasIdentity;
import com.example.module.user.service.CasService;
import com.example.module.user.service.LoginAttemptService;
import com.example.module.user.service.MockLoginResult;
import com.example.module.user.service.MockSsoSession;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * 统一身份认证（CAS）实现
 *
 * <p>mock 模式使用独立的 mock_sso_account 账号模拟学校 IdP：登录成功后写入 MOCK_SSO_SESSION 登录态，并签发一次性 CAS ticket；再次发起
 * SSO 时可凭登录态免密。 real 模式走 CAS 3.0 serviceValidate，只解析 cas:user，不接触学校密码。
 *
 * <p>state、CAS ticket、本地 exchange ticket、mock 登录态均为内存一次性/短期凭证， 过期自动清理；多实例部署时应替换为 Redis。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CasServiceImpl implements CasService {

    private static final Pattern CAS_USER_PATTERN =
            Pattern.compile("(?is)<(?:cas:)?user>(.*?)</(?:cas:)?user>");

    /** 真实 CAS serviceValidate 客户端：设置连接/读取超时，避免 CAS 服务挂起时无限占用请求线程 */
    private final RestClient casRestClient = buildCasRestClient();

    private static RestClient buildCasRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        return RestClient.builder().requestFactory(factory).build();
    }

    private final AuthProperties authProperties;

    private final MockSsoAccountMapper mockSsoAccountMapper;

    private final PasswordEncoder passwordEncoder;

    private final LoginAttemptService loginAttemptService;

    private final Map<String, Long> states = new ConcurrentHashMap<>();

    private final Map<String, Ticket> casTickets = new ConcurrentHashMap<>();

    private final Map<String, Ticket> exchangeTickets = new ConcurrentHashMap<>();

    private final Map<String, MockSsoSession> mockSessions = new ConcurrentHashMap<>();

    @Override
    public String startLogin() {
        cleanupExpired();
        AuthProperties.Cas cas = authProperties.getCas();
        String state = UUID.randomUUID().toString().replace("-", "");
        states.put(state, System.currentTimeMillis() + cas.getStateExpireMinutes() * 60_000L);

        String serviceWithState =
                UriComponentsBuilder.fromUriString(cas.getServiceUrl())
                        .queryParam("state", state)
                        .build()
                        .toUriString();

        String encodedService = UriUtils.encodeQueryParam(serviceWithState, StandardCharsets.UTF_8);
        if (isMockMode()) {
            return "/api/v1/auth/cas/mock-login?service="
                    + encodedService
                    + "&state="
                    + UriUtils.encodeQueryParam(state, StandardCharsets.UTF_8);
        }

        if (!StringUtils.hasText(cas.getServerUrl())) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "CAS Server 未配置");
        }
        String base = cas.getServerUrl().replaceAll("/+$", "");
        return base + joinPath(cas.getLoginPath()) + "?service=" + encodedService;
    }

    @Override
    public MockLoginResult mockLogin(String username, String password, String service) {
        if (!isMockMode()) {
            throw new BizException(ResultCode.NOT_FOUND, "模拟统一身份认证已关闭");
        }
        validateService(service);
        String normalized = username == null ? "" : username.trim();
        String attemptKey = "mock:" + normalized;
        loginAttemptService.checkLocked(attemptKey);

        MockSsoAccount account =
                mockSsoAccountMapper.selectOne(
                        Wrappers.<MockSsoAccount>lambdaQuery()
                                .eq(MockSsoAccount::getExternalId, normalized)
                                .eq(MockSsoAccount::getEnabled, 1));
        boolean passwordMatched =
                account != null
                        && password != null
                        && passwordEncoder.matches(password, account.getPassword());
        if (!passwordMatched) {
            loginAttemptService.recordFailure(attemptKey);
            log.warn("模拟统一身份认证失败: externalId={}", normalized);
            throw new BizException(ResultCode.UNAUTHORIZED, "学校账号或密码错误");
        }
        loginAttemptService.reset(attemptKey);

        MockSsoSession session = createMockSession(account);
        CasIdentity identity =
                new CasIdentity(
                        IdentityProviders.CAS_MOCK,
                        account.getExternalId(),
                        account.getDisplayName());
        String location = issueMockTicket(identity, service);
        log.info(
                "模拟统一身份认证通过: externalId={}, displayName={}, sessionId={}",
                account.getExternalId(),
                account.getDisplayName(),
                session.sessionId());
        return new MockLoginResult(location, session.sessionId());
    }

    @Override
    public CasIdentity completeCallback(String ticket, String state) {
        if (!StringUtils.hasText(ticket) || !StringUtils.hasText(state)) {
            throw new BizException(ResultCode.UNAUTHORIZED, "统一身份认证回调参数不完整");
        }
        Long expireAt = states.remove(state);
        if (expireAt == null || expireAt < System.currentTimeMillis()) {
            throw new BizException(ResultCode.UNAUTHORIZED, "登录状态已过期，请重新登录");
        }

        CasIdentity identity =
                isMockMode() ? consumeMockTicket(ticket) : validateRealTicket(ticket, state);
        if (identity == null || !StringUtils.hasText(identity.externalId())) {
            throw new BizException(ResultCode.UNAUTHORIZED, "统一身份认证失败，请重试");
        }
        return identity;
    }

    @Override
    public String issueExchangeTicket(CasIdentity identity) {
        cleanupExpired();
        String ticket = UUID.randomUUID().toString().replace("-", "");
        exchangeTickets.put(
                ticket,
                new Ticket(
                        identity,
                        System.currentTimeMillis()
                                + authProperties.getCas().getTicketExpireMinutes() * 60_000L));
        return ticket;
    }

    @Override
    public CasIdentity consumeExchangeTicket(String ticket) {
        Ticket entry = ticket == null ? null : exchangeTickets.remove(ticket);
        if (entry == null || entry.expireAt < System.currentTimeMillis()) {
            throw new BizException(ResultCode.UNAUTHORIZED, "登录票据无效或已过期，请重新登录");
        }
        return entry.identity;
    }

    @Override
    public Optional<MockSsoSession> findMockSession(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return Optional.empty();
        }
        MockSsoSession session = mockSessions.get(sessionId);
        if (session == null) {
            return Optional.empty();
        }
        if (session.expired(System.currentTimeMillis())) {
            mockSessions.remove(sessionId);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    @Override
    public String authorizeMockSession(String sessionId, String service) {
        if (!isMockMode()) {
            throw new BizException(ResultCode.NOT_FOUND, "模拟统一身份认证已关闭");
        }
        validateService(service);
        MockSsoSession session =
                findMockSession(sessionId)
                        .orElseThrow(
                                () ->
                                        new BizException(
                                                ResultCode.UNAUTHORIZED, "模拟统一身份认证登录状态已过期，请重新登录"));
        CasIdentity identity =
                new CasIdentity(
                        IdentityProviders.CAS_MOCK, session.externalId(), session.displayName());
        return issueMockTicket(identity, service);
    }

    @Override
    public void invalidateMockSession(String sessionId) {
        if (StringUtils.hasText(sessionId)) {
            mockSessions.remove(sessionId);
            log.info("模拟 IdP 登录态已退出: sessionId={}", sessionId);
        }
    }

    @Override
    public String getFrontendCallbackUrl() {
        return authProperties.getCas().getFrontendCallbackUrl();
    }

    private MockSsoSession createMockSession(MockSsoAccount account) {
        cleanupExpired();
        String sessionId = UUID.randomUUID().toString().replace("-", "");
        long expireAt =
                System.currentTimeMillis()
                        + authProperties.getCas().getMockSessionMinutes() * 60_000L;
        MockSsoSession session =
                new MockSsoSession(
                        sessionId, account.getExternalId(), account.getDisplayName(), expireAt);
        mockSessions.put(sessionId, session);
        return session;
    }

    private String issueMockTicket(CasIdentity identity, String service) {
        String ticket = "ST-" + UUID.randomUUID().toString().replace("-", "");
        casTickets.put(
                ticket,
                new Ticket(
                        identity,
                        System.currentTimeMillis()
                                + authProperties.getCas().getTicketExpireMinutes() * 60_000L));
        return UriComponentsBuilder.fromUriString(service)
                .queryParam("ticket", ticket)
                .build()
                .toUriString();
    }

    private CasIdentity consumeMockTicket(String ticket) {
        Ticket entry = casTickets.remove(ticket);
        if (entry == null || entry.expireAt < System.currentTimeMillis()) {
            throw new BizException(ResultCode.UNAUTHORIZED, "CAS 票据无效或已过期，请重新登录");
        }
        return entry.identity;
    }

    /** 真实 CAS：按 CAS 3.0 协议调用 serviceValidate，解析 cas:user */
    private CasIdentity validateRealTicket(String ticket, String state) {
        AuthProperties.Cas cas = authProperties.getCas();
        if (!StringUtils.hasText(cas.getServerUrl())) {
            throw new BizException(ResultCode.INTERNAL_ERROR, "CAS Server 未配置");
        }
        String serviceWithState =
                UriComponentsBuilder.fromUriString(cas.getServiceUrl())
                        .queryParam("state", state)
                        .build()
                        .toUriString();
        String base = cas.getServerUrl().replaceAll("/+$", "");
        String validateUrl =
                base
                        + joinPath(cas.getValidatePath())
                        + "?ticket="
                        + UriUtils.encodeQueryParam(ticket, StandardCharsets.UTF_8)
                        + "&service="
                        + UriUtils.encodeQueryParam(serviceWithState, StandardCharsets.UTF_8);
        try {
            String xml = casRestClient.get().uri(validateUrl).retrieve().body(String.class);
            Matcher matcher = CAS_USER_PATTERN.matcher(xml == null ? "" : xml);
            if (!matcher.find()) {
                return null;
            }
            String username = HtmlUtils.htmlUnescape(matcher.group(1).trim());
            return new CasIdentity(IdentityProviders.CAS_REAL, username, null);
        } catch (RestClientException e) {
            log.error("CAS serviceValidate 调用失败: ticket={}", ticket, e);
            throw new BizException(ResultCode.UNAUTHORIZED, "统一身份认证校验失败，请重试");
        }
    }

    /** 防开放重定向：service 必须与配置的回调地址同源同路径 */
    private void validateService(String service) {
        try {
            URI configured = URI.create(authProperties.getCas().getServiceUrl());
            URI requested = URI.create(service);
            boolean sameOriginAndPath =
                    Objects.equals(configured.getScheme(), requested.getScheme())
                            && Objects.equals(configured.getHost(), requested.getHost())
                            && configured.getPort() == requested.getPort()
                            && Objects.equals(configured.getPath(), requested.getPath());
            if (!sameOriginAndPath) {
                throw new BizException(ResultCode.BAD_REQUEST, "非法的回调地址");
            }
        } catch (IllegalArgumentException e) {
            throw new BizException(ResultCode.BAD_REQUEST, "非法的回调地址");
        }
    }

    /** 拼接 CAS 相对路径，兼容配置值缺前导斜杠的情况 */
    private String joinPath(String path) {
        String value = path == null ? "" : path.trim();
        return value.startsWith("/") ? value : "/" + value;
    }

    private boolean isMockMode() {
        return "mock".equalsIgnoreCase(authProperties.getCas().getMode());
    }

    /** 清理过期的一次性凭证，避免长期运行时 Map 无限增长 */
    private void cleanupExpired() {
        long now = System.currentTimeMillis();
        states.entrySet().removeIf(entry -> entry.getValue() < now);
        casTickets.entrySet().removeIf(entry -> entry.getValue().expireAt < now);
        exchangeTickets.entrySet().removeIf(entry -> entry.getValue().expireAt < now);
        mockSessions.entrySet().removeIf(entry -> entry.getValue().expireAt() < now);
    }

    private record Ticket(CasIdentity identity, long expireAt) {}
}
