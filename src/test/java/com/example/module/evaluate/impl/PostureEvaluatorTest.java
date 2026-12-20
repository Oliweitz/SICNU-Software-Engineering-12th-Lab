package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.evaluate.EvaluationEngine;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.IssueLevel;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.config.PostureProperties;
import com.example.module.evaluate.support.MediaFileLocator;
import com.example.module.evaluate.support.PoseEstimationClient;
import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PosePoint;
import com.example.module.evaluate.support.PostureMetrics;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** 教姿教态评测器：关键点客观分析、自评回退与引擎聚合契约（不触网、不依赖 ffmpeg） */
class PostureEvaluatorTest {

    private final MediaFileLocator locator =
            relativePath -> Path.of("uploads").resolve(relativePath);

    @Test
    @DisplayName("贡献契约：独占教姿教态维度，权重 100")
    void contributesPostureOnly() {
        assertEquals(
                Map.of(Dimension.POSTURE, 100), evaluator(enabledProperties()).contributions());
    }

    @Test
    @DisplayName("正常识别：产出 posture 维度分、改进建议与 media_analysis 素材")
    void producesPostureDimension() {
        PostureEvaluator evaluator = evaluator(enabledProperties(), stubClient(true));

        EvaluationResult result = evaluator.evaluate(contextWithVideo(null));

        assertNotNull(result);
        assertEquals(1, result.getDimensions().size());
        assertEquals(Dimension.POSTURE.getKey(), result.getDimensions().get(0).getKey());
        assertTrue(
                result.getDimensions().get(0).getScore() >= 0
                        && result.getDimensions().get(0).getScore() <= 100,
                "分数必须落在 0~100：" + result.getDimensions().get(0).getScore());
        assertEquals(List.of("POSTURE"), result.getEvaluators());
        assertTrue(result.getMediaAnalysis().containsKey("posture"));
    }

    @Test
    @DisplayName("关键点数据可用时优先于自评量表")
    void objectiveAnalysisWinsOverSelfAssessment() {
        PostureEvaluator evaluator = evaluator(enabledProperties(), stubClient(true));

        EvaluationResult result = evaluator.evaluate(contextWithVideo(1));

        assertTrue(result.getMediaAnalysis().containsKey("posture"));
        assertTrue(
                result.getIssues().stream().noneMatch(issue -> issue.getTitle().contains("自评")),
                "有客观分析时不应出现自评提示");
    }

    @Test
    @DisplayName("未启用关键点分析：回退自评量表，不记 0 分")
    void fallsBackToSelfAssessmentWhenDisabled() {
        PostureEvaluator evaluator = evaluator(disabledProperties(), stubClient(false));

        assertEquals(87.5, scoreOf(evaluator.evaluate(contextWithVideo(4))));
    }

    @Test
    @DisplayName("未上传视频：回退自评量表；未填自评时返回空结果")
    void fallsBackToSelfAssessmentWithoutVideo() {
        PostureEvaluator evaluator = evaluator(enabledProperties(), stubClient(true));

        assertEquals(75.0, scoreOf(evaluator.evaluate(contextWithoutVideo(3))));
        assertFalse(evaluator.evaluate(contextWithoutVideo(null)).evaluated());
    }

    @Test
    @DisplayName("未配置关键点服务：回退自评量表")
    void fallsBackToSelfAssessmentWhenClientUnavailable() {
        PostureEvaluator evaluator = evaluator(enabledProperties(), stubClient(false));

        assertEquals(100.0, scoreOf(evaluator.evaluate(contextWithVideo(5))));
    }

    @Test
    @DisplayName("关键点识别返回空：视为数据不足，回退自评量表")
    void fallsBackWhenNoFrames() {
        PoseEstimationClient client =
                new PoseEstimationClient() {
                    @Override
                    public boolean available() {
                        return true;
                    }

                    @Override
                    public List<PoseFrame> analyze(Path video) {
                        return List.of();
                    }
                };
        PostureEvaluator evaluator = evaluator(enabledProperties(), client);

        assertEquals(62.5, scoreOf(evaluator.evaluate(contextWithVideo(2))));
        assertFalse(evaluator.evaluate(contextWithVideo(null)).evaluated());
    }

