package com.example.gatewayservice.config;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 网关配置（application.yml 的 {@code app.gateway.*} 节） */
@Data
@Component("appGatewayProperties")
@ConfigurationProperties(prefix = "app.gateway")
public class GatewayProperties {

    /** Nacos 地址（HTTP Open API，默认 8848） */
    private String nacosServerAddr = "127.0.0.1:8848";

    /** 配置中心 dataId（默认为 properties 文本格式） */
    private String configDataId = "gateway-service.properties";

    /** 配置中心 group */
    private String configGroup = "DEFAULT_GROUP";

    /** 拉取动态配置的轮询间隔（毫秒） */
    private long configPollMs = 3000;

    /** 刷新 Nacos 服务实例列表的间隔（毫秒） */
    private long discoveryRefreshMs = 2000;

    /**
     * Nacos 无可用实例时的静态兜底地址（保证 Nacos 停机时演示不中断）
     *
     * <p>key 为 Nacos 服务名，value 为 http(s) 基地址；WebSocket 路由会自动把 scheme 换成 ws(s)。
     */
    private Map<String, String> defaultTargets =
            new LinkedHashMap<>(
                    Map.of(
                            "monolith-service", "http://127.0.0.1:8080",
                            "evaluation-service", "http://127.0.0.1:8081"));
}
