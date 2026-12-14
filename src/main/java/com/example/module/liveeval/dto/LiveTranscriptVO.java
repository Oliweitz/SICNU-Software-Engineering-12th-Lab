package com.example.module.liveeval.dto;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 实时语音识别片段返回 + 当前累计语音指标 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LiveTranscriptVO {

    private Long sessionId;

    /** 本次片段识别文本 */
    private String segmentText;

    /** 累计完整转写文本 */
    private String transcript;

    private int segments;

    /** 累计有效语音时长（秒） */
    private double audioSeconds;

    /** 本次推理耗时（秒） */
    private double inferenceSeconds;

    private String language;

    /** 累计有效字数（不含标点空白） */
    private int charCount;

    /** 语速（字/分钟） */
    private double charsPerMinute;

    /** 口头禅总次数 */
    private int fillerCount;

    /** 各口头禅次数（仅返回出现过的） */
    private Map<String, Integer> fillerCounts;

    /** 字错率（0~1，填写试讲稿后才有） */
    private Double cer;

    /** 语音表达实时得分（0~100；尚无语音时为 null） */
    private Integer speechScore;
}
