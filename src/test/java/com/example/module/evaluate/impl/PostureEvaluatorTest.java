package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.EvaluationResult;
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

/** 教姿教态评测器：降级语义与产出契约（不触网、不依赖 ffmpeg） */
class PostureEvaluatorTest {

    private final MediaFileLocator locator =
            relativePath -> Path.of("uploads").resolve(relativePath);

    @Test
    @DisplayName("未启用姿态评测：返回 null，引擎按剩余权重归一化（不计 0 分）")
    void returnsNullWhenDisabled() {
        PostureProperties properties = new PostureProperties();
        properties.setEnabled(false);
        PostureEvaluator evaluator =
                new PostureEvaluator(properties, locator, provider(stubClient(true)));

        assertNull(evaluator.evaluate(contextWithVideo()));
    }

    @Test
    @DisplayName("未上传视频：返回 null")
    void returnsNullWithoutVideo() {
        PostureEvaluator evaluator =
                new PostureEvaluator(enabledProperties(), locator, provider(stubClient(true)));

        assertNull(evaluator.evaluate(TrialContext.builder().taskId(1L).scriptText("试讲稿").build()));
    }

    @Test
    @DisplayName("未配置关键点服务：返回 null")
    void returnsNullWhenClientUnavailable() {
        PostureEvaluator evaluator =
                new PostureEvaluator(enabledProperties(), locator, provider(stubClient(false)));

        assertNull(evaluator.evaluate(contextWithVideo()));
    }

    @Test
    @DisplayName("关键点识别返回空：返回 null（数据不足视为未评测）")
    void returnsNullWhenNoFrames() {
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
        PostureEvaluator evaluator =
                new PostureEvaluator(enabledProperties(), locator, provider(client));

        assertNull(evaluator.evaluate(contextWithVideo()));
    }

    @Test
    @DisplayName("视频定位失败（文件被清理）：返回 null 而不是抛异常")
    void returnsNullWhenVideoMissing() {
        MediaFileLocator brokenLocator =
                relativePath -> {
                    throw new BizException(ResultCode.NOT_FOUND, "音视频文件不存在");
                };
        PostureEvaluator evaluator =
                new PostureEvaluator(
                        enabledProperties(), brokenLocator, provider(stubClient(true)));

        assertNull(evaluator.evaluate(contextWithVideo()));
    }

    @Test
    @DisplayName("正常识别：产出 posture 维度分、改进建议与 media_analysis 素材")
    void producesPostureDimension() {
        PoseEstimationClient client =
                new PoseEstimationClient() {
                    @Override
                    public boolean available() {
                        return true;
                    }

                    @Override
                    public List<PoseFrame> analyze(Path video) {
                        return frames();
                    }
                };
        PostureEvaluator evaluator =
                new PostureEvaluator(enabledProperties(), locator, provider(client));

        EvaluationResult result = evaluator.evaluate(contextWithVideo());

        assertNotNull(result);
        assertEquals(1, result.getDimensions().size());
        assertEquals(Dimension.POSTURE.getKey(), result.getDimensions().get(0).getKey());
        assertTrue(
                result.getDimensions().get(0).getScore() >= 0
                        && result.getDimensions().get(0).getScore() <= 100,
                "分数必须落在 0~100：" + result.getDimensions().get(0).getScore());
        assertEquals(List.of("POSTURE"), result.getEvaluators());
        assertTrue(result.getMediaAnalysis().containsKey("posture"));
        assertEquals(100, evaluator.contributions().get(Dimension.POSTURE));
    }

    private TrialContext contextWithVideo() {
        return TrialContext.builder()
                .taskId(1L)
                .scriptText("同学们好，今天我们来学习分数的初步认识。")
                .videoPath("media/1/demo.mp4")
                .build();
    }

    private PostureProperties enabledProperties() {
        PostureProperties properties = new PostureProperties();
        properties.setEnabled(true);
        properties.setEndpoint("http://127.0.0.1:9000/pose");
        return properties;
    }

    private PoseEstimationClient stubClient(boolean available) {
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

    private ObjectProvider<PoseEstimationClient> provider(PoseEstimationClient client) {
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

    /** 8 帧：站姿挺直、髋部小幅移动、双手交替摆动 */
    private List<PoseFrame> frames() {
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
