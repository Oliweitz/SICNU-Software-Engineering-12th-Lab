package com.example.module.stats.dto;

import java.math.BigDecimal;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 学生个人统计（UC-S07 进步曲线 / 薄弱项） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentStatsVO {

    private Long studentId;
    private String username;
    private String studentName;
    private List<String> classNames;
    private Long trialCount;
    private BigDecimal avgScore;
    private BigDecimal bestScore;
    private BigDecimal latestScore;
    private BigDecimal passRate;
    private List<DimensionAvgVO> dimensions;
    private List<ProgressPointVO> progress;

    /** 薄弱维度（均分低于 80 的前 3 项，见技术方案 §2.5 9.2） */
    private List<WeakDimensionVO> weakDimensions;

    /** 按薄弱项推荐的题库练习（不做主动推送，由学生自行选择） */
    private List<RecommendedQuestionVO> recommendedQuestions;
}
