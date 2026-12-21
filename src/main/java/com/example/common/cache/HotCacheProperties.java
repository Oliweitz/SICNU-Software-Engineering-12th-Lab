package com.example.common.cache;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 业务热点数据缓存策略配置（{@code app.cache.business.*}）
 *
 * <p>对应评分表的「内存数据库」指标：静态热点（字典）与查询热点（题库/资源分页）均采用 Cache-Aside， 并通过 TTL 抖动、空值缓存、互斥重建分别应对缓存雪崩 / 穿透 / 击穿。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.cache.business")
public class HotCacheProperties {

    /** 总开关：关闭后所有 getOrLoad 直接走加载器（便于压测对比或排障） */
    private boolean enabled = true;

    /** 静态热点数据 TTL（如字典：低频变更、高频读取） */
    private Duration staticTtl = Duration.ofMinutes(30);

    /** 查询热点 TTL（如题库/资源分页列表） */
    private Duration queryTtl = Duration.ofSeconds(60);

    /** 空值/空列表缓存 TTL（防缓存穿透：不存在的键也短暂缓存） */
    private Duration emptyTtl = Duration.ofSeconds(30);

    /** 重建互斥锁 TTL（防缓存击穿：同一热点只允许一个线程回源） */
    private Duration lockTtl = Duration.ofSeconds(5);

    /** 未拿到重建锁时等待其他线程回源的最长时间（毫秒） */
    private long lockWaitMillis = 300;

    /** 等待期间轮询缓存的时间间隔（毫秒） */
    private long lockPollMillis = 20;

    /** TTL 抖动比例（0~0.9）：不同 key 的过期时间在 base*(1±ratio) 内错开，防缓存雪崩 */
    private double jitterRatio = 0.2;
}
