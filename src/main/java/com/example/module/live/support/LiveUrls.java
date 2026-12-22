package com.example.module.live.support;

import com.example.module.live.config.LiveProperties;
import org.springframework.util.StringUtils;

/**
 * 直播地址拼装（纯函数，便于单测）
 *
 * <p>流名规则：{@code trial-{trialId}}，与 SRS 的 {@code /live/} 应用名一起构成 推流地址 {@code
 * {rtmpBaseUrl}/trial-12} 与观看地址 {@code {hlsBaseUrl}/trial-12.m3u8}。 前缀末尾的 {@code /} 会被归一化掉，避免出现
 * {@code //trial-12}。
 */
public final class LiveUrls {

    /*
     * 代码导读（直播地址拼装）：
     * - 纯函数：配置前缀 + 流名 trial-{id} 生成 RTMP/HLS/WHIP/watch 地址；
     * - trimSlash 统一清除尾部斜杠，避免生成双斜杠；
     * - rtmpApp 从 RTMP 地址解析 SRS 应用名，非法值回退 live；
     * - watchUrl 未配置公网观看前缀时回退 HLS 主机；
     * - 单测覆盖默认关闭、地址缺失、地址拼装和斜杠归一化。
     */
    private LiveUrls() {}

    /** 是否具备推流/观看条件（开关打开且两个地址前缀都配了） */
    public static boolean configured(LiveProperties properties) {
        return properties != null
                && properties.isEnabled()
                && StringUtils.hasText(properties.getRtmpBaseUrl())
                && StringUtils.hasText(properties.getHlsBaseUrl());
    }

    /** 试讲的流名，如 {@code trial-12} */
    public static String streamName(Long trialId) {
        return "trial-" + trialId;
    }

    /** RTMP 应用名（rtmp-base-url 路径最后一段，如 {@code rtmp://host:1935/live} → {@code live}） */
    public static String rtmpApp(LiveProperties properties) {
        String base = trimSlash(properties == null ? null : properties.getRtmpBaseUrl());
        int scheme = base.indexOf("://");
        int slash = base.indexOf('/', Math.max(0, scheme + 3));
        String app = slash < 0 ? "" : base.substring(slash + 1);
        return app.matches("[A-Za-z0-9_-]{1,40}") ? app : "live";
    }

    /** 学生端推流地址（OBS / ffmpeg） */
    public static String rtmpPushUrl(LiveProperties properties, Long trialId) {
        return trimSlash(properties.getRtmpBaseUrl()) + "/" + streamName(trialId);
    }

    /** 教师端观看地址（HLS） */
    public static String hlsUrl(LiveProperties properties, Long trialId) {
        return trimSlash(properties.getHlsBaseUrl()) + "/" + streamName(trialId) + ".m3u8";
    }

    /**
     * 浏览器 WHIP 推流地址（WebRTC 一键开播 → SRS）
     *
     * <p>形如 {@code http://127.0.0.1:1985/rtc/v1/whip/?app=live&stream=trial-12&exp=..&token=..}；
     * 令牌查询串与 RTMP 推流地址共用同一套 HMAC 规则，SRS 的 on_publish hook 校验逻辑无需改动。
     *
     * @param query 令牌查询串（不含前导 {@code ?}），可为空
     */
    public static String whipUrl(LiveProperties properties, Long trialId, String query) {
        String base = trimSlash(properties.getSrsApiBaseUrl()) + "/rtc/v1/whip/";
        String url = base + "?app=" + rtmpApp(properties) + "&stream=" + streamName(trialId);
        return StringUtils.hasText(query) ? url + "&" + query : url;
    }

    /**
     * 观看页地址：配置了公网观看前缀时用配置，否则由 HLS 地址同源主机拼接
     *
     * <p>页面本体由 SRS 文档根 {@code /watch/index.html} 提供（deploy/srs/www/index.html）。
     */
    public static String watchUrl(LiveProperties properties, Long trialId) {
        String base = trimSlash(properties.getPublicWatchBaseUrl());
        if (!StringUtils.hasText(base)) {
            base = originOf(trimSlash(properties.getHlsBaseUrl()));
        }
        if (!StringUtils.hasText(base)) {
            return null;
        }
        return base + "/watch/index.html?stream=" + streamName(trialId);
    }

    private static String originOf(String url) {
        if (url == null) {
            return "";
        }
        int scheme = url.indexOf("://");
        if (scheme <= 0) {
            return "";
        }
        int slash = url.indexOf('/', scheme + 3);
        return slash < 0 ? url : url.substring(0, slash);
    }

    private static String trimSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
