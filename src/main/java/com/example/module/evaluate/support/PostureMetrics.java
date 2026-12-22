package com.example.module.evaluate.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 教姿教态指标计算（技术方案 §6.4 姿态指标）
 *
 * <p>输入关键点序列，输出四项 0~100 的指标与加权总分。**纯函数、无 IO、无 Spring 依赖**，可直接单测：
 *
 * <ul>
 *   <li><b>直立度</b>：肩中点→髋中点向量与竖直方向的夹角，越大越驼背/歪斜
 *   <li><b>走动幅度</b>：髋中点横向轨迹的相对幅度，过小（整堂钉在讲台）与过大（频繁来回）都扣分
 *   <li><b>手势活跃度</b>：手腕每秒归一化位移，过少（双手下垂）与过多（手忙脚乱）都扣分
 *   <li><b>朝向</b>：肩线与水平方向的夹角 + 头部相对肩中点的水平偏移，判断是否长期侧身/背向学生
 * </ul>
 *
 * <p>总分 = 直立 30% + 走动 30% + 手势 25% + 朝向 15%。少于 2 帧有效数据时返回 {@link Optional#empty()}， 调用方应视为「未评测」而不是
 * 0 分（与评测引擎的未评测语义一致）。
 */
public final class PostureMetrics {

    /*
     * 代码导读（教姿教态指标）：
     * - 纯函数：输入 PoseFrame 序列，输出四项指标与总分，不读写数据库、不调用服务；
     * - 有效帧不足 2 帧返回 empty，由 PostureEvaluator 回退自评；
     * - 四项权重：直立度 0.30、走动 0.30、手势 0.25、朝向 0.15（见 evaluate 内的加权公式）；
     * - 单项指标缺失时用 60 分保守值参与加权，避免半身出画被判 0；
     * - 所有角度、扣分与阈值规则集中在各私有方法中，答辩时可直接对照公式说明。
     */
    /** 2D/3D 姿态估计常用的关键点名称（与百度人体关键点、MediaPipe Pose 的命名对齐） */
    public static final String LEFT_SHOULDER = "left_shoulder";

    public static final String RIGHT_SHOULDER = "right_shoulder";

    public static final String LEFT_HIP = "left_hip";

    public static final String RIGHT_HIP = "right_hip";

    public static final String LEFT_WRIST = "left_wrist";

    public static final String RIGHT_WRIST = "right_wrist";

    public static final String NOSE = "nose";

    /** 走动幅度理想区间（归一化画面宽度的比例） */
    private static final double WALKING_MIN = 0.03;

    private static final double WALKING_MAX = 0.22;

    /** 手势每秒理想位移（左右手腕位移之和，归一化画面宽度） */
    private static final double GESTURE_MIN = 0.30;

    private static final double GESTURE_MAX = 2.50;

    private PostureMetrics() {}

    /**
     * 计算姿态指标
     *
     * @param frames 关键点序列，按时间升序（内部会重新排序）
     * @return 指标结果；有效帧不足 2 帧时为空
     */
    public static Optional<Result> evaluate(List<PoseFrame> frames) {
        if (frames == null || frames.size() < 2) {
            return Optional.empty();
        }
        List<PoseFrame> sorted =
                frames.stream()
                        .filter(frame -> frame != null && frame.points() != null)
                        .sorted(Comparator.comparingLong(PoseFrame::timestampMs))
                        .toList();
        if (sorted.size() < 2) {
            return Optional.empty();
        }

        Double upright = uprightScore(sorted);
        Double walking = walkingScore(sorted);
        Double gesture = gestureScore(sorted);
        Double facing = facingScore(sorted);
        if (upright == null && walking == null && gesture == null && facing == null) {
            return Optional.empty();
        }

        // 缺失的指标按 60 分保守值参与加权，避免半身出画直接判 0
        double uprightFinal = upright == null ? 60 : upright;
        double walkingFinal = walking == null ? 60 : walking;
        double gestureFinal = gesture == null ? 60 : gesture;
        double facingFinal = facing == null ? 60 : facing;
        double total =
                uprightFinal * 0.30
                        + walkingFinal * 0.30
                        + gestureFinal * 0.25
                        + facingFinal * 0.15;

        return Optional.of(
                new Result(
                        round1(uprightFinal),
                        round1(walkingFinal),
                        round1(gestureFinal),
                        round1(facingFinal),
                        round1(total),
                        findings(uprightFinal, walkingFinal, gestureFinal, facingFinal)));
    }

    /** 直立度：肩中点→髋中点与竖直方向夹角越小越好（0° 得 100 分，每度扣 2.5 分） */
    private static Double uprightScore(List<PoseFrame> frames) {
        double sum = 0;
        int count = 0;
        for (PoseFrame frame : frames) {
            PosePoint ls = frame.point(LEFT_SHOULDER);
            PosePoint rs = frame.point(RIGHT_SHOULDER);
            PosePoint lh = frame.point(LEFT_HIP);
            PosePoint rh = frame.point(RIGHT_HIP);
            if (!valid(ls, rs, lh, rh)) {
                continue;
            }
            double shoulderX = (ls.x() + rs.x()) / 2;
            double shoulderY = (ls.y() + rs.y()) / 2;
            double hipX = (lh.x() + rh.x()) / 2;
            double hipY = (lh.y() + rh.y()) / 2;
            double dx = shoulderX - hipX;
            double dy = Math.abs(hipY - shoulderY);
            if (dy <= 0.01) {
                continue;
            }
            sum += Math.toDegrees(Math.atan2(Math.abs(dx), dy));
            count++;
        }
        return count == 0 ? null : clamp(100 - (sum / count) * 2.5, 0);
    }

    /** 走动幅度：髋中点横向极差落在理想区间得满分 */
    private static Double walkingScore(List<PoseFrame> frames) {
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        int count = 0;
        for (PoseFrame frame : frames) {
            PosePoint lh = frame.point(LEFT_HIP);
            PosePoint rh = frame.point(RIGHT_HIP);
            if (!valid(lh, rh)) {
                continue;
            }
            double hipX = (lh.x() + rh.x()) / 2;
            min = Math.min(min, hipX);
            max = Math.max(max, hipX);
            count++;
        }
        if (count < 2) {
            return null;
        }
        double amplitude = max - min;
        if (amplitude < WALKING_MIN) {
            // 幅度不足：按缺口线性扣分，整堂不动的典型得分为 55
            return clamp(100 - (WALKING_MIN - amplitude) * 1600, 50);
        }
        if (amplitude > WALKING_MAX) {
            return clamp(100 - (amplitude - WALKING_MAX) * 220, 55);
        }
        return 100.0;
    }

    /** 手势活跃度：左右手腕每秒归一化位移之和（对称张合的手势也能被感知） */
    private static Double gestureScore(List<PoseFrame> frames) {
        List<PoseFrame> ordered = new ArrayList<>(frames);
        double travel = 0;
        int samples = 0;
        for (int i = 1; i < ordered.size(); i++) {
            PoseFrame previous = ordered.get(i - 1);
            PoseFrame current = ordered.get(i);
            PosePoint previousLeft = previous.point(LEFT_WRIST);
            PosePoint currentLeft = current.point(LEFT_WRIST);
            PosePoint previousRight = previous.point(RIGHT_WRIST);
            PosePoint currentRight = current.point(RIGHT_WRIST);
            boolean pairValid =
                    valid(previousLeft, currentLeft) && valid(previousRight, currentRight);
            if (pairValid) {
                travel +=
                        Math.abs(currentLeft.x() - previousLeft.x())
                                + Math.abs(currentRight.x() - previousRight.x());
                samples++;
                continue;
            }
            if (valid(previousLeft, currentLeft)) {
                travel += Math.abs(currentLeft.x() - previousLeft.x());
                samples++;
            } else if (valid(previousRight, currentRight)) {
                travel += Math.abs(currentRight.x() - previousRight.x());
                samples++;
            }
        }
        if (samples == 0) {
            return null;
        }
        long durationMs =
                Math.max(
                        1,
                        ordered.get(ordered.size() - 1).timestampMs()
                                - ordered.get(0).timestampMs());
        double perSecond = travel / (durationMs / 1000.0);
        if (perSecond < GESTURE_MIN) {
            return clamp(100 - (GESTURE_MIN - perSecond) * 200, 40);
        }
        if (perSecond > GESTURE_MAX) {
            return clamp(100 - (perSecond - GESTURE_MAX) * 20, 55);
        }
        return 100.0;
    }

    /** 朝向：肩线越接近水平、头部越居中越好 */
    private static Double facingScore(List<PoseFrame> frames) {
        double sum = 0;
        int count = 0;
        for (PoseFrame frame : frames) {
            PosePoint ls = frame.point(LEFT_SHOULDER);
            PosePoint rs = frame.point(RIGHT_SHOULDER);
            if (!valid(ls, rs)) {
                continue;
            }
            double angle = PosePoint.angleFromHorizontal(ls, rs);
            // 肩线偏高/低说明侧身或抬手，超过 20° 开始明显扣分
            double frameScore = clamp(100 - Math.max(0, angle - 10) * 3.0, 0);
            PosePoint nose = frame.point(NOSE);
            if (nose != null && nose.valid()) {
                double centerX = (ls.x() + rs.x()) / 2;
                // 头部相对肩中点的偏移比例，0.15 以上说明扭头明显
                double offset = Math.abs(nose.x() - centerX);
                frameScore -= Math.max(0, offset - 0.15) * 200;
            }
            sum += clamp(frameScore, 0);
            count++;
        }
        return count == 0 ? null : sum / count;
    }

    private static List<String> findings(
            double upright, double walking, double gesture, double facing) {
        List<String> findings = new ArrayList<>();
        if (upright < 70) {
            findings.add("躯干与竖直方向夹角偏大（含胸或身体倾斜），建议挺直腰背、重心落在双脚之间");
        }
        if (walking < 60) {
            findings.add("讲台方位移动过少或过频，建议按环节适度走动（导入走近学生、板书时侧身回位）");
        }
        if (gesture < 60) {
            findings.add("手势偏少或幅度过大，建议用手势强调重点，避免双手下垂或频繁挥舞");
        }
        if (facing < 70) {
            findings.add("身体长时间侧向黑板或扭头，建议讲解时面向学生、仅书写时短暂侧身");
        }
        return findings;
    }

    private static boolean valid(PosePoint... points) {
        for (PosePoint point : points) {
            if (point == null || !point.valid()) {
                return false;
            }
        }
        return true;
    }

    private static double clamp(double value, double floor) {
        return Math.max(floor, Math.min(100, value));
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    /**
     * 姿态指标结果
     *
     * @param upright 直立度（0~100）
     * @param walking 走动幅度（0~100）
     * @param gesture 手势活跃度（0~100）
     * @param facing 朝向（0~100）
     * @param score 加权总分（0~100）
     * @param findings 面向学生的改进建议（可直接写入报告 issues）
     */
    public record Result(
            double upright,
            double walking,
            double gesture,
            double facing,
            double score,
            List<String> findings) {}
}
