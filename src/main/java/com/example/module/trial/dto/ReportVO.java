package com.example.module.trial.dto;

import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.IssueItem;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 评测报告视图（前后端契约见 docs/技术方案.md §6.3） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReportVO {

    private Long id;
    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private BigDecimal totalScore;
    private List<DimensionScore> dimensions;
    private List<IssueItem> issues;
    private String evaluatorType;
    private LocalDateTime createdAt;
}
