package com.example.gatewayservice.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关路由表（前端只访问网关，微服务拆分阶段 3）
 *
 * <p>路由的 uri 仅作占位（{@code http://upstream.invalid}），实际上游主机由 {@code TraceRoutingFilter} 按 Nacos
 * 服务实例（或静态兜底地址）动态改写。
 *
 * <ul>
 *   <li>{@code /api/v1/evaluations/**} → evaluation-service（独立评测服务）
 *   <li>{@code /api/**} → monolith-service（模块化单体：认证/班级/任务/试讲/批阅/直播/跟读等）
 *   <li>{@code /ws/**} → monolith-service（虚拟课堂 WebSocket，保留升级头）
 * </ul>
 */
@Configuration
public class GatewayRoutesConfiguration {

    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
                .route(
                        "evaluation-service",
                        route ->
                                route.path("/api/v1/evaluations", "/api/v1/evaluations/**")
                                        .uri("http://upstream.invalid"))
                .route("monolith-ws", route -> route.path("/ws/**").uri("ws://upstream.invalid"))
                .route(
                        "monolith-service",
                        route -> route.path("/api/**").uri("http://upstream.invalid"))
                .build();
    }
}
