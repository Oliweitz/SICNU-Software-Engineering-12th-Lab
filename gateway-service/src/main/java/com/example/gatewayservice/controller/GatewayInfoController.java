package com.example.gatewayservice.controller;

import com.example.gatewayservice.config.GatewayProperties;
import com.example.gatewayservice.filter.TraceRoutingFilter;
import com.example.gatewayservice.nacos.NacosClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

/**
 * 网关自检 / 演示信息接口（不经过 Nacos 路由）
 *
 * <p>{@code GET /gateway/info} 返回当前 Nacos 发现的实例列表、热更新配置快照与本次请求 TraceId，便于答辩演示与排障。
 */
@RestController
@RequiredArgsConstructor
public class GatewayInfoController {

    private final NacosClient nacosClient;

    private final GatewayProperties properties;

    @GetMapping("/gateway/info")
    public Map<String, Object> info(ServerWebExchange exchange) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("application", "gateway-service");
        result.put("nacosServer", properties.getNacosServerAddr());
        result.put("traceId", exchange.getAttributeOrDefault(TraceRoutingFilter.TRACE_ATTR, "-"));
        result.put("config", nacosClient.config());
        Map<String, Object> services = new LinkedHashMap<>();
        nacosClient
                .instancesSnapshot()
                .forEach(
                        (name, list) ->
                                services.put(
                                        name,
                                        list.stream()
                                                .map(NacosClient.Instance::hostPort)
                                                .toList()));
        result.put("services", services);
        result.put("defaultTargets", properties.getDefaultTargets());
        result.put(
                "routes",
                List.of(
                        "/api/v1/evaluations/** -> evaluation-service",
                        "/api/** -> monolith-service",
                        "/ws/** -> monolith-service (WebSocket)"));
        return result;
    }
}
