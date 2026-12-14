package com.example.module.liveeval.dto;

import java.util.List;
import java.util.Map;
import lombok.Data;

/** 浏览器姿态关键点上报（一帧或多帧；关键点名称与 PostureMetrics 常量一致） */
@Data
public class LivePostureRequest {

    private List<Frame> frames;

    @Data
    public static class Frame {

        private long timestampMs;

        /** 关键点名 → 归一化坐标；缺失部位不传 */
        private Map<String, Point> points;
    }

    @Data
    public static class Point {

        private double x;

        private double y;

        private double score = 1.0;
    }
}
