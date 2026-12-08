package com.example.module.log.reliable;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.data.redis.stream.StreamMessageListenerContainer.StreamMessageListenerContainerOptions;
import org.springframework.data.redis.stream.StreamMessageListenerContainer.StreamReadRequest;
import org.springframework.util.ErrorHandler;

/**
 * 日志 Stream 消费者容器
 *
 * <p>容器不自动启动；由 {@link ReliableLogGroupManager} 在消费组就绪后再启动， 这样 Redis 暂时不可用也能正常启动应用并自动恢复。
 */
@Slf4j
@Configuration
@ConditionalOnProperty(
        prefix = "app.log.reliable",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@RequiredArgsConstructor
public class ReliableLogContainerConfig {

    private final ReliableLogProperties properties;

    private final ReliableLogConsumer consumer;

    @Bean
    public StreamMessageListenerContainer<String, MapRecord<String, String, String>>
            reliableLogContainer(
                    RedisConnectionFactory connectionFactory,
                    @Qualifier("logExecutor") Executor executor) {
        ErrorHandler rateLimited =
                rateLimitedErrorHandler("Redis Streams 日志读取失败（ Redis 不可用时每 30 秒最多打印一次）");
        StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options =
                StreamMessageListenerContainerOptions.builder()
                        .pollTimeout(properties.getPollTimeout())
                        .batchSize(properties.getBatchSize())
                        .executor(executor)
                        .errorHandler(rateLimited)
                        .build();

        StreamMessageListenerContainer<String, MapRecord<String, String, String>> container =
                StreamMessageListenerContainer.create(connectionFactory, options);
        container.register(
                StreamReadRequest.builder(
                                StreamOffset.create(
                                        properties.getStreamKey(), ReadOffset.lastConsumed()))
                        .consumer(Consumer.from(properties.getGroup(), consumer.getConsumerName()))
                        .autoAcknowledge(false)
                        .cancelOnError(error -> false)
                        .errorHandler(rateLimited)
                        .build(),
                consumer);
        return container;
    }

    private static ErrorHandler rateLimitedErrorHandler(String message) {
        AtomicLong lastLogAt = new AtomicLong(0);
        return error -> {
            long now = System.currentTimeMillis();
            long last = lastLogAt.get();
            if (now - last >= 30_000 && lastLogAt.compareAndSet(last, now)) {
                log.warn("{}: {}", message, error.getMessage());
            } else {
                log.debug("{}: {}", message, error.getMessage());
            }
        };
    }
}
