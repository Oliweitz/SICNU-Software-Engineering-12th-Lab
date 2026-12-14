package com.example.module.log.reliable;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 可靠日志管道的可观测指标（Stream 长度 / pending 数 / 死信数）
 *
 * <p>指标值由独立后台线程每 5 秒刷新并缓存为本地原子值；Prometheus 抓取时只读本地缓存， 不会在抓取/请求线程里同步访问 Redis（避免 Redis 故障拖慢
 * /actuator/prometheus）。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogMetrics {

    private static final long REFRESH_INTERVAL_SECONDS = 5;

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final MeterRegistry meterRegistry;

    private final AtomicLong streamLength = new AtomicLong();

    private final AtomicLong pendingCount = new AtomicLong();

    private final AtomicLong deadLetterSize = new AtomicLong();

    private final ScheduledExecutorService refresher =
            Executors.newSingleThreadScheduledExecutor(
                    runnable -> {
                        Thread thread = new Thread(runnable, "log-metrics-refresh");
                        thread.setDaemon(true);
                        return thread;
                    });

    @PostConstruct
    void register() {
        Gauge.builder("sys.log.stream.length", streamLength, value -> value.get())
                .description("Redis Streams 中尚未处理/未删除的日志事件数（每 5 秒刷新）")
                .register(meterRegistry);
        Gauge.builder("sys.log.stream.pending", pendingCount, value -> value.get())
                .description("消费组 pending（已投递未 ACK）的日志事件数（每 5 秒刷新）")
                .register(meterRegistry);
        Gauge.builder("sys.log.stream.dead", deadLetterSize, value -> value.get())
                .description("系统日志死信流长度（每 5 秒刷新）")
                .register(meterRegistry);
        refresher.scheduleWithFixedDelay(
                this::refresh, 0, REFRESH_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        refresher.shutdownNow();
    }

    private void refresh() {
        try {
            Long size = redisTemplate.opsForStream().size(properties.getStreamKey());
            streamLength.set(size == null ? 0 : size);
        } catch (Exception e) {
            log.debug("读取日志 Stream 长度失败: {}", e.getMessage());
        }
        try {
            PendingMessagesSummary summary =
                    redisTemplate
                            .opsForStream()
                            .pending(properties.getStreamKey(), properties.getGroup());
            pendingCount.set(summary == null ? 0 : summary.getTotalPendingMessages());
        } catch (Exception e) {
            log.debug("读取日志 pending 数失败: {}", e.getMessage());
        }
        try {
            Long size = redisTemplate.opsForStream().size(properties.getDeadLetterKey());
            deadLetterSize.set(size == null ? 0 : size);
        } catch (Exception e) {
            log.debug("读取日志死信流长度失败: {}", e.getMessage());
        }
    }
}
