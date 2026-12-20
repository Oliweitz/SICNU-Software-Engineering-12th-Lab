package com.example.module.live.dto;

/**
 * 试讲直播 / 观摩信息（题目需求 3.3：教师在线观摩、实时指导）
 *
 * @param trialId 试讲 id
 * @param available 是否已部署流媒体服务（未部署时前端走「文字观摩点评」兜底）
 * @param hlsUrl 教师端观看地址（HLS，Safari 原生 / 其他浏览器用 hls.js；未部署时为 null）
 * @param rtmpPushUrl 学生端推流地址（OBS/ffmpeg 推流用，带临时令牌；仅本人可见，未部署或非本人时为 null）
 * @param whipUrl 浏览器端 WHIP 推流地址（WebRTC 一键开播，带临时令牌；仅本人可见，未部署或非本人时为 null）
 * @param watchUrl 观看页地址（SRS /watch/index.html?stream=trial-{id}；公网前缀未配置时取 HLS 同源地址）
 * @param note 面向用户的说明（未部署时给出兜底提示）
 * @param streaming 当前是否有该试讲的活跃直播流（SRS API 查询；未部署或查询失败时为 false）
 * @param recordingUrl 直播录制回放地址（SRS DVR 归档后可播，无归档时为 null）
 */
public record LiveStreamVO(
        Long trialId,
        boolean available,
        String hlsUrl,
        String rtmpPushUrl,
        String whipUrl,
        String watchUrl,
        String note,
        boolean streaming,
        String recordingUrl) {

    /** 未部署直播时的兜底响应 */
    public static LiveStreamVO unavailable(Long trialId) {
        return new LiveStreamVO(
                trialId,
                false,
                null,
                null,
                null,
                null,
                "当前环境未部署流媒体服务（SRS/HLS），请使用「文字观摩点评」查看与指导",
                false,
                null);
    }
}
