package com.example.module.liveeval.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 课堂讲解评测结束后的汇总报告 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LiveReportVO {

    private Long sessionId;

    private String transcript;

    private Integer speechScore;

    private Double postureScore;

    /** 综合得分：语音与姿态都有效时 60% 语音 + 40% 姿态，否则取有效项 */
    private Double totalScore;

    private Double cer;

    private double charsPerMinute;

    private int charCount;

    private double audioSeconds;

    private int fillerCount;

    private List<String> issues;

    private LivePostureVO posture;

    private String finishedAt;
}
