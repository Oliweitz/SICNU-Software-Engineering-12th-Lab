package com.example.module.log.reliable;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * pending 消息重试与死信转移
 *
 * <p>消费者崩溃或 DB 暂时不可用时，消息会停留在消费组 pending 列表。本任务每隔 {@code retry-interval-ms} 扫描一次，空闲超过阈值的消息 claim
 * 到当前消费者重试； 超过最大投递次数的消息转入死信流。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogRetryJob {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final ReliableLogConsumer consumer;

    private final MeterRegistry meterRegistry;

    @Scheduled(fixedDelayString = "${app.log.reliable.retry-interval-ms:15000}")
    public void retryPending() {
        try {
            StreamOperations<String, String, String> ops = redisTemplate.opsForStream();
            PendingMessagesSummary summary =
                    ops.pending(properties.getStreamKey(), properties.getGroup());
            if (summary == null || summary.getTotalPendingMessages() == 0) {
                return;
            }
            PendingMessages pending =
                    ops.pending(
                            properties.getStreamKey(),
                            properties.getGroup(),
                            Range.unbounded(),
                            100);
            for (PendingMessage message : pending) {
                if (message.getElapsedTimeSinceLastDelivery().getSeconds()
                        < properties.getRetryIdleSeconds()) {
                    continue;
                }
                if (message.getTotalDeliveryCount() >= properties.getMaxDeliveryAttempts()) {
                    deadLetter(message.getId());
                    continue;
                }
                List<MapRecord<String, String, String>> claimed =
                        ops.claim(
                                properties.getStreamKey(),
                                properties.getGroup(),
                                consumer.getConsumerName(),
                                Duration.ofSeconds(properties.getRetryIdleSeconds()),
                                message.getId());
                for (MapRecord<String, String, String> record : claimed) {
                    meterRegistry.counter("sys.log.retry").increment();
                    consumer.onMessage(record);
                }
            }
        } catch (Exception e) {
            log.warn("系统日志 pending 重试失败: {}", e.getMessage());
        }
    }

    private void deadLetter(RecordId id) {
        try {
            StreamOperations<String, String, String> ops = redisTemplate.opsForStream();
            List<MapRecord<String, String, String>> records =
                    ops.range(
                            properties.getStreamKey(), Range.closed(id.getValue(), id.getValue()));
            Map<String, String> fields = new HashMap<>();
            if (!records.isEmpty()) {
                fields.putAll(records.get(0).getValue());
            }
            fields.put("failedReason", "max-delivery-attempts");
            fields.put("failedAt", LocalDateTime.now().format(DATE_TIME));
            ops.add(properties.getDeadLetterKey(), fields);
            ops.acknowledge(properties.getStreamKey(), properties.getGroup(), id);
            ops.delete(properties.getStreamKey(), id);
            meterRegistry.counter("sys.log.dead.letter").increment();
            log.error("系统日志重试超限，已转入死信流: id={}, dlq={}", id, properties.getDeadLetterKey());
        } catch (Exception e) {
            log.error("系统日志转入死信流失败: id={}", id, e);
        }
    }
}
