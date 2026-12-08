package com.example.module.log.reliable;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 可靠日志管道的可观测指标（Stream 长度 / pending 数 / 死信数）。 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogMetrics {

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final MeterRegistry meterRegistry;

    @PostConstruct
    void register() {
        Gauge.builder("sys.log.stream.length", this, ReliableLogMetrics::streamLength)
                .description("Redis Streams 中尚未处理/未删除的日志事件数")
                .register(meterRegistry);
        Gauge.builder("sys.log.stream.pending", this, ReliableLogMetrics::pendingCount)
                .description("消费组 pending（已投递未 ACK）的日志事件数")
                .register(meterRegistry);
        Gauge.builder("sys.log.stream.dead", this, ReliableLogMetrics::deadLetterSize)
                .description("系统日志死信流长度")
                .register(meterRegistry);
    }

    private double streamLength() {
        try {
            Long size = redisTemplate.opsForStream().size(properties.getStreamKey());
            return size == null ? 0 : size;
        } catch (Exception e) {
            log.debug("读取日志 Stream 长度失败: {}", e.getMessage());
            return 0;
        }
    }

    private double pendingCount() {
        try {
            PendingMessagesSummary summary =
                    redisTemplate
                            .opsForStream()
                            .pending(properties.getStreamKey(), properties.getGroup());
            return summary == null ? 0 : summary.getTotalPendingMessages();
        } catch (Exception e) {
            log.debug("读取日志 pending 数失败: {}", e.getMessage());
            return 0;
        }
    }

    private double deadLetterSize() {
        try {
            Long size = redisTemplate.opsForStream().size(properties.getDeadLetterKey());
            return size == null ? 0 : size;
        } catch (Exception e) {
            log.debug("读取日志死信流长度失败: {}", e.getMessage());
            return 0;
        }
    }
}
