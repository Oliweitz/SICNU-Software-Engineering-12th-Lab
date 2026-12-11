package com.example.module.evaluate.impl;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.Evaluator;
import com.example.module.evaluate.IssueItem;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 教姿教态评测器（降级实现）：视频关键点分析尚未接入，暂按自评量表折算
 *
 * <p>设计目标是对试讲视频 FFmpeg 抽帧 → 人体关键点 → 躯干直立度、走动幅度、手势活跃度、面向朝向，
 * 换算为姿态分。当前工程没有本地关键点模型，按技术方案 6.4 的保底策略，先使用学生提交时录入的
 * 自评量表 {@code selfAssessment.posture}（1~5）折算为姿态分：
 *
 * <ul>
 *   <li>1 分 → 50，2 分 → 62.5，3 分 → 75，4 分 → 87.5，5 分 → 100
 *   <li>未填写自评或取值越界时返回空结果，引擎将该维度排除在总分与报告之外，不记 0 分
 * </ul>
 *
 * <p>自评只是**降级数据源**，报告中会附带 INFO 提示；接入视频姿态分析后，应以客观指标覆盖本实现。
 */
@Component
public class PostureEvaluator implements Evaluator {

    /** 教姿教态维度独占权重 */
    private static final int POSTURE_WEIGHT = 100;

    /** 自评量表中的教姿教态字段 */
    private static final String SELF_ASSESSMENT_KEY = "posture";

    private static final int MIN_RATING = 1;

    private static final int MAX_RATING = 5;

    @Override
    public Map<Dimension, Integer> contributions() {
        return Map.of(Dimension.POSTURE, POSTURE_WEIGHT);
    }

    @Override
    public EvaluationResult evaluate(TrialContext ctx) {
        Map<String, Integer> selfAssessment = ctx == null ? null : ctx.getSelfAssessment();
        if (selfAssessment == null) {
            return EvaluationResult.empty();
        }
        Integer rating = selfAssessment.get(SELF_ASSESSMENT_KEY);
        if (rating == null || rating < MIN_RATING || rating > MAX_RATING) {
            // 无自评或取值越界：不产出该维度分，由引擎按未评测处理
            return EvaluationResult.empty();
        }
        return EvaluationResult.builder()
                .totalScore(0)
                .dimensions(
                        List.of(
                                DimensionScore.builder()
                                        .key(Dimension.POSTURE.getKey())
                                        .name(Dimension.POSTURE.getName())
                                        .score(scoreOf(rating))
                                        .weight(0)
                                        .build()))
                .issues(
                        List.of(
                                IssueItem.builder()
                                        .dimension(Dimension.POSTURE.getKey())
                                        .level(IssueLevel.INFO)
                                        .title("教姿教态暂按自评折算")
                                        .detail("视频姿态分析尚未接入，当前使用自评量表 " + rating + "/5 折算")
                                        .suggestion("上传包含全身的试讲视频后，可获得站姿、走动与手势的客观分析。")
                                        .build()))
                .build();
    }

    /** 自评 1~5 折算为 50~100：1→50、2→62.5、3→75、4→87.5、5→100 */
    private static double scoreOf(int rating) {
        return 50 + (rating - MIN_RATING) * 12.5;
    }
}
