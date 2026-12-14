package com.example.module.log.reliable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.log.entity.SysLog;
import com.example.module.log.support.LogInstanceIdProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

/** ReliableLogPipeline 异步化与熔断行为测试（手写桩，不依赖 Mockito） */
class ReliableLogPipelineTest {

    private final LogInstanceIdProvider instanceIdProvider =
            new LogInstanceIdProvider("test-instance", 8080);

    @Test
    void recordReturnsImmediatelyEvenWhenRedisEnqueueBlocks() throws Exception {
        ReliableLogProperties properties = new ReliableLogProperties();
        MeterRegistry registry = new SimpleMeterRegistry();
        CountDownLatch enqueueStarted = new CountDownLatch(1);
        CountDownLatch releaseEnqueue = new CountDownLatch(1);
        AtomicInteger produced = new AtomicInteger();
        ReliableLogProducer producer =
                new ReliableLogProducer(null, null, properties) {
                    @Override
                    public void enqueue(SysLog entry) {
                        enqueueStarted.countDown();
                        try {
                            releaseEnqueue.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        produced.incrementAndGet();
                    }
                };
        AtomicInteger persisted = new AtomicInteger();
        SysLogPersistence persistence = stubPersistence(registry, persisted);
        ReliableLogPipeline pipeline =
                new ReliableLogPipeline(
                        properties, producer, persistence, instanceIdProvider, registry, null);
        pipeline.start();
        try {
            long start = System.nanoTime();
            pipeline.record(entry("first"));
            pipeline.record(entry("second"));
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertTrue(elapsedMs < 500, "record() 不应等待 Redis 阻塞，实际耗时 " + elapsedMs + "ms");
            assertTrue(enqueueStarted.await(3, TimeUnit.SECONDS), "写线程应已开始处理第一条日志");
            assertEquals(2, registry.get("sys.log.async.enqueued").counter().count());
            releaseEnqueue.countDown();
            awaitTrue(() -> produced.get() == 2, 3000);
            assertEquals(0, persisted.get());
        } finally {
            releaseEnqueue.countDown();
            pipeline.shutdown();
        }
    }

    @Test
    void redisFailureOpensCircuitAndFallsBackToDatabase() throws Exception {
        ReliableLogProperties properties = new ReliableLogProperties();
        properties.setFallbackCooldownMs(60_000);
        MeterRegistry registry = new SimpleMeterRegistry();
        AtomicInteger producerCalls = new AtomicInteger();
        ReliableLogProducer producer =
                new ReliableLogProducer(null, null, properties) {
                    @Override
                    public void enqueue(SysLog entry) {
                        producerCalls.incrementAndGet();
                        throw new IllegalStateException("redis down");
                    }
                };
        AtomicInteger persisted = new AtomicInteger();
        SysLogPersistence persistence = stubPersistence(registry, persisted);
        ReliableLogPipeline pipeline =
                new ReliableLogPipeline(
                        properties, producer, persistence, instanceIdProvider, registry, null);
        pipeline.start();
        try {
            pipeline.record(entry("one"));
            pipeline.record(entry("two"));
            pipeline.record(entry("three"));
            awaitTrue(() -> persisted.get() == 3, 3000);
            assertEquals(1, producerCalls.get(), "熔断打开后不应再尝试 Redis");
            assertEquals(1, registry.get("sys.log.enqueue.failed").counter().count());
            assertEquals(2, registry.get("sys.log.fallback.circuit_open").counter().count());
        } finally {
            pipeline.shutdown();
        }
    }

    @Test
    void probeDetectsOutageAtStartupAndRecovery() throws Exception {
        ReliableLogProperties properties = new ReliableLogProperties();
        properties.setFallbackCooldownMs(60_000);
        MeterRegistry registry = new SimpleMeterRegistry();
        AtomicBoolean redisUp = new AtomicBoolean(false);
        StringRedisTemplate redis =
                new StringRedisTemplate() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> T execute(RedisCallback<T> action) {
                        if (!redisUp.get()) {
                            throw new IllegalStateException("redis down");
                        }
                        return (T) "PONG";
                    }
                };
        AtomicInteger producerCalls = new AtomicInteger();
        ReliableLogProducer producer =
                new ReliableLogProducer(null, null, properties) {
                    @Override
                    public void enqueue(SysLog entry) {
                        producerCalls.incrementAndGet();
                    }
                };
        AtomicInteger persisted = new AtomicInteger();
        SysLogPersistence persistence = stubPersistence(registry, persisted);
        ReliableLogPipeline pipeline =
                new ReliableLogPipeline(
                        properties, producer, persistence, instanceIdProvider, registry, redis);
        pipeline.start();
        try {
            // 启动期探测发现 Redis 不可用 → 熔断打开，日志直写 DB
            pipeline.probeRedis();
            pipeline.record(entry("during-outage"));
            awaitTrue(() -> persisted.get() == 1, 3000);
            assertEquals(0, producerCalls.get());
            assertTrue(registry.get("sys.log.fallback.circuit_open").counter().count() >= 1);

            // Redis 恢复 → 探测闭合熔断，日志切回 Streams
            redisUp.set(true);
            pipeline.probeRedis();
            pipeline.record(entry("after-recovery"));
            awaitTrue(() -> producerCalls.get() == 1, 3000);
            assertEquals(1, persisted.get());
        } finally {
            pipeline.shutdown();
        }
    }

