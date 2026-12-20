package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.asr.config.AsrProperties;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 普通话评测器：降级行为与打分档位
 *
 * <p>不触网：只验证「无音频 / 未启用时返回 null（引擎按剩余权重归一化）」与字错率档位映射。 转写链路本身由 {@code AsrController} 的接口测试与 sidecar
 * 联调覆盖。
 */
class AsrEvaluatorTest {

    private final AsrProperties properties = new AsrProperties();

    @Test
    @DisplayName("未上传音频：不产出普通话分（返回 null，由引擎按剩余权重归一化）")
    void returnsNullWhenNoAudio() {
        AsrEvaluator evaluator = new AsrEvaluator(properties);

        TrialContext context =
                TrialContext.builder().taskId(1L).scriptText("同学们好，今天我们来学习分数的初步认识。").build();

        assertNull(evaluator.evaluate(context));
    }

    @Test
    @DisplayName("ASR 全局关闭：即使有音频也不产出普通话分")
    void returnsNullWhenAsrDisabled() {
        properties.setEnabled(false);
        AsrEvaluator evaluator = new AsrEvaluator(properties);

        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。")
                        .audioPath("trial-media/2026-12/demo.wav")
                        .build();

        assertNull(evaluator.evaluate(context));
    }

    @Test
    @DisplayName("ASR 后台执行中：不读取文件、不重复调用 sidecar，只写入处理说明")
    void runningTaskReturnsNote() {
        AsrEvaluator evaluator = new AsrEvaluator(properties);

        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。请同学们观察黑板上的图形并说一说。")
                        .audioPath("trial-media/2026-12/demo.mp3")
                        .asrTaskStatus("RUNNING")
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertNotNull(result);
        assertTrue(result.getDimensions() == null || result.getDimensions().isEmpty());
        String note = String.valueOf(result.getMediaAnalysis().get("asrNote"));
        assertTrue(note.contains("后台处理"), note);
    }

    @Test
    @DisplayName("直接消费当前音频的异步转写与元数据，计算 CER 和普通话分")
    void consumesPersistedTranscript() {
        AsrEvaluator evaluator = new AsrEvaluator(properties);
        String script = "同学们好，今天我们来学习分数的初步认识。请同学们观察黑板上的图形并说一说。";
        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText(script)
                        .audioPath("trial-media/2026-12/demo.wav")
                        .asrTranscript(script)
                        .asrAudioSeconds(12.5)
                        .asrInferenceSeconds(1.25)
                        .asrLanguage("zh")
                        .asrTaskStatus("SUCCEEDED")
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertEquals(1, result.getDimensions().size());
        assertEquals(95, result.getDimensions().get(0).getScore());
        assertEquals(0.0, result.getMediaAnalysis().get("cer"));
        assertEquals(12.5, result.getMediaAnalysis().get("audioSeconds"));
        assertEquals(1.25, result.getMediaAnalysis().get("inferenceSeconds"));
    }

    @Test
    @DisplayName("ASR 失败：保留具体错误提示，不影响其他维度")
    void failedTaskReturnsErrorNote() {
        AsrEvaluator evaluator = new AsrEvaluator(properties);
        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。请同学们观察黑板上的图形并说一说。")
                        .audioPath("trial-media/2026-12/demo.wav")
                        .asrTaskStatus("FAILED")
                        .asrError("sidecar 不可用")
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertTrue(result.getDimensions().isEmpty());
        assertTrue(
                String.valueOf(result.getMediaAnalysis().get("asrNote")).contains("sidecar 不可用"));
    }

    @Test
    @DisplayName("字错率档位映射：≤3% 优秀 95 分，>25% 55 分")
    void scoreMapping() {
        assertEquals(95, AsrEvaluator.scoreOfCer(0.0));
        assertEquals(95, AsrEvaluator.scoreOfCer(0.03));
        assertEquals(90, AsrEvaluator.scoreOfCer(0.05));
        assertEquals(82, AsrEvaluator.scoreOfCer(0.10));
        assertEquals(74, AsrEvaluator.scoreOfCer(0.15));
        assertEquals(65, AsrEvaluator.scoreOfCer(0.25));
        assertEquals(55, AsrEvaluator.scoreOfCer(0.60));
    }

    @Test
    @DisplayName("贡献契约：教学表达维度内权重 40（与规则分 60 加权合并）")
    void contributionWeight() {
        AsrEvaluator evaluator = new AsrEvaluator(properties);

        assertEquals(
                40,
                evaluator.contributions().get(com.example.module.evaluate.Dimension.EXPRESSION));
        assertEquals("ASR", evaluator.code());
    }
}
