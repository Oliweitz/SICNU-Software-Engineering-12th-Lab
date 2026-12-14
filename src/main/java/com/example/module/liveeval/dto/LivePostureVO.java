package com.example.module.liveeval.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 实时教姿教态指标（复用 PostureMetrics） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LivePostureVO {

    /** 有效帧不足 2 帧时为 false */
    private boolean evaluated;

    private Double upright;

    private Double walking;

    private Double gesture;

    private Double facing;

    /** 教姿教态加权总分（0~100） */
    private Double score;

    private List<String> findings;

    /** 累计参与计算的帧数 */
    private int frameCount;
}
