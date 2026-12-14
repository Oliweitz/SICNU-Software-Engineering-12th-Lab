package com.example.module.log.dto;

import lombok.Data;

/** 单个接口的耗时统计（按请求路径归并） */
@Data
public class SlowEndpointVO {

    /** 请求路径（不含查询串） */
    private String uri;

    /** 请求数 */
    private Long requestCount;

    /** 平均耗时（毫秒） */
    private Double avgMs;

    /** 最大耗时（毫秒） */
    private Integer maxMs;

    /** P95 耗时（毫秒） */
    private Integer p95;

    /** P99 耗时（毫秒） */
    private Integer p99;
}
