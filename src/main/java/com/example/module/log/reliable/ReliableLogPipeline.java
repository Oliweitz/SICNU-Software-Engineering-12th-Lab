package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.example.module.log.support.LogInstanceIdProvider;
import com.example.module.log.support.LogSanitizer;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 日志可靠写入入口
 *
 * <p>可靠性策略：
 *
 * <ul>
 *   <li>正常：同步 XADD 到 Redis Stream（AOF），再由消费组异步落库；
 *   <li>Redis 不可用：回退为当前线程直写 MySQL，宁可增加少量延迟也不丢审计日志；
 *   <li>关闭开关：直接同步写 MySQL。
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReliableLogPipeline {

    private final ReliableLogProperties properties;

    private final ReliableLogProducer producer;

    private final SysLogPersistence persistence;

    private final LogInstanceIdProvider instanceIdProvider;

    private final MeterRegistry meterRegistry;

    /** Redis 熔断截止时间；期间跳过 XADD，直接写库，避免每个请求都等待连接/命令超时 */
    private final AtomicLong redisUnavailableUntil = new AtomicLong(0);

    public void record(SysLog entry) {
        if (entry == null) {
            return;
        }
        prepare(entry);
        if (!properties.isEnabled()) {
            persistence.persist(entry);
            return;
        }
        if (System.currentTimeMillis() < redisUnavailableUntil.get()) {
            meterRegistry.counter("sys.log.fallback.circuit_open").increment();
            persistence.persist(entry);
            return;
        }
        try {
            producer.enqueue(entry);
            redisUnavailableUntil.set(0);
            meterRegistry.counter("sys.log.enqueued").increment();
        } catch (Exception e) {
            redisUnavailableUntil.set(
                    System.currentTimeMillis() + properties.getFallbackCooldownMs());
            meterRegistry.counter("sys.log.enqueue.failed").increment();
            meterRegistry.counter("sys.log.fallback.direct_db").increment();
            log.warn("Redis Streams 入队失败，回退直写数据库: {}", e.getMessage());
            persistence.persist(entry);
        }
    }

    private void prepare(SysLog entry) {
        if (!StringUtils.hasText(entry.getEventId())) {
            entry.setEventId(UUID.randomUUID().toString());
        }
        if (entry.getCreatedAt() == null) {
            entry.setCreatedAt(LocalDateTime.now());
        }
        if (!StringUtils.hasText(entry.getInstanceId())) {
            entry.setInstanceId(LogSanitizer.truncate(instanceIdProvider.getInstanceId(), 100));
        }
    }
}
