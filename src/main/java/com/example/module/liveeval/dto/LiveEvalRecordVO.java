package com.example.module.liveeval.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 课堂讲解实时评测历史记录视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LiveEvalRecordVO {

    private Long id;

    private Long trialId;

    private String transcript;

    private Integer speechScore;

    private Double postureScore;

    private Double totalScore;

    private Double cer;

    private Double charsPerMinute;

    private Integer charCount;

    private Double audioSeconds;

    private Integer fillerCount;

    private List<String> issues;

    private LivePostureVO posture;

    private String finishedAt;
}
