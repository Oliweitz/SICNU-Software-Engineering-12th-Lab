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
}
