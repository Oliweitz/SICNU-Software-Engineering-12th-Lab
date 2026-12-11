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

    /** 学生端推流地址（OBS / ffmpeg） */
    public static String rtmpPushUrl(LiveProperties properties, Long trialId) {
        return trimSlash(properties.getRtmpBaseUrl()) + "/" + streamName(trialId);
    }

    /** 教师端观看地址（HLS） */
    public static String hlsUrl(LiveProperties properties, Long trialId) {
        return trimSlash(properties.getHlsBaseUrl()) + "/" + streamName(trialId) + ".m3u8";
    }

    private static String trimSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
