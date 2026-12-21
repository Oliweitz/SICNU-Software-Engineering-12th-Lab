package com.example.config;

import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.common.constants.PermissionCodes;
import com.example.module.user.service.RbacService;
import com.example.security.JwtAuthenticationFilter;
import com.example.security.JwtUtil;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

/**
 * Spring Security 配置（见 docs/技术方案.md §3.2 / §7）
 *
 * <p>无状态会话 + JWT 过滤器；方法级鉴权由 {@code @EnableMethodSecurity} 开启， 业务接口统一用
 * {@code @PreAuthorize("hasAuthority('<权限码>')")}，权限码来源见 sys_permission。
 *
 * <p>白名单：认证接口（登录/注册/验证码/找回密码/统一认证）、健康检查、错误转发。 其余接口一律要求已认证。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtUtil jwtUtil;

    private final RbacService rbacService;

    private final ObjectMapper objectMapper;

    private final CorsProperties corsProperties;

    /** BCrypt 密码编码器（sys_user.password 以 BCrypt 存储，见 docs/init.sql） */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 跨域配置（与 WebConfig 共用 {@link CorsProperties} 的同一份来源白名单）
     *
     * <p>Security 过滤器链在 DispatcherServlet 之前执行，必须在安全层登记 CORS， 否则预检请求会在 MVC 配置生效前被认证拦截。
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // 默认同时放行 localhost 与 127.0.0.1：Vite 用 --host 127.0.0.1 启动时
        // 浏览器会在 PUT/POST 上携带 Origin: http://127.0.0.1:5173，只放行 localhost 会被判为非法 CORS。
        // 局域网演示（如 http://192.168.1.20:5173）通过 app.cors.allowed-origin-patterns 追加。
        config.setAllowedOriginPatterns(corsProperties.getAllowedOriginPatterns());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtUtil, rbacService);
        http.csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                // 安全响应头（见安全报告 3.5）：HTTPS 上线后 HSTS 生效；
                // CSP / Referrer-Policy / Permissions-Policy 对 API 与错误页同样生效
                .headers(
                        headers ->
                                headers.httpStrictTransportSecurity(
                                                hsts ->
                                                        hsts.includeSubDomains(true)
                                                                .maxAgeInSeconds(31536000))
                                        .contentSecurityPolicy(
                                                csp ->
                                                        csp.policyDirectives(
                                                                "default-src 'self'; frame-ancestors 'none'"))
                                        .referrerPolicy(
                                                referrer ->
                                                        referrer.policy(
                                                                ReferrerPolicyHeaderWriter
                                                                        .ReferrerPolicy
                                                                        .STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                                        .permissionsPolicyHeader(
                                                policy ->
                                                        policy.policy(
                                                                "geolocation=(), microphone=(), camera=()")))
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(HttpMethod.OPTIONS, "/**")
                                        .permitAll()
                                        .requestMatchers(HttpMethod.GET, "/api/v1/dicts/**")
                                        .permitAll()
                                        .requestMatchers("/ws/**")
                                        .permitAll()
                                        // SRS http_hooks 回调：由推流地址里的 HMAC 令牌鉴权
                                        // （LiveHookService 校验，未通过返回 {"code":403} 拒绝推流）
                                        .requestMatchers("/api/v1/live/hooks/**")
                                        .permitAll()
                                        // 健康检查、Prometheus 指标与 OpenAPI/Swagger 仅允许本机访问
                                        // （供 systemd/脚本探活、抓取与开发期接口调试），避免向外部暴露
                                        // 服务存在性、运行指标与接口文档（见安全报告 3.3）
                                        .requestMatchers(
                                                "/actuator/health",
                                                "/actuator/health/**",
                                                "/actuator/prometheus",
                                                "/v3/api-docs/**",
                                                "/swagger-ui/**",
                                                "/swagger-ui.html")
                                        .access(
                                                (authentication, context) ->
                                                        new AuthorizationDecision(
                                                                isLoopback(
                                                                        context.getRequest()
                                                                                .getRemoteAddr())))
                                        .requestMatchers(
                                                "/api/v1/auth/captcha",
                                                "/api/v1/auth/param-key",
                                                "/api/v1/auth/login",
                                                "/api/v1/auth/login/code",
                                                "/api/v1/auth/code/send",
                                                "/api/v1/auth/register",
                                                "/api/v1/auth/password/reset",
                                                "/api/v1/auth/cas/**",
                                                "/error")
                                        .permitAll()
                                        // 动态调级与指标属于高权限运维入口：仅 dev 暴露，
                                        // 且必须持有 permission:manage（ADMIN）才可访问
                                        .requestMatchers(
                                                "/actuator/loggers/**", "/actuator/metrics/**")
                                        .hasAuthority(PermissionCodes.PERMISSION_MANAGE)
                                        .anyRequest()
                                        .authenticated())
                .exceptionHandling(
                        handling ->
                                handling.authenticationEntryPoint(
                                                (request, response, ex) ->
                                                        writeError(
                                                                response,
                                                                ResultCode.UNAUTHORIZED,
                                                                "未登录或登录已过期"))
                                        .accessDeniedHandler(
                                                (request, response, ex) ->
                                                        writeError(
                                                                response,
                                                                ResultCode.FORBIDDEN,
                                                                "无权限访问")))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** 判断请求是否来自本机回环地址（用于限制 /actuator/health 仅内网可达） */
    private static boolean isLoopback(String remoteAddr) {
        return "127.0.0.1".equals(remoteAddr)
                || "0:0:0:0:0:0:0:1".equals(remoteAddr)
                || "::1".equals(remoteAddr);
    }

    /** 过滤器链内抛出的认证/授权异常不经过 GlobalExceptionHandler，这里直接写统一响应体 */
    private void writeError(HttpServletResponse response, ResultCode code, String message)
            throws IOException {
        response.setStatus(
                code == ResultCode.UNAUTHORIZED
                        ? HttpServletResponse.SC_UNAUTHORIZED
                        : HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), Result.fail(code, message));
    }
}
