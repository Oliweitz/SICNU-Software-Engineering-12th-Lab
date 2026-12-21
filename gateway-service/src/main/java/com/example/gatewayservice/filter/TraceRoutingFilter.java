package com.example.gatewayservice.filter;

import com.example.gatewayservice.config.GatewayProperties;
import com.example.gatewayservice.nacos.NacosClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 网关核心过滤器：链路 TraceId 透传 + 基于 Nacos 的服务发现路由改写（微服务阶段 3/4）
 *
 * <p>执行顺序排在 {@code RouteToRequestUrlFilter}（10000）之后、{@code NettyRoutingFilter} 之前：
 *
 * <ol>
 *   <li>解析 / 生成 TraceId（{@code X-Trace-Id} 或 W3C {@code traceparent}），写入上游请求头与响应头；
 *   <li>根据命中的路由 id 找到目标服务，从 Nacos 轮询一个健康实例（无实例时回退静态兜底地址），把占位 {@code GATEWAY_REQUEST_URL_ATTR}
 *       改写为真实上游地址（保留 path/query，WebSocket 保留 ws scheme）。
 * </ol>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceRoutingFilter implements GlobalFilter, Ordered {

    public static final String TRACE_ATTR = "gatewayTraceId";

    public static final String TRACE_HEADER = "X-Trace-Id";

    private static final String TRACEPARENT_HEADER = "traceparent";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private static final Pattern TRACEPARENT =
            Pattern.compile("^[0-9a-fA-F]{2}-([0-9a-fA-F]{32})-[0-9a-fA-F]{16}-[0-9a-fA-F]{2}$");

    private final NacosClient nacosClient;

    private final GatewayProperties properties;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String traceId =
                resolveTraceId(
                        exchange.getRequest().getHeaders().getFirst(TRACE_HEADER),
                        exchange.getRequest().getHeaders().getFirst(TRACEPARENT_HEADER));
        exchange.getAttributes().put(TRACE_ATTR, traceId);
        // 上游（单体 / 评测服务）也会回写同值 X-Trace-Id：提交前仅当缺失时补写，避免重复响应头
        exchange.getResponse()
                .beforeCommit(
                        () -> {
                            if (!exchange.getResponse().getHeaders().containsHeader(TRACE_HEADER)) {
                                exchange.getResponse().getHeaders().set(TRACE_HEADER, traceId);
                            }
                            return Mono.empty();
                        });

        ServerHttpRequest mutatedRequest =
                exchange.getRequest().mutate().header(TRACE_HEADER, traceId).build();
        ServerWebExchange mutated = exchange.mutate().request(mutatedRequest).build();

        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        URI original = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR);
        if (route != null && original != null) {
            String service = serviceNameOf(route.getId());
            if (service != null) {
                String scheme = original.getScheme() == null ? "http" : original.getScheme();
                String targetBase = resolveTargetBase(service, scheme);
                if (targetBase == null) {
                    return writeJson(
                            exchange,
                            HttpStatus.SERVICE_UNAVAILABLE,
                            "{\"code\":5003,\"message\":\"网关未发现可用服务实例："
                                    + service
                                    + "\",\"traceId\":\""
                                    + traceId
                                    + "\"}");
                }
                String query = original.getRawQuery();
                URI rewritten =
                        URI.create(
                                targetBase
                                        + (original.getRawPath() == null
                                                ? ""
                                                : original.getRawPath())
                                        + (query == null ? "" : "?" + query));
                exchange.getAttributes()
                        .put(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR, rewritten);
                log.debug("网关路由：{} -> {}", route.getId(), rewritten);
            }
        }
        return chain.filter(mutated);
    }

    /** Nacos 优先，其次静态兜底地址；都没有返回 null */
    private String resolveTargetBase(String service, String scheme) {
        NacosClient.Instance instance = nacosClient.choose(service);
        if (instance != null) {
            return scheme + "://" + instance.ip() + ":" + instance.port();
        }
        String fallback = properties.getDefaultTargets().get(service);
        if (!StringUtils.hasText(fallback)) {
            return null;
        }
        String base = fallback.trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        int schemeIndex = base.indexOf("://");
        if (schemeIndex > 0) {
            return scheme + base.substring(schemeIndex);
        }
        return scheme + "://" + base;
    }

    private Mono<Void> writeJson(ServerWebExchange exchange, HttpStatus status, String body) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse()
                .writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes)));
    }

    @Override
    public int getOrder() {
        return 10100;
    }

    /** 路由 id → Nacos 服务名 */
    static String serviceNameOf(String routeId) {
        if (routeId == null) {
            return null;
        }
        return switch (routeId) {
            case "evaluation-service" -> "evaluation-service";
            case "monolith-service", "monolith-ws" -> "monolith-service";
            default -> null;
        };
    }

    /** 解析链路 TraceId：优先合法 X-Trace-Id，其次 W3C traceparent，否则生成 32 位十六进制 */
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
