package com.example.module.trial.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 试讲音视频上传结果 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrialMediaVO {

    private Long trialId;

    /** 媒体类型：audio / video */
    private String kind;

    /** 原始文件名（仅展示） */
    private String fileName;

    /** 字节数 */
    private long sizeBytes;

    /**
     * 播放地址（相对路径）
     *
     * <p>需要带 {@code Authorization} 头访问，因此前端必须用 axios 以 blob 方式取回后再播放， 不能把它直接塞进 {@code <audio src>}。
     */
    private String url;
}
