package com.example.module.demo.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 演示页实时学情汇总（最新窗口统计 + 最近告警） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RealtimeStatsVO {

    private List<RealtimeSessionStat> sessions;

    private List<RealtimeAlert> alerts;

    private String updatedAt;
}
