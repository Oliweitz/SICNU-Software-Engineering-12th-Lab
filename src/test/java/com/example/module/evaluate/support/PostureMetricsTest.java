package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 教姿教态指标计算（技术方案 §6.4）：四项指标的分数区间与降级语义 */
class PostureMetricsTest {

    @Test
    @DisplayName("少于 2 帧有效数据：返回空，表示未评测而非 0 分")
    void insufficientFramesReturnsEmpty() {
        assertTrue(PostureMetrics.evaluate(List.of()).isEmpty());
        assertTrue(PostureMetrics.evaluate(List.of(pose(0, 0.5, 0.5, 0.5, 0.35, 0.65))).isEmpty());
    }

    @Test
    @DisplayName("站姿挺直 + 正常走动 + 对称手势：四项指标拉满、无改进建议")
    void uprightActivePoseScoresFull() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double hipX = 0.45 + (i % 4) * 0.033; // 横向幅度约 0.10，落在理想区间
            double swing = (i % 2 == 0) ? 0.10 : -0.10;
            frames.add(pose(i * 500L, hipX, 0.3, 0.6, 0.35 + swing, 0.65 - swing));
        }

        PostureMetrics.Result result = PostureMetrics.evaluate(frames).orElseThrow();

        assertEquals(100.0, result.upright(), 0.01);
        assertEquals(100.0, result.walking(), 0.01);
        assertEquals(100.0, result.gesture(), 0.01);
        assertTrue(result.score() >= 95, "标准教姿应接近满分，实际：" + result.score());
        assertTrue(result.findings().isEmpty(), result.findings().toString());
    }

    @Test
    @DisplayName("明显含胸/倾斜（肩髋横向偏移大）：直立度低并给出躯干建议")
    void leaningPoseScoresLowUpright() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Map<String, PosePoint> points = base(0.5, 0.3, 0.6);
            // 肩中点 x=0.62、髋中点 x=0.5，纵向差 0.3 → 夹角约 21.8°
            points.put(PostureMetrics.LEFT_SHOULDER, new PosePoint(0.56, 0.3, 0.95));
            points.put(PostureMetrics.RIGHT_SHOULDER, new PosePoint(0.68, 0.3, 0.95));
            points.put(PostureMetrics.LEFT_WRIST, new PosePoint(0.3, 0.55, 0.9));
            points.put(PostureMetrics.RIGHT_WRIST, new PosePoint(0.7, 0.55, 0.9));
            frames.add(new PoseFrame(i * 500L, points));
        }

        PostureMetrics.Result result = PostureMetrics.evaluate(frames).orElseThrow();

        assertTrue(result.upright() < 60, "倾斜时直立度应明显偏低，实际：" + result.upright());
        assertTrue(
                result.findings().stream().anyMatch(f -> f.contains("躯干")),
                "应给出躯干姿态建议：" + result.findings());
    }

    @Test
    @DisplayName("整堂几乎不移动：走动幅度扣分并被提示")
    void standingStillLosesWalkingScore() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            frames.add(pose(i * 500L, 0.5, 0.3, 0.6, 0.35, 0.65));
        }

        PostureMetrics.Result result = PostureMetrics.evaluate(frames).orElseThrow();

        assertTrue(result.walking() < 70, "几乎不移动应扣走动分，实际：" + result.walking());
        assertTrue(
                result.findings().stream().anyMatch(f -> f.contains("走动")),
                result.findings().toString());
    }

    @Test
    @DisplayName("双手下垂不动：手势活跃度偏低并被提示")
    void stillHandsLoseGestureScore() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            // 髋部正常走动，但手腕横向位置始终不变
            frames.add(pose(i * 500L, 0.45 + (i % 3) * 0.03, 0.3, 0.6, 0.4, 0.6));
        }

        PostureMetrics.Result result = PostureMetrics.evaluate(frames).orElseThrow();

        assertTrue(result.gesture() < 60, "手腕不动应扣手势分，实际：" + result.gesture());
        assertTrue(
                result.findings().stream().anyMatch(f -> f.contains("手势")),
                result.findings().toString());
    }

    @Test
    @DisplayName("身体侧向黑板（肩线明显倾斜）：朝向得分偏低")
    void turnedBodyLosesFacingScore() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Map<String, PosePoint> points = base(0.5, 0.3, 0.6);
            // 肩线横向差 0.2、纵向差 0.2 → 与水平夹角 45°
            points.put(PostureMetrics.LEFT_SHOULDER, new PosePoint(0.4, 0.3, 0.95));
            points.put(PostureMetrics.RIGHT_SHOULDER, new PosePoint(0.6, 0.5, 0.95));
            points.put(PostureMetrics.LEFT_WRIST, new PosePoint(0.35, 0.55, 0.9));
            points.put(PostureMetrics.RIGHT_WRIST, new PosePoint(0.65, 0.55, 0.9));
            frames.add(new PoseFrame(i * 500L, points));
        }

        PostureMetrics.Result result = PostureMetrics.evaluate(frames).orElseThrow();

        assertTrue(result.facing() < 40, "侧身时朝向分应偏低，实际：" + result.facing());
        assertTrue(
                result.findings().stream().anyMatch(f -> f.contains("面向")),
                result.findings().toString());
    }

    @Test
    @DisplayName("全部关键点低于置信度阈值：判为未评测（返回空）")
    void lowConfidencePointsAreIgnored() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Map<String, PosePoint> points = new HashMap<>();
            points.put(PostureMetrics.LEFT_SHOULDER, new PosePoint(0.4, 0.3, 0.1));
            points.put(PostureMetrics.RIGHT_SHOULDER, new PosePoint(0.6, 0.3, 0.1));
            points.put(PostureMetrics.LEFT_HIP, new PosePoint(0.45, 0.6, 0.1));
            points.put(PostureMetrics.RIGHT_HIP, new PosePoint(0.55, 0.6, 0.1));
            frames.add(new PoseFrame(i * 500L, points));
        }

        Optional<PostureMetrics.Result> result = PostureMetrics.evaluate(frames);
        assertTrue(result.isEmpty(), "全部关键点低于置信度阈值时应判为未评测");
    }

    /** 构造一帧：肩中点 (centerX, shoulderY)、髋中点 (centerX + hipOffset, hipY)，手腕按给定位置摆放 */
    private PoseFrame pose(
            long timestampMs,
            double centerX,
            double shoulderY,
            double hipY,
            double leftWristX,
            double rightWristX) {
        Map<String, PosePoint> points = base(centerX, shoulderY, hipY);
        points.put(PostureMetrics.LEFT_WRIST, new PosePoint(leftWristX, 0.55, 0.9));
        points.put(PostureMetrics.RIGHT_WRIST, new PosePoint(rightWristX, 0.55, 0.9));
        return new PoseFrame(timestampMs, points);
    }

    private Map<String, PosePoint> base(double centerX, double shoulderY, double hipY) {
        Map<String, PosePoint> points = new HashMap<>();
        points.put(PostureMetrics.LEFT_SHOULDER, new PosePoint(centerX - 0.1, shoulderY, 0.95));
        points.put(PostureMetrics.RIGHT_SHOULDER, new PosePoint(centerX + 0.1, shoulderY, 0.95));
        points.put(PostureMetrics.LEFT_HIP, new PosePoint(centerX - 0.05, hipY, 0.95));
        points.put(PostureMetrics.RIGHT_HIP, new PosePoint(centerX + 0.05, hipY, 0.95));
        points.put(PostureMetrics.NOSE, new PosePoint(centerX, shoulderY - 0.08, 0.95));
        return points;
    }
}
