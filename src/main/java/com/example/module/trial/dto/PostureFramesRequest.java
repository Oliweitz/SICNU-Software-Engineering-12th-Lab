package com.example.module.trial.dto;

import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * 浏览器端视频姿态关键点帧上报（教姿教态客观分析，题目需求 4.3）
 *
 * <p>结构与 {@code liveeval.dto.LivePostureRequest} 一致：前端用 MediaPipe Pose 对试讲视频抽帧， 上报归一化关键点序列；后端转换为
 * {@code PoseFrame} 存库并在重新评测时交给 {@code PostureEvaluator}。
 */
@Data
public class PostureFramesRequest {

    private List<Frame> frames;

    @Data
    public static class Frame {

        /** 该帧在视频中的时间戳（毫秒） */
        private long timestampMs;

        /** 关键点名 → 归一化坐标；缺失部位不传 */
        private Map<String, Point> points;
    }

    @Data
    public static class Point {

        private double x;

        private double y;

        /** 置信度 / 可见度（0~1，MediaPipe 的 visibility） */
        private double score = 1.0;
    }
}
