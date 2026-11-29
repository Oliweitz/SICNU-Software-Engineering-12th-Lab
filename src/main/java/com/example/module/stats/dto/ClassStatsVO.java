package com.example.module.stats.dto;

import java.math.BigDecimal;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级数据看板（UC-T04 / UC-T05 / UC-T06） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassStatsVO {

    private Long clazzId;
    private String clazzName;
    private String teacherName;
    private Long studentCount;
    private Long taskCount;
    private Long trialCount;
    private Long evaluatedCount;
    private BigDecimal avgScore;
    private BigDecimal passRate;
    private BigDecimal excellentRate;
    private Long reviewCount;
    private BigDecimal reviewAvgScore;
    private List<DimensionAvgVO> dimensions;
    private List<LeaderboardItemVO> leaderboard;
}
