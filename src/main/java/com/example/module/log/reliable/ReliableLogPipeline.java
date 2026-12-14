package com.example.module.log.reliable;

import com.example.module.log.entity.SysLog;
import com.example.module.log.support.LogInstanceIdProvider;
import com.example.module.log.support.LogSanitizer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 日志可靠写入入口（请求线程永不等待 Redis / 数据库）
 *
 * <p>请求线程只做 O(1) 的内存队列入队；独立的 {@code log-writer} 线程负责后续投递：
 *
 * <ul>
 *   <li>正常：XADD 到 Redis Stream（AOF），再由消费组异步落库；
 *   <li>Redis 不可用：熔断期间直接在当前写线程直写 MySQL，不再反复尝试连接（DEF-01 修复）；
 *   <li>关闭开关：写线程直接落库。
 * </ul>
 *
 * <p>Redis 可用性由启动期 + 后台定时探测维护：探测失败立即打开熔断（{@code fallback-cooldown-ms}）， 探测成功自动恢复 Streams
 * 投递，避免每个请求/每条日志都要先撞一次连接超时。
 */
@Slf4j
@Component
public class ReliableLogPipeline {

    private final ReliableLogProperties properties;

    private final ReliableLogProducer producer;

    private final SysLogPersistence persistence;

    private final LogInstanceIdProvider instanceIdProvider;

    private final MeterRegistry meterRegistry;

    private final StringRedisTemplate redisTemplate;

    /** 直写 DB 失败后的重试退避，避免数据库故障时写线程空转 */
    private static final long RETRY_BACKOFF_MS = 500;

    /** 请求线程入队、写线程消费的有界双端队列；写库失败可放回队首重试（容量见 async-queue-capacity） */
    private final LinkedBlockingDeque<SysLog> queue;

    /** Redis 熔断截止时间；期间跳过 XADD，直接写库，避免每条日志都等待连接/命令超时 */
    private final AtomicLong redisUnavailableUntil = new AtomicLong(0);

    /** 是否已经做过至少一次启动期探测 */
    private final AtomicBoolean probed = new AtomicBoolean(false);

    private volatile boolean running;

    private Thread worker;

    public ReliableLogPipeline(
            ReliableLogProperties properties,
            ReliableLogProducer producer,
            SysLogPersistence persistence,
            LogInstanceIdProvider instanceIdProvider,
            MeterRegistry meterRegistry,
            StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.producer = producer;
        this.persistence = persistence;
        this.instanceIdProvider = instanceIdProvider;
        this.meterRegistry = meterRegistry;
        this.redisTemplate = redisTemplate;
        this.queue = new LinkedBlockingDeque<>(Math.max(100, properties.getAsyncQueueCapacity()));
    }

    @PostConstruct
    void start() {
        running = true;
        Gauge.builder("sys.log.queue.size", queue, BlockingQueue::size)
                .description("等待投递 Redis Stream 或直写数据库的日志条数")
                .register(meterRegistry);

        worker = new Thread(this::runWorker, "log-writer");
        worker.setDaemon(true);
        worker.start();
    }

