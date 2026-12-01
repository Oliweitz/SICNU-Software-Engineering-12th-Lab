package com.example.module.log.support;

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
 * 链路标识过滤器：为每个请求生成 / 透传 TraceId
 *
 * <p>TraceId 写入 MDC，日志 pattern 通过 {@code %X{traceId}} 输出，并回写响应头 {@code X-Trace-Id}。管理员在日志中心可用
 * TraceId 串联一次请求的日志与前端问题反馈。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** MDC / 响应头名称 */
    public static final String TRACE_ID = "traceId";

    /** 响应头名称 */
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    /** W3C Trace Context 请求头（纳入网关 / 其他服务的链路时复用其 trace-id） */
    public static final String TRACEPARENT_HEADER = "traceparent";

    /** 允许透传的 TraceId 字符集与长度，防止日志注入与超长脏值 */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    /** traceparent: 00-<32 位 trace-id>-<16 位 span-id>-<2 位 flags> */
    private static final Pattern TRACEPARENT =
            Pattern.compile("^[0-9a-fA-F]{2}-([0-9a-fA-F]{32})-[0-9a-fA-F]{16}-[0-9a-fA-F]{2}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId =
                resolveTraceId(
                        request.getHeader(TRACE_ID_HEADER), request.getHeader(TRACEPARENT_HEADER));
        MDC.put(TRACE_ID, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(TRACE_ID);
        }
    }

    /**
     * 解析链路标识：优先合法 X-Trace-Id，其次 W3C traceparent，最后生成新值
     *
     * <p>外部传入的标识必须做白名单校验——它会被写进日志行，带换行/控制字符的“TraceId” 可以伪造日志内容。
     */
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
                // W3C 规定全 0 的 trace-id 非法
                if (!traceId.chars().allMatch(c -> c == '0')) {
                    return traceId;
                }
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
