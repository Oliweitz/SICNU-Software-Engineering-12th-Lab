package com.example.module.stats.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 学生进步曲线上的一个点（一次试讲） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProgressPointVO {

    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private BigDecimal score;
    private LocalDateTime createdAt;
}
