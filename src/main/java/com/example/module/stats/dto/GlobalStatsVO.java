package com.example.module.stats.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 管理员全局统计（UC-A04） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GlobalStatsVO {

    private Long userCount;
    private Long clazzCount;
    private Long taskCount;
    private Long trialCount;
    private Long evaluatedCount;
    private BigDecimal avgScore;
    private BigDecimal passRate;
    private BigDecimal excellentRate;
}
