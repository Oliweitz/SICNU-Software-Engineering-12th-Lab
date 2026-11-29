package com.example.module.stats.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 班级排行榜条目 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LeaderboardItemVO {

    private Integer rank;
    private Long studentId;
    private String username;
    private String studentName;
    private Long trialCount;
    private BigDecimal avgScore;
    private BigDecimal bestScore;
    private BigDecimal latestScore;
    private BigDecimal passRate;
}
