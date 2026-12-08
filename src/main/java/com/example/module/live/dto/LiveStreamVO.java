package com.example.module.live.dto;

/**
 * 试讲直播 / 观摩信息（题目需求 3.3：教师在线观摩、实时指导）
 *
 * @param trialId 试讲 id
 * @param available 是否已部署流媒体服务（未部署时前端走「文字观摩点评」兜底）
 * @param hlsUrl 教师端观看地址（HLS，浏览器原生或播放器可播；未部署时为 null）
 * @param rtmpPushUrl 学生端推流地址（OBS/ffmpeg 推流用；仅本人可见，未部署或非本人时为 null）
 * @param note 面向用户的说明（未部署时给出兜底提示）
 */
public record LiveStreamVO(
        Long trialId, boolean available, String hlsUrl, String rtmpPushUrl, String note) {

    /** 未部署直播时的兜底响应 */
    public static LiveStreamVO unavailable(Long trialId) {
        return new LiveStreamVO(
                trialId, false, null, null, "当前环境未部署流媒体服务（SRS/HLS），请使用「文字观摩点评」查看与指导");
    }
}
