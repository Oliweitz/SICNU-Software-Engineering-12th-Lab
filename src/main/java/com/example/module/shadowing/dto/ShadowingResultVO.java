package com.example.module.shadowing.dto;

import com.example.module.evaluate.SentenceFeedback;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 跟读训练评测结果（题目需求 7.1：跟读训练、语音语调纠正） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShadowingResultVO {

    /** 记录 id */
    private Long id;

    /** 跟读原文 */
    private String referenceText;

    /** 语音识别文本 */
    private String transcript;

    /** 字错率（0~1） */
    private Double cer;

    /** 普通话准确度得分（按 CER 档位） */
    private Double pronunciationScore;

    /** 音量得分（0~100，无有效人声时为 null） */
    private Double volumeScore;

    /** 语调得分（0~100，无有效人声时为 null） */
    private Double intonationScore;

    /** 语速 / 流利度得分（0~100） */
    private Double fluencyScore;

    /** 综合得分（0~100，按有效项权重归一化） */
    private Double totalScore;

    /** 识别有效字数（不含标点空白） */
    private Integer charCount;

    /** 语速（字/分钟） */
    private Double charsPerMinute;

    /** 音频时长（秒） */
    private Double audioSeconds;

    /** 逐句对比与示范话术（复用 5.5 逐句建议） */
    private List<SentenceFeedback> sentenceFeedbacks;

    /** 音量指标（averageDb / stabilityDb / silenceRatio / clippingRatio / score） */
    private Map<String, Object> volume;

    /** 语调指标（meanHz / pitchRangeSemitones / pitchStdSemitones / voicedRatio / score） */
    private Map<String, Object> intonation;

    /** 问题清单（字符串数组） */
    private List<String> issues;

    /** 改进建议（字符串数组） */
    private List<String> suggestions;

    /** 训练时间（yyyy-MM-dd HH:mm:ss） */
    private String createdAt;
}
