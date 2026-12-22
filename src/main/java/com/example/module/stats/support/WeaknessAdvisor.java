package com.example.module.stats.support;

import com.example.module.stats.dto.DimensionAvgVO;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 薄弱项分析（技术方案 §2.5 9.2「薄弱项专项训练推送」的降级实现）
 *
 * <p>题目原文要求「根据薄弱项推送专项训练」。本系统的落点是**不做主动推送**，而是在学生个人统计页 给出「薄弱维度 + 对应建议 + 推荐题库」列表，由学生自己决定练什么——理由见技术方案
 * §2.2 第 9 行。
 *
 * <p>本类只做纯计算（无 IO、无 Spring 依赖），便于单测；题库查询由 {@code StatsServiceImpl} 负责。
 */
public final class WeaknessAdvisor {

    /*
     * 代码导读（薄弱项判定）：
     * - 输入各维度均分，过滤低于 80 的项，按分数升序，最多取 3 项；
     * - 输出 Weakness(key, name, avgScore, reason)，reason 包含阈值和练习建议；
     * - 纯函数，不读数据库、不调大模型，便于单测覆盖空输入、全达标、超 3 项等边界；
     * - 阈值和数量上限定义在类顶部常量中，修改口径只改一处。
     */
    /** 薄弱项判定线：维度均分低于该值即视为薄弱（及格线 60，优秀线 85，取中间偏上作为「待提高」线） */
    public static final double WEAKNESS_THRESHOLD = 80.0;

    /** 最多展示的薄弱项数量，避免列表过长淹没重点 */
    public static final int MAX_WEAKNESSES = 3;

    /** 维度 → 针对性训练建议（与 Dimension 的 key 对应） */
    private static final Map<String, String> TIPS =
            Map.of(
                    "content", "梳理五环节结构（导入-新授-练习-小结-作业），并确保任务给出的知识点全部讲到",
                    "expression", "放慢语速、减少口头禅；有声环境可用「跟读训练」纠正普通话字音",
                    "posture", "练习站姿与手势：讲解时面向学生，按环节适度走动，避免双手下垂",
                    "interaction", "增加提问与鼓励语，每 3~5 分钟安排一次师生互动",
                    "board", "提前设计板书结构，用 [板书] 标记关键结论，避免整堂只写标题",
                    "time", "按任务的标准环节配比排练，超时或提前结束都会扣分");

    private WeaknessAdvisor() {}

    /**
     * 维度 → 训练建议话术
     *
     * <p>统计页的薄弱项列表与站内通知推送（{@code WeaknessNoticeBuilder}）共用同一份话术，避免两处漂移。
     *
     * @param key 维度标识（{@code Dimension#getKey()}）
     * @return 该维度的建议；未知维度返回通用建议
     */
    public static String tipOf(String key) {
        return TIPS.getOrDefault(key, "针对该维度加强练习");
    }

    /**
     * 分析薄弱维度
     *
     * @param dimensions 学生各维度均分（可为空）
     * @return 低于阈值的维度，按分数升序排列，最多 {@link #MAX_WEAKNESSES} 个
     */
    public static List<Weakness> analyze(List<DimensionAvgVO> dimensions) {
        if (dimensions == null || dimensions.isEmpty()) {
            return List.of();
        }
        List<Weakness> weaknesses = new ArrayList<>();
        dimensions.stream()
                .filter(dimension -> dimension != null && dimension.getAvgScore() != null)
                .filter(dimension -> dimension.getAvgScore() < WEAKNESS_THRESHOLD)
                .sorted(Comparator.comparingDouble(DimensionAvgVO::getAvgScore))
                .limit(MAX_WEAKNESSES)
                .forEach(
                        dimension ->
                                weaknesses.add(
                                        new Weakness(
                                                dimension.getKey(),
                                                dimension.getName(),
                                                round1(dimension.getAvgScore()),
                                                "「"
                                                        + dimension.getName()
                                                        + "」均分 "
                                                        + round1(dimension.getAvgScore())
                                                        + "，低于 "
                                                        + (int) WEAKNESS_THRESHOLD
                                                        + " 分待提高线；建议："
                                                        + tipOf(dimension.getKey()))));
        return weaknesses;
    }

    private static double round1(Double value) {
        return Math.round(value * 10) / 10.0;
    }

    /**
     * 单个薄弱维度
     *
     * @param key 维度标识（{@code Dimension#getKey()}）
     * @param name 维度中文名
     * @param avgScore 维度均分
     * @param reason 面向学生的建议话术
     */
    public record Weakness(String key, String name, double avgScore, String reason) {}
}
