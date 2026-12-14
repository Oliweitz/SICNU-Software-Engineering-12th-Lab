package com.example.module.stats.dto;

import java.math.BigDecimal;
import lombok.Data;

/** 全局统计 SQL 聚合结果（避免把全部评测报告加载到内存计算） */
@Data
public class GlobalScoreAggregate {

    private Long evaluatedCount;

    private BigDecimal avgScore;

    private Long passCount;

    private Long excellentCount;
}
