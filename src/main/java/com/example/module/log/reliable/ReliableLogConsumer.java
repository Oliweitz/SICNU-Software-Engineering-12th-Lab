package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.example.module.log.support.LogInstanceIdProvider;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.stereotype.Component;

/**
 * Redis Streams 日志消费者：落库成功后 ACK + XDEL；失败保留 pending 由重试任务再处理。
 *
 * <p>解码失败等毒消息直接转入死信流，避免无限重试。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogConsumer
        implements StreamListener<String, MapRecord<String, String, String>> {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LogEventCodec codec;

    private final SysLogPersistence persistence;

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final MeterRegistry meterRegistry;

    private final LogInstanceIdProvider instanceIdProvider;

    private String consumerName;

    @PostConstruct
    void init() {
        consumerName =
                instanceIdProvider.getInstanceId()
                        + "-"
                        + UUID.randomUUID().toString().substring(0, 8);
    }

    public String getConsumerName() {
        return consumerName;
    }

    @Override
    public void onMessage(MapRecord<String, String, String> record) {
        String payload = record.getValue().get("payload");
        if (payload == null || payload.isBlank()) {
            deadLetter(record, "missing-payload");
            return;
        }
        try {
            SysLog entry = codec.decode(payload);
            persistence.persist(entry);
            ackAndDelete(record);
            meterRegistry.counter("sys.log.consume.success").increment();
        } catch (IllegalArgumentException e) {
            // 毒消息：重试也不会成功，转入死信流留待人工处理
            deadLetter(record, "decode-error: " + e.getMessage());
        } catch (Exception e) {
            // 数据库暂不可用等可恢复故障：保留 pending，等待重试任务
            meterRegistry.counter("sys.log.consume.failed").increment();
            log.warn(
                    "系统日志消费失败，保留 pending 等待重试: streamId={}, error={}",
                    record.getId(),
                    e.getMessage());
        }
    }

    private void ackAndDelete(MapRecord<String, String, String> record) {
        try {
            redisTemplate
                    .opsForStream()
                    .acknowledge(properties.getStreamKey(), properties.getGroup(), record.getId());
            redisTemplate.opsForStream().delete(properties.getStreamKey(), record.getId());
        } catch (Exception e) {
            // ACK 失败会由 pending 重试兜底；这里只记录，不影响业务
            log.warn("系统日志 ACK/DEL 失败: streamId={}, error={}", record.getId(), e.getMessage());
        }
    }

    private void deadLetter(MapRecord<String, String, String> record, String reason) {
        try {
            Map<String, String> fields = new HashMap<>(record.getValue());
            fields.put("failedReason", reason);
            fields.put("failedAt", LocalDateTime.now().format(DATE_TIME));
            redisTemplate.opsForStream().add(properties.getDeadLetterKey(), fields);
            redisTemplate
                    .opsForStream()
                    .acknowledge(properties.getStreamKey(), properties.getGroup(), record.getId());
            redisTemplate.opsForStream().delete(properties.getStreamKey(), record.getId());
            meterRegistry.counter("sys.log.dead.letter").increment();
            log.error(
                    "系统日志转入死信流: streamId={}, reason={}, dlq={}",
                    record.getId(),
                    reason,
                    properties.getDeadLetterKey());
        } catch (Exception e) {
            log.error("系统日志转入死信流失败: streamId={}", record.getId(), e);
        }
    }
}
