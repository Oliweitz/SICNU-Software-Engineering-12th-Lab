package com.example.module.trial.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.module.stats.dto.GlobalScoreAggregate;
import com.example.module.trial.entity.EvaluationReport;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 评测报告 Mapper */
public interface EvaluationReportMapper extends BaseMapper<EvaluationReport> {

    /** 全局统计聚合（去逻辑删除数据），避免全表加载到内存 */
    @Select(
            """
            SELECT COUNT(*) AS evaluatedCount,
                   ROUND(AVG(total_score), 1) AS avgScore,
                   COALESCE(SUM(CASE WHEN total_score >= #{passScore} THEN 1 ELSE 0 END), 0) AS passCount,
                   COALESCE(SUM(CASE WHEN total_score >= #{excellentScore} THEN 1 ELSE 0 END), 0) AS excellentCount
              FROM evaluation_report
             WHERE deleted = 0
            """)
    GlobalScoreAggregate aggregateScores(
            @Param("passScore") BigDecimal passScore,
            @Param("excellentScore") BigDecimal excellentScore);
}
