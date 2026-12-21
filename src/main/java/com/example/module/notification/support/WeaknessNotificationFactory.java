package com.example.module.notification.support;

import com.example.module.evaluate.DimensionScore;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 薄弱项通知内容生成（技术方案 §2.5 9.2「薄弱项专项训练推送」的主动推送实现）
 *
 * <p>从本次报告维度分中挑出低于 80 分的维度，生成一条站内通知；同一试讲用 {@code bizKey} 保证幂等， 重复评测不会重复轰炸学生。
 * 推荐题库仍由统计页给出，通知负责把学生「叫到」训练入口。
 */
public final class WeaknessNotificationFactory {

    /** 薄弱项判定线，与学生统计页口径一致 */
    public static final double THRESHOLD = 80.0;

    /** 单条通知最多列出的薄弱维度数 */
    public static final int MAX_ITEMS = 3;

    private static final Map<String, String> TIPS =
            Map.of(
                    "content", "梳理五环节结构（导入-新授-练习-小结-作业），确保知识点全部讲到",
                    "expression", "放慢语速、减少口头禅，可按逐句建议做跟读练习",
                    "posture", "练习站姿与手势，讲解时面向学生、按环节适度走动",
                    "interaction", "增加提问与鼓励语，每 3~5 分钟安排一次师生互动",
                    "board", "提前设计板书结构，保持行距均匀、字迹清晰",
                    "time", "按标准环节配比排练，避免超时或提前结束");

    private WeaknessNotificationFactory() {}

    /**
     * 生成薄弱项通知草稿
     *
     * @param trialId 试讲 id
     * @param dimensions 本次报告维度分
     * @return 通知草稿；没有低于阈值的维度时返回 null（不推送）
     */
    public static Draft fromTrial(Long trialId, List<DimensionScore> dimensions) {
        if (dimensions == null || dimensions.isEmpty()) {
            return null;
        }
        List<DimensionScore> weaknesses =
                dimensions.stream()
                        .filter(item -> item != null && item.getScore() < THRESHOLD)
                        .sorted(Comparator.comparingDouble(DimensionScore::getScore))
                        .limit(MAX_ITEMS)
                        .toList();
        if (weaknesses.isEmpty()) {
            return null;
        }
        StringBuilder content = new StringBuilder("本次试讲发现 ");
        content.append(weaknesses.size()).append(" 项待提高：");
        for (int i = 0; i < weaknesses.size(); i++) {
            DimensionScore weakness = weaknesses.get(i);
            if (i > 0) {
                content.append("；");
            }
            content.append("「")
                    .append(weakness.getName())
                    .append("」")
                    .append(formatScore(weakness.getScore()))
                    .append(" 分（建议：")
                    .append(TIPS.getOrDefault(weakness.getKey(), "针对该维度加强练习"))
                    .append("）");
        }
        content.append("。可前往统计分析查看推荐题库，或回到报告查看逐句建议与语音示范。");
        return new Draft("薄弱项训练提醒", content.toString(), "/stats", "trial:" + trialId + ":weakness");
    }

    private static String formatScore(double score) {
        return String.valueOf(Math.round(score * 10) / 10.0);
    }

    /**
     * 通知草稿
     *
     * @param title 标题
     * @param content 正文
     * @param link 站内跳转地址
     * @param bizKey 幂等键
     */
    public record Draft(String title, String content, String link, String bizKey) {}
}
