package com.example.evaluationservice.config;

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
 * 评测服务启动时向 Nacos 注册实例（微服务阶段 3）
 *
 * <p>默认关闭（{@code app.nacos.enabled=false}）；启用网关联调时设置 {@code NACOS_ENABLED=true}。 以临时实例注册并每 4
 * 秒发送心跳；支持多实例（不同端口）注册，由网关按 Nacos 服务列表轮询实现水平扩容。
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
            @Value("${app.nacos.service-name:evaluation-service}") String serviceName,
            @Value("${app.nacos.instance-ip:127.0.0.1}") String instanceIp,
            @Value("${server.port:8081}") int port) {
        this.serverAddr = serverAddr;
        this.serviceName = serviceName;
        this.instanceIp = instanceIp;
        this.port = port;
    }

    @Override
    public void run(ApplicationArguments args) {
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
                        "评测服务已注册到 Nacos：service={}, instance={}:{}", serviceName, instanceIp, port);
                startHeartbeat();
            } else {
                log.warn("评测服务 Nacos 注册失败：HTTP {}，body={}", response.statusCode(), response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("评测服务 Nacos 注册失败（不影响本地运行）：{}", e.getMessage());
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
            log.debug("评测服务 Nacos 心跳发送失败：{}", e.getMessage());
        }
    }

    @Override
    public void destroy() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
            heartbeatScheduler = null;
        }
        try {
            httpClient.send(
                    HttpRequest.newBuilder(instanceUri())
                            .timeout(Duration.ofSeconds(2))
                            .DELETE()
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.debug("评测服务 Nacos 注销失败：{}", e.getMessage());
        }
    }

    private URI instanceUri() {
        return URI.create(
                baseUrl()
                        + "/nacos/v1/ns/instance?serviceName="
                        + URLEncoder.encode(serviceName, StandardCharsets.UTF_8)
                        + "&ip="
                        + URLEncoder.encode(instanceIp, StandardCharsets.UTF_8)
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
