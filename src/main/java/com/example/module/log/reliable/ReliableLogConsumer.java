package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.example.module.log.support.LogInstanceIdProvider;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Redis Streams 日志消费者
 *
 * <p>消息解码后进入内存缓冲，由定时刷新按批落库（单批 {@code persist-batch-size} 条， 最多等待 {@code flush-interval-ms}）；落库成功后批量
 * ACK + XDEL， 失败保留 pending 由重试任务再处理。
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

    /** 单次 flush 最多连续处理的批次数，避免极端积压下长时间占用调度线程 */
    private static final int MAX_BATCHES_PER_FLUSH = 20;

    private final LogEventCodec codec;

    private final SysLogPersistence persistence;

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final MeterRegistry meterRegistry;

    private final LogInstanceIdProvider instanceIdProvider;

    /** 已解码、等待批量落库的日志 */
    private final Queue<PendingLog> buffer = new ConcurrentLinkedQueue<>();

    private String consumerName;

    private record PendingLog(MapRecord<String, String, String> record, SysLog entry) {}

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
            buffer.add(new PendingLog(record, entry));
        } catch (IllegalArgumentException e) {
            // 毒消息：重试也不会成功，转入死信流留待人工处理
            deadLetter(record, "decode-error: " + e.getMessage());
        } catch (Exception e) {
            // 极端情况下的缓冲异常：保留 pending，等待重试任务
            meterRegistry.counter("sys.log.consume.failed").increment();
            log.warn(
                    "系统日志消费失败，保留 pending 等待重试: streamId={}, error={}",
                    record.getId(),
                    e.getMessage());
        }
    }

    /** 定时批量落库并 ACK；落库失败时本批消息留在 pending，由重试任务兜底 */
    @Scheduled(fixedDelayString = "${app.log.reliable.flush-interval-ms:500}")
    public void flush() {
        for (int round = 0; round < MAX_BATCHES_PER_FLUSH; round++) {
            List<PendingLog> batch = new ArrayList<>(properties.getPersistBatchSize());
            for (int i = 0; i < properties.getPersistBatchSize(); i++) {
                PendingLog next = buffer.poll();
                if (next == null) {
                    break;
                }
                batch.add(next);
            }
            if (batch.isEmpty()) {
                return;
            }
            List<SysLog> entries = new ArrayList<>(batch.size());
            for (PendingLog pendingLog : batch) {
                entries.add(pendingLog.entry());
            }
            try {
                persistence.persistBatch(entries);
                ackAndDeleteBatch(batch);
                meterRegistry.counter("sys.log.consume.success").increment(batch.size());
                meterRegistry.counter("sys.log.batch.flush").increment();
            } catch (Exception e) {
                meterRegistry.counter("sys.log.consume.failed").increment(batch.size());
                // 放回内存缓冲，下轮 flush（500ms 后）直接重试，避免等待 30s pending 巡检
                buffer.addAll(batch);
                log.warn("系统日志批量落库失败，{} 条放回缓冲等待重试: {}", batch.size(), e.getMessage());
                return;
            }
        }
    }

    @PreDestroy
    void flushOnShutdown() {
        try {
            flush();
        } catch (Exception e) {
            log.warn("应用关闭时刷新日志缓冲失败: {}", e.getMessage());
        }
    }

    /** 批量 ACK + 删除：一次 round-trip 处理整批，避免 Redis 故障时逐条超时拖满调度线程 */
    private void ackAndDeleteBatch(List<PendingLog> batch) {
        if (batch.isEmpty()) {
            return;
        }
        RecordId[] ids =
                batch.stream()
                        .map(pendingLog -> pendingLog.record().getId())
                        .toArray(RecordId[]::new);
        try {
            redisTemplate
                    .opsForStream()
                    .acknowledge(properties.getStreamKey(), properties.getGroup(), ids);
            redisTemplate.opsForStream().delete(properties.getStreamKey(), ids);
        } catch (Exception e) {
            // ACK 失败会由 pending 重试兜底；这里只记录，不影响业务
            log.warn("系统日志批量 ACK/DEL 失败: size={}, error={}", batch.size(), e.getMessage());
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