    @Test
    @DisplayName("视频定位失败（文件被清理）：回退自评量表而不抛异常")
    void fallsBackWhenVideoMissing() {
        MediaFileLocator brokenLocator =
                relativePath -> {
                    throw new BizException(ResultCode.NOT_FOUND, "音视频文件不存在");
                };
        PostureEvaluator evaluator =
                new PostureEvaluator(
                        enabledProperties(), brokenLocator, provider(stubClient(true)));

        assertEquals(50.0, scoreOf(evaluator.evaluate(contextWithVideo(1))));
    }

    @Test
    @DisplayName("自评 5 分：折算 100 分并附带自评提示")
    void fullRatingScoresHundred() {
        EvaluationResult result =
                evaluator(disabledProperties()).evaluate(context(null, Map.of("posture", 5)));

        assertEquals(1, result.getDimensions().size());
        DimensionScore score = result.getDimensions().get(0);
        assertEquals(Dimension.POSTURE.getKey(), score.getKey());
        assertEquals(100.0, score.getScore());
        assertEquals(IssueLevel.INFO, result.getIssues().get(0).getLevel());
        assertTrue(result.getIssues().get(0).getTitle().contains("自评"));
    }

    @Test
    @DisplayName("自评 1~5 线性折算：1→50、3→75、4→87.5")
    void mapsRatingsLinearly() {
        PostureEvaluator evaluator = evaluator(disabledProperties());

        assertEquals(50.0, scoreOf(evaluator.evaluate(context(null, Map.of("posture", 1)))));
        assertEquals(75.0, scoreOf(evaluator.evaluate(context(null, Map.of("posture", 3)))));
        assertEquals(87.5, scoreOf(evaluator.evaluate(context(null, Map.of("posture", 4)))));
    }

    @Test
    @DisplayName("未填写自评 / 缺少 posture 字段：不产出维度分")
    void skipsWithoutSelfAssessment() {
        PostureEvaluator evaluator = evaluator(disabledProperties());

        assertFalse(evaluator.evaluate(context(null, null)).evaluated());
        assertFalse(evaluator.evaluate(context(null, Map.of("volume", 4))).evaluated());
    }

    @Test
    @DisplayName("自评越界：不产出维度分，不静默截断")
    void skipsOutOfRangeRating() {
        PostureEvaluator evaluator = evaluator(disabledProperties());

        assertFalse(evaluator.evaluate(context(null, Map.of("posture", 0))).evaluated());
        assertFalse(evaluator.evaluate(context(null, Map.of("posture", 6))).evaluated());
    }

    @Test
    @DisplayName("引擎聚合：有自评时纳入教姿教态，无自评时自动排除")
    void engineIncludesPostureOnlyWhenRated() {
        RuleEvaluator rule = new RuleEvaluator();
        EvaluationEngine engine =
                new EvaluationEngine(List.of(rule, evaluator(disabledProperties())));

        EvaluationResult withPosture =
                engine.evaluate(context(null, Map.of("posture", 4, "volume", 4)));
        EvaluationResult withoutPosture = engine.evaluate(context(null, null));

        assertTrue(hasPosture(withPosture));
        assertEquals(87.5, postureScore(withPosture));
        assertFalse(hasPosture(withoutPosture), "未填自评时教姿教态不应出现在报告中");
    }

    @Test
    @DisplayName("浏览器上报的关键点帧：即使未启用外部关键点服务也优先做客观分析")
    void usesBrowserPoseFramesFirst() {
        PostureEvaluator evaluator = evaluator(disabledProperties(), stubClient(false));
        TrialContext ctx =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。")
                        .selfAssessment(Map.of("posture", 1))
                        .poseFrames(frames())
                        .build();

        EvaluationResult result = evaluator.evaluate(ctx);

        assertTrue(hasPosture(result));
        assertTrue(result.getMediaAnalysis().containsKey("posture"));
        assertTrue(
                result.getIssues().stream().noneMatch(issue -> issue.getTitle().contains("自评")),
                "有浏览器关键点帧时不应回退自评");
        assertTrue(postureScore(result) > 50.0);
    }

