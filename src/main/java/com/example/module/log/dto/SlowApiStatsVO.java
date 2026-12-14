package com.example.module.log.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 慢接口统计（近 N 小时全部接口的耗时百分位 + 最慢接口 TopN） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlowApiStatsVO {

    /** 统计时间窗口（小时） */
    private Integer hours;

    /** 窗口内带耗时的请求总数 */
    private Long totalRequests;

    /** 平均耗时（毫秒） */
    private Double avgMs;

    /** 最大耗时（毫秒） */
    private Integer maxMs;

    /** 中位数（P50，毫秒） */
    private Integer p50;

    /** P95 耗时（毫秒） */
    private Integer p95;

    /** P99 耗时（毫秒） */
    private Integer p99;

    /** 最慢接口 TopN（按 P99 降序） */
    private List<SlowEndpointVO> endpoints;
}
