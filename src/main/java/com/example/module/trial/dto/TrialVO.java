package com.example.module.trial.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 试讲列表视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrialVO {

    private Long id;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private String status;
    private Integer durationActual;
    private BigDecimal totalScore;

    /** 教师批阅数量 */
    private Long reviewCount;

    /** 最近一次教师评分 */
    private BigDecimal latestReviewScore;

    /** 教师评分平均值 */
    private BigDecimal reviewAvgScore;

    /** 是否已上传试讲音频（有音频才会启用 ASR 普通话评测） */
    private Boolean audioAvailable;

    /** 是否已上传试讲视频 */
    private Boolean videoAvailable;

    private LocalDateTime createdAt;
}