    @Test
    @DisplayName("关键点帧不足 2 帧：忽略该帧序列，回退自评量表")
    void ignoresInsufficientPoseFrames() {
        PostureEvaluator evaluator = evaluator(disabledProperties(), stubClient(false));
        TrialContext ctx =
                TrialContext.builder()
                        .taskId(1L)
                        .selfAssessment(Map.of("posture", 4))
                        .poseFrames(frames().subList(0, 1))
                        .build();

        assertEquals(87.5, scoreOf(evaluator.evaluate(ctx)));
    }

    private PostureEvaluator evaluator(PostureProperties properties) {
        return evaluator(properties, stubClient(false));
    }

    private PostureEvaluator evaluator(PostureProperties properties, PoseEstimationClient client) {
        return new PostureEvaluator(properties, locator, provider(client));
    }

    private static TrialContext contextWithVideo(Integer selfPostureRating) {
        return context(
                "media/1/demo.mp4",
                selfPostureRating == null ? null : Map.of("posture", selfPostureRating));
    }

    private static TrialContext contextWithoutVideo(Integer selfPostureRating) {
        return context(
                null, selfPostureRating == null ? null : Map.of("posture", selfPostureRating));
    }

    private static TrialContext context(String videoPath, Map<String, Integer> selfAssessment) {
        return TrialContext.builder()
                .taskId(1L)
                .scriptText("同学们好，今天我们来学习分数的初步认识。")
                .videoPath(videoPath)
                .selfAssessment(selfAssessment)
                .build();
    }

    private static PostureProperties enabledProperties() {
        PostureProperties properties = new PostureProperties();
        properties.setEnabled(true);
        properties.setEndpoint("http://127.0.0.1:9000/pose");
        return properties;
    }

    private static PostureProperties disabledProperties() {
        PostureProperties properties = new PostureProperties();
        properties.setEnabled(false);
        return properties;
    }

    private static PoseEstimationClient stubClient(boolean available) {
        return new PoseEstimationClient() {
            @Override
            public boolean available() {
                return available;
            }

            @Override
            public List<PoseFrame> analyze(Path video) {
                return frames();
            }
        };
    }

    private static ObjectProvider<PoseEstimationClient> provider(PoseEstimationClient client) {
        return new ObjectProvider<>() {
            @Override
            public PoseEstimationClient getObject() {
                return client;
            }

            @Override
            public PoseEstimationClient getIfAvailable() {
                return client;
            }
        };
    }

    private static double scoreOf(EvaluationResult result) {
        assertEquals(1, result.getDimensions().size());
        return result.getDimensions().get(0).getScore();
    }

    private static boolean hasPosture(EvaluationResult result) {
        return result.getDimensions().stream()
                .anyMatch(item -> Dimension.POSTURE.getKey().equals(item.getKey()));
    }

    private static double postureScore(EvaluationResult result) {
        return result.getDimensions().stream()
                .filter(item -> Dimension.POSTURE.getKey().equals(item.getKey()))
                .findFirst()
                .orElseThrow()
                .getScore();
    }

    /** 8 帧：站姿挺直、髋部小幅移动、双手交替摆动 */
    private static List<PoseFrame> frames() {
        List<PoseFrame> frames = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Map<String, PosePoint> points = new HashMap<>();
            double hipX = 0.45 + (i % 4) * 0.033;
            double swing = (i % 2 == 0) ? 0.10 : -0.10;
            points.put(PostureMetrics.LEFT_SHOULDER, new PosePoint(hipX - 0.1, 0.3, 0.95));
            points.put(PostureMetrics.RIGHT_SHOULDER, new PosePoint(hipX + 0.1, 0.3, 0.95));
            points.put(PostureMetrics.LEFT_HIP, new PosePoint(hipX - 0.05, 0.6, 0.95));
            points.put(PostureMetrics.RIGHT_HIP, new PosePoint(hipX + 0.05, 0.6, 0.95));
            points.put(PostureMetrics.NOSE, new PosePoint(hipX, 0.22, 0.95));
            points.put(PostureMetrics.LEFT_WRIST, new PosePoint(0.35 + swing, 0.55, 0.9));
            points.put(PostureMetrics.RIGHT_WRIST, new PosePoint(0.65 - swing, 0.55, 0.9));
            frames.add(new PoseFrame(i * 500L, points));
        }
        return frames;
    }
}
