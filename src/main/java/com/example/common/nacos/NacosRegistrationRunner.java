package com.example.common.nacos;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 启动时向 Nacos 注册单体实例（微服务拆分阶段 3）
 *
 * <p>默认关闭（{@code app.nacos.enabled=false}），不影响单体直接运行与测试；启用网关 + Nacos 联调时设置 {@code
 * NACOS_ENABLED=true}。通过 Nacos v1 HTTP Open API 注册**临时实例**（{@code ephemeral=true}）并每 4 秒发送心跳 （Nacos
 * 2.x 对无心跳实例 15 秒后判为不健康）；应用关闭时注销。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.nacos.enabled", havingValue = "true")
public class NacosRegistrationRunner implements ApplicationRunner, DisposableBean {

    private static final long HEARTBEAT_INTERVAL_MS = 4000;

    private final String serverAddr;

    private final String serviceName;

    private final String instanceIp;

    private final int port;

    private final HttpClient httpClient =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private ScheduledExecutorService heartbeatScheduler;

    public NacosRegistrationRunner(
            @Value("${app.nacos.server-addr:127.0.0.1:8848}") String serverAddr,
            @Value("${app.nacos.service-name:monolith-service}") String serviceName,
            @Value("${app.nacos.instance-ip:127.0.0.1}") String instanceIp,
            @Value("${server.port:8080}") int port) {
        this.serverAddr = serverAddr;
        this.serviceName = serviceName;
        this.instanceIp = instanceIp;
        this.port = port;
    }

    @Override
    public void run(ApplicationArguments args) {
        register();
    }

    @Override
    public void destroy() {
        deregister();
    }

    /** 注册当前实例为 Nacos 临时实例并启动心跳（失败只记日志，不影响应用启动） */
    public void register() {
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            HttpRequest.newBuilder(instanceUri())
                                    .timeout(Duration.ofSeconds(3))
                                    .POST(HttpRequest.BodyPublishers.noBody())
                                    .build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200 && response.body().contains("ok")) {
                log.info(
                        "已注册到 Nacos：service={}, instance={}:{}, server={}",
                        serviceName,
                        instanceIp,
                        port,
                        serverAddr);
                startHeartbeat();
            } else {
                log.warn("Nacos 注册失败：HTTP {}，body={}", response.statusCode(), response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Nacos 注册失败（不影响单体运行）：{}", e.getMessage());
        }
    }

    /** 注销当前实例（应用关闭时调用） */
    public void deregister() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
            heartbeatScheduler = null;
        }
        try {
            HttpResponse<String> response =
                    httpClient.send(
                            HttpRequest.newBuilder(instanceUri())
                                    .timeout(Duration.ofSeconds(2))
                                    .DELETE()
                                    .build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) {
                log.info("已从 Nacos 注销：service={}, {}:{}", serviceName, instanceIp, port);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.debug("Nacos 注销失败：{}", e.getMessage());
        }
    }

    private void startHeartbeat() {
        if (heartbeatScheduler != null) {
            return;
        }
        heartbeatScheduler =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {
                            Thread thread = new Thread(runnable, "nacos-heartbeat");
                            thread.setDaemon(true);
                            return thread;
                        });
        heartbeatScheduler.scheduleWithFixedDelay(
                this::sendBeat,
                HEARTBEAT_INTERVAL_MS,
                HEARTBEAT_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    private void sendBeat() {
        try {
            String beat =
                    "{\"cluster\":\"DEFAULT\",\"ip\":\""
                            + instanceIp
                            + "\",\"metadata\":{},\"port\":"
                            + port
                            + ",\"serviceName\":\"DEFAULT_GROUP@@"
                            + serviceName
                            + "\",\"ephemeral\":true}";
            URI uri =
                    URI.create(
                            baseUrl()
                                    + "/nacos/v1/ns/instance/beat?serviceName="
                                    + encode(serviceName)
                                    + "&ip="
                                    + encode(instanceIp)
                                    + "&port="
                                    + port
                                    + "&beat="
                                    + encode(beat));
            httpClient.send(
                    HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofSeconds(2))
                            .PUT(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.debug("Nacos 心跳发送失败：{}", e.getMessage());
        }
    }

    private URI instanceUri() {
        return URI.create(
                baseUrl()
                        + "/nacos/v1/ns/instance?serviceName="
                        + encode(serviceName)
                        + "&ip="
                        + encode(instanceIp)
                        + "&port="
                        + port
                        + "&ephemeral=true");
    }

    private String baseUrl() {
        String base = serverAddr.trim();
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
