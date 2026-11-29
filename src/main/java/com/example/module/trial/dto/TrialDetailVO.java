package com.example.module.trial.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 试讲详情：基本信息 + 评测报告 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrialDetailVO {

    private TrialVO trial;
    private ReportVO report;
}
