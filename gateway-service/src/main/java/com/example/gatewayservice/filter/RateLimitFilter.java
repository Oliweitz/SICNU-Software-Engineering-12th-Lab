package com.example.gatewayservice.filter;

import com.example.gatewayservice.nacos.NacosClient;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 网关动态限流过滤器（微服务阶段 3「Nacos 配置热更新」落地示例）
 *
 * <p>读取 Nacos 配置中心的 {@code rateLimit.evaluation.qps}（0 或未配置 = 不限制）：对 {@code /api/v1/evaluations/**}
 * 做每秒固定窗口限流，超限返回 429 与 TraceId。在 Nacos 控制台修改该值后，网关后台轮询会自动刷新，**无需重启**。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitFilter implements GlobalFilter, Ordered {

    private final NacosClient nacosClient;

    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter();

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (path.startsWith("/api/v1/evaluations")) {
            int qps = parseQps(nacosClient.configValue("rateLimit.evaluation.qps", "0"));
            if (qps > 0) {
                exchange.getResponse().getHeaders().set("X-RateLimit-Limit", String.valueOf(qps));
                if (!limiter.tryAcquire("evaluation", qps)) {
                    String traceId =
                            exchange.getAttributeOrDefault(TraceRoutingFilter.TRACE_ATTR, "-");
                    exchange.getResponse().getHeaders().set("Retry-After", "1");
                    exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                    exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                    String body =
                            "{\"code\":429,\"message\":\"网关限流：评测接口超过 "
                                    + qps
                                    + " QPS（可在 Nacos 配置 rateLimit.evaluation.qps 热更新）\","
                                    + "\"traceId\":\""
                                    + traceId
                                    + "\"}";
                    return exchange.getResponse()
                            .writeWith(
                                    Mono.just(
                                            exchange.getResponse()
                                                    .bufferFactory()
                                                    .wrap(body.getBytes(StandardCharsets.UTF_8))));
                }
            }
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return 10200;
    }

    static int parseQps(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(text.trim()));
        } catch (NumberFormatException e) {
            log.debug("忽略非法限流配置 rateLimit.evaluation.qps={}", text);
            return 0;
        }
    }
}
