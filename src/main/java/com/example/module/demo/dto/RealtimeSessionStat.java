package com.example.module.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单个虚拟课堂的一个 Flink 窗口统计结果（字段与 Flink 作业输出 JSON 对应） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RealtimeSessionStat {

    private Long sessionId;

    private String windowStart;

    private String windowEnd;

    private Long eventCount;

    /** 专注率（百分比 0~100，保留 1 位小数） */
    private Double focusRate;

    private Long interactionCount;

    private Long distractCount;
}