    @PreDestroy
    void shutdown() {
        running = false;
        Thread current = worker;
        if (current == null) {
            return;
        }
        try {
            current.join(5000);
            if (current.isAlive()) {
                log.warn("日志异步队列关闭超时，仍有 {} 条待处理", queue.size());
                current.interrupt();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 请求线程调用：只入内存队列，立即返回，不等待任何网络/磁盘 IO */
    public void record(SysLog entry) {
        if (entry == null) {
            return;
        }
        prepare(entry);
        if (queue.offer(entry)) {
            meterRegistry.counter("sys.log.async.enqueued").increment();
            return;
        }
        // 极端积压（例如 Redis 与 DB 同时故障）：宁可退化为当前线程直写，也不丢审计日志
        meterRegistry.counter("sys.log.async.rejected").increment();
        log.warn("日志异步队列已满（容量 {}），回退为当前线程直写数据库", properties.getAsyncQueueCapacity());
        persistence.persist(entry);
    }

    private void runWorker() {
        while (running || !queue.isEmpty()) {
            SysLog entry;
            try {
                entry = queue.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (entry == null) {
                continue;
            }
            try {
                if (isDirectDbMode()) {
                    persistDirectBatch(entry);
                } else {
                    dispatchViaRedis(entry);
                }
            } catch (Throwable e) {
                meterRegistry.counter("sys.log.async.error").increment();
                log.error("日志异步写入失败: type={}, uri={}", entry.getLogType(), entry.getUri(), e);
                // 失败批次已放回队首（见 requeueBatch），这里只做退避避免故障期间空转
                try {
                    Thread.sleep(RETRY_BACKOFF_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private boolean isDirectDbMode() {
        return !properties.isEnabled() || System.currentTimeMillis() < redisUnavailableUntil.get();
    }

    /** 熔断/关闭可靠投递时：取队首并顺带 drain 一批，单条 SQL 批量直写 DB */
    private void persistDirectBatch(SysLog first) {
        int batchSize = Math.max(1, properties.getPersistBatchSize());
        List<SysLog> batch = new ArrayList<>(batchSize);
        batch.add(first);
        if (batchSize > 1) {
            queue.drainTo(batch, batchSize - 1);
        }
        if (properties.isEnabled()) {
            meterRegistry.counter("sys.log.fallback.circuit_open").increment(batch.size());
        }
        try {
            persistence.persistBatch(batch);
        } catch (RuntimeException e) {
            requeueBatch(batch);
            throw e;
        }
    }

    private void dispatchViaRedis(SysLog entry) {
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
            try {
                persistence.persist(entry);
            } catch (RuntimeException persistError) {
                requeueBatch(List.of(entry));
                throw persistError;
            }
        }
    }

    /** 写库失败时按原顺序放回队首，等待下一轮退避重试；队列也满时才丢弃并计入 rejected */
    private void requeueBatch(List<SysLog> batch) {
        int dropped = 0;
        for (int i = batch.size() - 1; i >= 0; i--) {
            if (!queue.offerFirst(batch.get(i))) {
                dropped++;
            }
        }
        if (dropped > 0) {
            meterRegistry.counter("sys.log.async.rejected").increment(dropped);
            log.error("日志队列已满，写库失败后无法放回，丢失 {} 条日志", dropped);
        }
    }

    /**
     * Redis 可用性探测：启动后立即探测一次，之后仅在熔断打开时按间隔重试恢复
     *
     * <p>运行在 Spring 调度线程池中，不占用请求线程；探测失败持续保持熔断（日志直写 DB）， 成功则自动闭合熔断，切回 Redis Streams。
     */
    @Scheduled(
            fixedDelayString = "${app.log.reliable.probe-interval-ms:5000}",
            initialDelayString = "${app.log.reliable.probe-initial-delay-ms:0}")
    public void probeRedis() {
        if (!properties.isEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean firstProbe = !probed.getAndSet(true);
        if (!firstProbe && now >= redisUnavailableUntil.get()) {
            return;
        }
        try {
            String pong = redisTemplate.execute((RedisCallback<String>) RedisConnection::ping);
            if ("PONG".equalsIgnoreCase(pong)) {
                boolean wasOpen = redisUnavailableUntil.getAndSet(0) > 0;
                if (wasOpen) {
                    log.info("Redis 可用性恢复，日志可靠写入切回 Redis Streams");
                }
            } else {
                redisUnavailableUntil.set(now + properties.getFallbackCooldownMs());
            }
        } catch (Exception e) {
            redisUnavailableUntil.set(now + properties.getFallbackCooldownMs());
            log.debug("Redis 可用性探测失败，日志写入走数据库直写: {}", e.getMessage());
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
