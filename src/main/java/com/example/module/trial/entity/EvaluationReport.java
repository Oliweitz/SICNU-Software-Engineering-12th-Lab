package com.example.module.trial.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 评测报告实体（evaluation_report 表，试讲 1—1 报告） */
@Data
@TableName("evaluation_report")
public class EvaluationReport {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long trialId;

    private BigDecimal totalScore;

    /** 六维分数 JSON（DimensionScore 列表） */
    private String dimensionScoresJson;

    /** 问题定位 JSON（IssueItem 列表） */
    private String issuesJson;

    /** 改进建议 JSON */
    private String suggestionsJson;

    /** 逐句建议 JSON（SentenceFeedback 列表，迭代 5 补全 5.5） */
    private String sentenceFeedbackJson;

    /** 评测引擎类型（字典 evaluator_type） */
    private String evaluatorType;

    /** ASR / 姿态原始数据（迭代 5） */
    private String mediaAnalysisJson;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
