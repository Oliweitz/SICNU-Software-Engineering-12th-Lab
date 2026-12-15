package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.common.storage.MediaKind;
import com.example.common.storage.StorageService;
import com.example.common.storage.StoredFile;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

/** 音量评测器：客观分析优先、自评量表兜底、缺失时不产出（未评测而非 0 分） */
class VolumeEvaluatorTest {

    private static final String AUDIO_PATH = "trial-media/2026-12/demo.wav";

    @Test
    @DisplayName("贡献权重：教学表达维度 20（与规则文本 60、普通话 40 加权归一化）")
    void contributesExpressionWeight() {
        VolumeEvaluator evaluator = new VolumeEvaluator(storage(bytes -> tone()));

        assertEquals(Map.of(Dimension.EXPRESSION, 20), evaluator.contributions());
    }

    @Test
    @DisplayName("未上传音频且未填自评：不产出维度分（引擎视为未评测）")
    void noAudioAndNoSelfAssessmentReturnsEmpty() {
        VolumeEvaluator evaluator = new VolumeEvaluator(storage(bytes -> tone()));

        EvaluationResult result = evaluator.evaluate(TrialContext.builder().taskId(1L).build());

        assertFalse(result.evaluated());
        assertTrue(result.getDimensions().isEmpty());
    }

    @Test
    @DisplayName("未上传音频但有自评：按 1~5 折算并给出 INFO 说明")
    void selfAssessmentFallbackScores() {
        VolumeEvaluator evaluator = new VolumeEvaluator(storage(bytes -> tone()));

        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .taskId(1L)
                                .selfAssessment(Map.of("volume", 5))
                                .build());

        assertTrue(result.evaluated());
        assertEquals(100.0, result.getDimensions().get(0).getScore(), 0.01);
        assertEquals(Dimension.EXPRESSION.getKey(), result.getDimensions().get(0).getKey());
        assertTrue(result.getIssues().get(0).getTitle().contains("自评"));
    }

    @Test
    @DisplayName("上传正常音量 WAV：产出音量分与原始指标，不再使用自评")
    void audioAnalysisProducesScore() {
        VolumeEvaluator evaluator = new VolumeEvaluator(storage(bytes -> tone()));

        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .taskId(1L)
                                .audioPath(AUDIO_PATH)
                                .selfAssessment(Map.of("volume", 1))
                                .build());

        assertTrue(result.evaluated());
        assertTrue(result.getDimensions().get(0).getScore() >= 90, "得分应接近满分");
        assertTrue(result.getIssues().isEmpty(), "正常音量不应有问题项");
        assertNotNull(result.getMediaAnalysis().get("volume"));
        assertEquals("VOLUME", result.getEvaluators().get(0));
    }

    @Test
    @DisplayName("音频不是 WAV（如 mp3）：回退自评量表，仍给出说明")
    void nonWavFallsBackToSelfAssessment() {
        VolumeEvaluator evaluator =
                new VolumeEvaluator(storage(bytes -> new byte[] {1, 2, 3, 4, 5, 6, 7, 8}));

        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .taskId(1L)
                                .audioPath(AUDIO_PATH)
                                .selfAssessment(Map.of("volume", 3))
                                .build());

        assertTrue(result.evaluated());
        assertEquals(75.0, result.getDimensions().get(0).getScore(), 0.01);
        assertTrue(result.getIssues().get(0).getDetail().contains("自评"));
    }

    @Test
    @DisplayName("读取音频失败：回退自评量表，不让评测整体失败")
    void readFailureFallsBackToSelfAssessment() {
        StorageService broken =
                storage(
                        bytes -> {
                            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
                        });
        VolumeEvaluator evaluator = new VolumeEvaluator(broken);

        EvaluationResult result =
                evaluator.evaluate(
                        TrialContext.builder()
                                .taskId(1L)
                                .audioPath(AUDIO_PATH)
                                .selfAssessment(Map.of("volume", 1))
                                .build());

        assertEquals(50.0, result.getDimensions().get(0).getScore(), 0.01);
    }

    /** 1 秒 440Hz 正弦，振幅 0.2（约 -17 dBFS，落在理想区间） */
    private static byte[] tone() {
        int sampleRate = 16000;
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        for (int i = 0; i < sampleRate; i++) {
            double value = 0.2 * Math.sin(2 * Math.PI * 440 * i / sampleRate);
            int sample = (int) Math.round(value * 32767);
            pcm.write(sample & 0xFF);
            pcm.write((sample >> 8) & 0xFF);
        }
        byte[] data = pcm.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "RIFF");
        writeInt(out, 36 + data.length);
        writeAscii(out, "WAVE");
        writeAscii(out, "fmt ");
        writeInt(out, 16);
        writeShort(out, 1);
        writeShort(out, 1);
        writeInt(out, sampleRate);
        writeInt(out, sampleRate * 2);
        writeShort(out, 2);
        writeShort(out, 16);
        writeAscii(out, "data");
        writeInt(out, data.length);
        out.writeBytes(data);
        return out.toByteArray();
    }

    private static StorageService storage(java.util.function.Function<String, byte[]> reader) {
        return new StorageService() {
            @Override
            public StoredFile store(MediaKind kind, String category, MultipartFile file) {
                throw new UnsupportedOperationException("本用例不应触发上传");
            }

            @Override
            public Path locate(String relativePath) {
                throw new UnsupportedOperationException("本用例不应触发文件定位");
            }

            @Override
            public byte[] read(String relativePath) {
                return reader.apply(relativePath);
            }

            @Override
            public boolean delete(String relativePath) {
                return false;
            }
        };
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        for (int i = 0; i < text.length(); i++) {
            out.write(text.charAt(i));
        }
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        out.write((value >> 16) & 0xFF);
        out.write((value >> 24) & 0xFF);
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }
}
