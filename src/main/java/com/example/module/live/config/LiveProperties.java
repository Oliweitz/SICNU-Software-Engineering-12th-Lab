package com.example.module.live.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 直播流媒体配置（{@code app.live.*}，见 docs/直播接入方案.md）
 *
 * <p>默认关闭：课程环境没有公网推流条件，未部署 SRS 时前端自动走「文字观摩点评」兜底。 部署 SRS 后配置 {@code rtmp-base-url} 与 {@code
 * hls-base-url} 并置 {@code enabled=true} 即可。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.live")
public class LiveProperties {

    /** 是否启用直播（true 时接口返回推流/观看地址） */
    private boolean enabled = false;

    /** RTMP 推流地址前缀，如 rtmp://127.0.0.1:1935/live（流名由后端按试讲 id 生成） */
    private String rtmpBaseUrl = "";

    /** HLS 观看地址前缀，如 http://127.0.0.1:8088/live（播放地址 = 前缀/流名.m3u8） */
    private String hlsBaseUrl = "";

    /** 观看地址有效期（预留给签名鉴权，当前仅作为提示信息） */
    private Duration hlsTtl = Duration.ofHours(4);
}
