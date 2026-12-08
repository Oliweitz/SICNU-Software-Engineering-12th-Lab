package com.example.module.log.reliable;

import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 消费组与消费者生命周期管理
 *
 * <p>启动时尝试创建消费组并启动消费者；Redis 暂不可用时只记警告， 之后每 30 秒重试，恢复后自动继续消费。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogGroupManager {

    private static final String BUSY_GROUP = "BUSYGROUP";

    private final StringRedisTemplate redisTemplate;

    private final ReliableLogProperties properties;

    private final StreamMessageListenerContainer<String, MapRecord<String, String, String>>
            container;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        ensureGroupAndStart();
    }

    @Scheduled(
            fixedDelayString = "${app.log.reliable.group-check-interval-ms:30000}",
            initialDelayString = "${app.log.reliable.group-check-interval-ms:30000}")
    public void scheduledCheck() {
        ensureGroupAndStart();
    }

    public void ensureGroupAndStart() {
        try {
            createGroupIfMissing();
            if (!container.isRunning()) {
                container.start();
                log.info(
                        "可靠日志消费者已启动: stream={}, group={}",
                        properties.getStreamKey(),
                        properties.getGroup());
            }
        } catch (Exception e) {
            log.warn("Redis Streams 消费组/消费者未就绪（稍后重试）", e);
        }
    }

    private void createGroupIfMissing() {
        try {
            redisTemplate.execute(
                    (RedisCallback<String>)
                            (RedisConnection connection) -> {
                                connection.xGroupCreate(
                                        properties.getStreamKey().getBytes(StandardCharsets.UTF_8),
                                        properties.getGroup(),
                                        ReadOffset.from("0"),
                                        true);
                                return "OK";
                            });
            log.info("已创建 Redis Streams 消费组: {}", properties.getGroup());
        } catch (Exception e) {
            if (hasCauseMessage(e, BUSY_GROUP)) {
                return;
            }
            throw e;
        }
    }

    private static boolean hasCauseMessage(Throwable error, String text) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains(text)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
