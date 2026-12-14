package com.example.module.log.reliable;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 系统日志可靠写入配置（application.yml 的 {@code app.log.reliable.*} 节）
 *
 * <p>写入链路：业务线程同步 XADD 到 Redis Stream（AOF 持久化）→ 消费组异步落 MySQL； 入队失败回退为直写数据库；消费失败保留 pending
 * 并重试，超过上限转入死信流。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.log.reliable")
public class ReliableLogProperties {

    /** 是否启用 Redis Streams 可靠管道；关闭时退化为同步直写数据库 */
    private boolean enabled = true;

    /** 日志事件流 */
    private String streamKey = "ai-trial:syslog:stream";

    /** 消费组名 */
    private String group = "syslog-writers";

    /** 超过最大投递次数的消息转入该死信流 */
    private String deadLetterKey = "ai-trial:syslog:dead";

    /** 最大投递次数；达到后转入死信流（防止毒消息无限重试） */
    private int maxDeliveryAttempts = 100;

    /** pending 消息空闲多久后允许重试（秒） */
    private long retryIdleSeconds = 30;

    /** pending 重试巡检间隔（毫秒） */
    private long retryIntervalMs = 15_000;

    /** 消费组/消费者就绪检查间隔（毫秒） */
    private long groupCheckIntervalMs = 30_000;

    /** Redis 入队失败后的熔断冷却时间（毫秒）：期间直接写 DB，避免每个请求都等命令超时 */
    private long fallbackCooldownMs = 30_000;

    /** 单次拉取消息数 */
    private int batchSize = 16;

    /** 请求线程日志异步队列容量；队列满时退化为当前线程直写数据库（防丢审计日志） */
    private int asyncQueueCapacity = 10_000;

    /** 单次批量落库条数上限 */
    private int persistBatchSize = 100;

    /** 消费缓冲刷新间隔（毫秒）：最多等待这么久就把已解码的日志批量写库 */
    private long flushIntervalMs = 500;

    /** XREADGROUP 阻塞超时（必须小于 spring.data.redis.timeout，否则会触发客户端命令超时） */
    private Duration pollTimeout = Duration.ofSeconds(1);
}
