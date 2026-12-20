package com.example.evaluationservice.support;

import com.example.module.evaluate.client.EvaluationServiceHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 评测服务链路标识过滤器（微服务拆分阶段 4）
 *
 * <p>读取网关 / 单体透传的 {@code X-Trace-Id}（或 W3C {@code traceparent}），写入 MDC 供日志 pattern 输出，并在响应头回写同名
 * X-Trace-Id；没有合法值时生成 32 位十六进制新值。校验字符集防止日志注入。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    private static final String TRACEPARENT_HEADER = "traceparent";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private static final Pattern TRACEPARENT =
            Pattern.compile("^[0-9a-fA-F]{2}-([0-9a-fA-F]{32})-[0-9a-fA-F]{16}-[0-9a-fA-F]{2}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId =
                resolveTraceId(
                        request.getHeader(EvaluationServiceHeaders.TRACE_ID),
                        request.getHeader(TRACEPARENT_HEADER));
        MDC.put("traceId", traceId);
        response.setHeader(EvaluationServiceHeaders.TRACE_ID, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove("traceId");
        }
    }

    static String resolveTraceId(String headerTraceId, String traceparent) {
        if (StringUtils.hasText(headerTraceId)) {
            String candidate = headerTraceId.trim();
            if (SAFE_TRACE_ID.matcher(candidate).matches()) {
                return candidate;
            }
        }
        if (StringUtils.hasText(traceparent)) {
            Matcher matcher = TRACEPARENT.matcher(traceparent.trim());
            if (matcher.matches()) {
                String traceId = matcher.group(1).toLowerCase(Locale.ROOT);
                if (!traceId.chars().allMatch(c -> c == '0')) {
                    return traceId;
                }
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
