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

    /** 观看地址有效期（当前仅作为提示信息） */
    private Duration hlsTtl = Duration.ofHours(4);

    /**
     * 推流令牌签名密钥（HMAC-SHA256）
     *
     * <p>推流地址带 {@code ?exp=...&token=...}，SRS 的 {@code on_publish} http_hook 回调后端校验 token 后才放行推流；
     * 未配置时退化为不签名的旧行为（不推荐，生产必须配置）。
     */
    private String pushTokenSecret = "";

    /** 推流令牌有效期（需大于一次试讲时长） */
    private Duration pushTokenTtl = Duration.ofHours(4);

    /** SRS HTTP API 地址（查询「直播中」状态，默认 1985，避开后端 8080） */
    private String srsApiBaseUrl = "http://127.0.0.1:1985";

    /** SRS DVR 录制目录的宿主机路径（docker-compose 挂载自 uploads/live-recordings） */
    private String recordingsDir = "./uploads/live-recordings";

    /**
     * 公网观看页地址前缀（可选，如内网穿透域名 {@code https://xxxx.tunnelmole.net}）
     *
     * <p>配置后 {@code /trials/{id}/live} 的 {@code watchUrl} 返回该前缀下的观看页；留空则由 HLS 地址同源推导 （本机 {@code
     * http://127.0.0.1:8088/watch/index.html?stream=trial-12}）。
     */
    private String publicWatchBaseUrl = "";
}
