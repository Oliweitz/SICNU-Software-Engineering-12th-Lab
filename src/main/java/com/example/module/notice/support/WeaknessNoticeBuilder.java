package com.example.module.notice.support;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.stats.support.WeaknessAdvisor;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 薄弱项推送文案生成（技术方案 §2.5 9.2「薄弱项专项训练推送」的主动版）
 *
 * <p>报告生成后，从本次六维得分里挑出低于待提高线的维度，生成一条面向学生本人的站内通知； 阈值、维度上限与训练话术全部复用 {@link
 * WeaknessAdvisor}，避免统计页与推送两处漂移。
 *
 * <p>纯计算类（无 IO、无 Spring 依赖），便于单测；落库与分页由 {@code NoticeServiceImpl} 负责。
 */
public final class WeaknessNoticeBuilder {

    /** 薄弱项判定线：复用统计页口径（低于该分即视为薄弱） */
    public static final double THRESHOLD = WeaknessAdvisor.WEAKNESS_THRESHOLD;

    /** 单条通知最多列出的薄弱维度数 */
    public static final int MAX_ITEMS = WeaknessAdvisor.MAX_WEAKNESSES;

    /** 与 {@code sys_notice.title} 列宽一致 */
    private static final int MAX_TITLE_CHARS = 120;

    /** 与 {@code sys_notice.content} 列宽一致 */
    private static final int MAX_CONTENT_CHARS = 1000;

    private WeaknessNoticeBuilder() {}

    /**
     * 生成推送文案
     *
     * @param dimensions 本次报告的维度得分
     * @param taskTitle 任务标题（用于标题文案，可空）
     * @return 需要推送时返回文案；全部维度达标或没有维度分时返回空（不打扰学生）
     */
    public static Optional<Draft> build(List<DimensionScore> dimensions, String taskTitle) {
        if (dimensions == null || dimensions.isEmpty()) {
            return Optional.empty();
        }
        List<DimensionScore> weak =
                dimensions.stream()
                        .filter(dimension -> dimension != null && dimension.getScore() < THRESHOLD)
                        .sorted(Comparator.comparingDouble(DimensionScore::getScore))
                        .limit(MAX_ITEMS)
                        .toList();
        if (weak.isEmpty()) {
            return Optional.empty();
        }

        String title =
                truncate(
                        "薄弱项训练推送："
                                + (taskTitle == null || taskTitle.isBlank()
                                        ? "本次试讲"
                                        : taskTitle.trim()),
                        MAX_TITLE_CHARS);

        StringBuilder content = new StringBuilder("本次试讲有 ");
        content.append(weak.size()).append(" 个维度低于 ").append((int) THRESHOLD).append(" 分待提高线：");
        for (int i = 0; i < weak.size(); i++) {
            DimensionScore dimension = weak.get(i);
            if (i > 0) {
                content.append("；");
            }
            content.append("「")
                    .append(nameOf(dimension))
                    .append("」")
                    .append(round1(dimension.getScore()))
                    .append(" 分，建议：")
                    .append(WeaknessAdvisor.tipOf(dimension.getKey()));
        }
        content.append("。可到「我的训练统计」查看推荐题库与历史进步曲线。");

        return Optional.of(new Draft(title, truncate(content.toString(), MAX_CONTENT_CHARS)));
    }

    private static String nameOf(DimensionScore dimension) {
        if (dimension.getName() != null && !dimension.getName().isBlank()) {
            return dimension.getName();
        }
        return Dimension.fromKey(dimension.getKey()).map(Dimension::getName).orElse("未知维度");
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static String truncate(String text, int maxChars) {
        return text.length() <= maxChars ? text : text.substring(0, maxChars - 1) + "…";
    }

    /**
     * 待落库的通知文案
     *
     * @param title 通知标题（已按列宽截断）
     * @param content 通知正文（已按列宽截断）
     */
    public record Draft(String title, String content) {}
}
