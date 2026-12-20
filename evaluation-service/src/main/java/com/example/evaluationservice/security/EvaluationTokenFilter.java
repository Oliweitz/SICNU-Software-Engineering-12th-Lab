package com.example.evaluationservice.security;

import com.example.common.Result;
import com.example.common.ResultCode;
import com.example.evaluationservice.config.EvaluationServiceProperties;
import com.example.module.evaluate.client.EvaluationServiceHeaders;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 评测接口的服务间令牌校验
 *
 * <p>只保护 {@code POST /api/v1/evaluations}；健康检查等 Actuator 端点不经过业务鉴权。
 * 令牌通过常量时间比较，避免按时间差逐字节猜测。留空时放行并打印告警，方便本机联调。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class EvaluationTokenFilter extends OncePerRequestFilter {

    private final EvaluationServiceProperties properties;

    private final ObjectMapper objectMapper;

    @PostConstruct
    void warnIfTokenMissing() {
        if (!StringUtils.hasText(properties.getToken())) {
            log.warn("未配置 app.evaluate.service.token（EVALUATE_SERVICE_TOKEN），评测接口不校验调用方令牌");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equalsIgnoreCase(request.getMethod())
                && "/api/v1/evaluations".equals(request.getServletPath()));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String expected = properties.getToken();
        String provided = request.getHeader(EvaluationServiceHeaders.TOKEN);
        if (!StringUtils.hasText(expected) || constantTimeEquals(expected, provided)) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(
                response.getWriter(), Result.fail(ResultCode.UNAUTHORIZED, "评测服务令牌无效"));
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
