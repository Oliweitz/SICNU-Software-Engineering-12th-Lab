package com.example.module.evaluate.support;

import java.util.Map;

/**
 * 一帧姿态关键点（对应视频中的一个采样时刻）
 *
 * <p>关键点名称与 {@link PostureMetrics} 中的常量一致；缺失的部位（如半身出画）直接不出现在 map 中， 由指标计算自行降级（多数指标要求至少 2 帧有效数据）。
 *
 * @param timestampMs 该帧在视频中的时间戳（毫秒）
 * @param points 关键点名称 → 坐标
 */
public record PoseFrame(long timestampMs, Map<String, PosePoint> points) {

    public PosePoint point(String name) {
        return points == null ? null : points.get(name);
    }
}
