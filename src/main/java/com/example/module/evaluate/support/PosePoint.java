package com.example.module.evaluate.support;

/**
 * 单个身体关键点（归一化坐标，取值 0~1）
 *
 * @param x 横坐标（0 = 画面左侧，1 = 画面右侧）
 * @param y 纵坐标（0 = 画面顶部，1 = 画面底部）
 * @param confidence 置信度（0~1），低于 {@link #MIN_CONFIDENCE} 视为该点无效
 */
public record PosePoint(double x, double y, double confidence) {

    /** 低于该置信度的关键点不参与姿态计算，避免误检拉偏分数 */
    public static final double MIN_CONFIDENCE = 0.3;

    public boolean valid() {
        return confidence >= MIN_CONFIDENCE && Double.isFinite(x) && Double.isFinite(y);
    }

    /** 两点连线与水平方向的夹角（度，永远取正值） */
    public static double angleFromHorizontal(PosePoint left, PosePoint right) {
        double dx = Math.abs(right.x() - left.x());
        double dy = Math.abs(right.y() - left.y());
        return Math.toDegrees(Math.atan2(dy, dx));
    }
}