    @Test
    void directBatchWriteFailureRequeuesAndRetriesWithoutLosingLogs() throws Exception {
        ReliableLogProperties properties = new ReliableLogProperties();
        properties.setEnabled(false);
        MeterRegistry registry = new SimpleMeterRegistry();
        AtomicInteger persistCalls = new AtomicInteger();
        AtomicInteger persisted = new AtomicInteger();
        SysLogPersistence persistence =
                new SysLogPersistence(null, instanceIdProvider, registry) {
                    @Override
                    public void persist(SysLog entry) {
                        persisted.incrementAndGet();
                    }

                    @Override
                    public void persistBatch(List<SysLog> entries) {
                        if (persistCalls.getAndIncrement() == 0) {
                            throw new IllegalStateException("db temporarily down");
                        }
                        persisted.addAndGet(entries.size());
                    }
                };
        ReliableLogProducer producer =
                new ReliableLogProducer(null, null, properties) {
                    @Override
                    public void enqueue(SysLog entry) {
                        throw new AssertionError("关闭可靠投递时不应写入 Redis");
                    }
                };
        ReliableLogPipeline pipeline =
                new ReliableLogPipeline(
                        properties, producer, persistence, instanceIdProvider, registry, null);
        pipeline.start();
        try {
            pipeline.record(entry("retry-1"));
            pipeline.record(entry("retry-2"));
            pipeline.record(entry("retry-3"));
            awaitTrue(() -> persisted.get() == 3, 5000);
            assertTrue(persistCalls.get() >= 2, "首次写库失败后应退避重试");
            assertEquals(1, registry.get("sys.log.async.error").counter().count());
        } finally {
            pipeline.shutdown();
        }
    }

    private SysLogPersistence stubPersistence(MeterRegistry registry, AtomicInteger persisted) {
        return new SysLogPersistence(null, instanceIdProvider, registry) {
            @Override
            public void persist(SysLog entry) {
                persisted.incrementAndGet();
            }

            @Override
            public void persistBatch(List<SysLog> entries) {
                persisted.addAndGet(entries.size());
            }
        };
    }

    private SysLog entry(String action) {
        SysLog entry = new SysLog();
        entry.setLogType("OPERATION");
        entry.setLogLevel("INFO");
        entry.setModule("system");
        entry.setAction(action);
        entry.setUri("/api/v1/test");
        entry.setSuccess(1);
        return entry;
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("等待条件超时");
            }
            Thread.sleep(20);
        }
    }
}
