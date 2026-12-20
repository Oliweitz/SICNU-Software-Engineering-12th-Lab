package com.example.gatewayservice.nacos;

import com.example.gatewayservice.config.GatewayProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Nacos HTTP Open API 客户端：服务发现 + 动态配置（微服务拆分阶段 3）
 *
 * <p>不引入 Nacos 客户端/gRPC 依赖，直接用 Nacos v1 HTTP Open API：
 *
 * <ul>
 *   <li>发现：后台定时拉取 {@code /nacos/v1/ns/instance/list}（healthyOnly=true），请求线程只读内存缓存并轮询；缓存为空时回退 {@code
 *       app.gateway.default-targets} 静态地址，保证 Nacos 不可用时演示不中断；
 *   <li>配置：后台定时拉取 {@code
 *       /nacos/v1/cs/configs?dataId=gateway-service.properties}，内容变更时打日志热更新，供限流等运行时策略实时读取。
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NacosClient {

    /** 参与服务发现的服务名（monolith 与评测服务；新模块按需扩充） */
    public static final List<String> SERVICES = List.of("monolith-service", "evaluation-service");

    private final GatewayProperties properties;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private final Map<String, List<Instance>> instances = new ConcurrentHashMap<>();

    private final Map<String, AtomicInteger> roundRobin = new ConcurrentHashMap<>();

    private final AtomicReference<Map<String, String>> config = new AtomicReference<>(Map.of());

    private ScheduledExecutorService scheduler;

    /** 服务实例（Nacos hosts 条目） */
    public record Instance(String ip, int port) {

        public String hostPort() {
            return ip + ":" + port;
        }
    }

    @PostConstruct
    public void start() {
        refreshDiscovery();
        refreshConfig();
        scheduler =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {
                            Thread thread = new Thread(runnable, "gateway-nacos-refresh");
                            thread.setDaemon(true);
                            return thread;
                        });
        scheduler.scheduleWithFixedDelay(
                this::refreshDiscovery,
                properties.getDiscoveryRefreshMs(),
                properties.getDiscoveryRefreshMs(),
                TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(
                this::refreshConfig,
                properties.getConfigPollMs(),
                properties.getConfigPollMs(),
                TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** 拉取所有关注服务的健康实例列表（失败保留旧缓存） */
    public void refreshDiscovery() {
        for (String service : SERVICES) {
            try {
                String url =
                        baseUrl()
                                + "/nacos/v1/ns/instance/list?serviceName="
                                + encode(service)
                                + "&healthyOnly=true";
                HttpResponse<String> response = get(url);
                if (response.statusCode() != 200) {
                    continue;
                }
                List<Instance> parsed = parseInstances(response.body(), objectMapper);
                List<Instance> previous = instances.put(service, parsed);
                if (previous == null || !previous.equals(parsed)) {
                    log.info(
                            "Nacos 服务实例更新：{} -> {} 个（{}）",
                            service,
                            parsed.size(),
                            parsed.stream().map(Instance::hostPort).toList());
                }
            } catch (Exception e) {
                log.debug("Nacos 发现刷新失败（沿用缓存）：service={}, reason={}", service, e.getMessage());
            }
        }
    }

    /** 按服务名轮询选择一个健康实例；无实例返回 null */
    public Instance choose(String service) {
        List<Instance> list = instances.getOrDefault(service, List.of());
        if (list.isEmpty()) {
            return null;
        }
        int index =
                Math.floorMod(
                        roundRobin
                                .computeIfAbsent(service, key -> new AtomicInteger())
                                .getAndIncrement(),
                        list.size());
        return list.get(index);
    }

    /** 拉取 Nacos 配置中心的 properties 文本并热更新内存快照 */
    public void refreshConfig() {
        try {
            String url =
                    baseUrl()
                            + "/nacos/v1/cs/configs?dataId="
                            + encode(properties.getConfigDataId())
                            + "&group="
                            + encode(properties.getConfigGroup());
            HttpResponse<String> response = get(url);
            if (response.statusCode() != 200) {
                return;
            }
            Map<String, String> parsed = parseProperties(response.body());
            Map<String, String> previous = config.get();
            if (!previous.equals(parsed)) {
                config.set(parsed);
                log.info("Nacos 配置热更新：dataId={}, values={}", properties.getConfigDataId(), parsed);
            }
        } catch (Exception e) {
            log.debug("Nacos 配置刷新失败（沿用旧配置）：{}", e.getMessage());
        }
    }

    public Map<String, String> config() {
        return config.get();
    }

    public String configValue(String key, String defaultValue) {
        return config.get().getOrDefault(key, defaultValue);
    }

    public Map<String, List<Instance>> instancesSnapshot() {
        return new LinkedHashMap<>(instances);
    }

    /** 解析 Nacos 实例列表响应（纯函数，便于单测） */
    public static List<Instance> parseInstances(String body, ObjectMapper objectMapper) {
        if (!StringUtils.hasText(body)) {
            return List.of();
        }
        try {
            JsonNode hosts = objectMapper.readTree(body).path("hosts");
            if (!hosts.isArray()) {
                return List.of();
            }
            List<Instance> result = new ArrayList<>();
            for (JsonNode host : hosts) {
                boolean healthy = host.path("healthy").asBoolean(true);
                boolean enabled = host.path("enabled").asBoolean(true);
                String ip = host.path("ip").asText("");
                int port = host.path("port").asInt(0);
                if (healthy && enabled && StringUtils.hasText(ip) && port > 0) {
                    result.add(new Instance(ip, port));
                }
            }
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 解析 Nacos 配置内容（properties 文本；# / ! 开头为注释，无 "=" 的行忽略） */
    public static Map<String, String> parseProperties(String content) {
        if (!StringUtils.hasText(content) || content.contains("config data not exist")) {
            return Map.of();
        }
        try {
            Properties loaded = new Properties();
            loaded.load(new java.io.StringReader(content));
            Map<String, String> map = new HashMap<>();
            for (String name : loaded.stringPropertyNames()) {
                map.put(name, loaded.getProperty(name));
            }
            return map;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private HttpResponse<String> get(String url) throws Exception {
        return httpClient.send(
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(2))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String baseUrl() {
        String base = properties.getNacosServerAddr().trim();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            base = "http://" + base;
        }
        return base;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
