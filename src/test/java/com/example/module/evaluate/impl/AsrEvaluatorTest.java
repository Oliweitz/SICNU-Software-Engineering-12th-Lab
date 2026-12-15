package com.example.module.evaluate.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.storage.StorageService;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.config.AsrProperties;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.evaluate.EvaluationResult;
import com.example.module.evaluate.TrialContext;
import com.example.module.evaluate.support.SentenceFeedbackAnalyzer.SentenceFeedback;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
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

    private final StorageService storageService =
            new StorageService() {
                @Override
                public com.example.common.storage.StoredFile store(
                        com.example.common.storage.MediaKind kind,
                        String category,
                        org.springframework.web.multipart.MultipartFile file) {
                    throw new UnsupportedOperationException("本用例不应触发上传");
                }

                @Override
                public java.nio.file.Path locate(String relativePath) {
                    throw new UnsupportedOperationException("本用例不应触发文件读取");
                }

                @Override
                public byte[] read(String relativePath) {
                    throw new UnsupportedOperationException("本用例不应触发文件读取");
                }

                @Override
                public boolean delete(String relativePath) {
                    return false;
                }
            };

    @Test
    @DisplayName("未上传音频：不产出普通话分（返回 null，由引擎按剩余权重归一化）")
    void returnsNullWhenNoAudio() {
        AsrEvaluator evaluator = new AsrEvaluator(null, storageService, properties);

        TrialContext context =
                TrialContext.builder().taskId(1L).scriptText("同学们好，今天我们来学习分数的初步认识。").build();

        assertNull(evaluator.evaluate(context));
    }

    @Test
    @DisplayName("ASR 全局关闭：即使有音频也不产出普通话分")
    void returnsNullWhenAsrDisabled() {
        properties.setEnabled(false);
        AsrEvaluator evaluator = new AsrEvaluator(null, storageService, properties);

        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。")
                        .audioPath("trial-media/2026-12/demo.wav")
                        .build();

        assertNull(evaluator.evaluate(context));
    }

    @Test
    @DisplayName("非 WAV 音频：不产出普通话分，但写入 asrNote 说明未做语音识别")
    void nonWavAudioReturnsNote() {
        byte[] mp3 = new byte[] {0x49, 0x44, 0x33, 0x03, 0x00, 0x00};
        StorageService nonWavStorage =
                new StorageService() {
                    @Override
                    public com.example.common.storage.StoredFile store(
                            com.example.common.storage.MediaKind kind,
                            String category,
                            org.springframework.web.multipart.MultipartFile file) {
                        throw new UnsupportedOperationException("本用例不应触发上传");
                    }

                    @Override
                    public java.nio.file.Path locate(String relativePath) {
                        throw new UnsupportedOperationException("本用例不应触发文件定位");
                    }

                    @Override
                    public byte[] read(String relativePath) {
                        return mp3;
                    }

                    @Override
                    public boolean delete(String relativePath) {
                        return false;
                    }
                };
        AsrEvaluator evaluator = new AsrEvaluator(null, nonWavStorage, properties);

        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("同学们好，今天我们来学习分数的初步认识。请同学们观察黑板上的图形并说一说。")
                        .audioPath("trial-media/2026-12/demo.mp3")
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertNotNull(result);
        assertTrue(result.getDimensions() == null || result.getDimensions().isEmpty());
        String note = String.valueOf(result.getMediaAnalysis().get("asrNote"));
        assertTrue(note.contains("WAV"), note);
    }

    @Test
    @DisplayName("转写成功：写入逐句建议 sentenceFeedback（讲稿分句 + 顺序对齐）")
    void writesSentenceFeedback() {
        byte[] wav = new byte[44];
        wav[0] = 'R';
        wav[1] = 'I';
        wav[2] = 'F';
        wav[3] = 'F';
        wav[8] = 'W';
        wav[9] = 'A';
        wav[10] = 'V';
        wav[11] = 'E';
        StorageService wavStorage =
                new StorageService() {
                    @Override
                    public com.example.common.storage.StoredFile store(
                            com.example.common.storage.MediaKind kind,
                            String category,
                            org.springframework.web.multipart.MultipartFile file) {
                        throw new UnsupportedOperationException("本用例不应触发上传");
                    }

                    @Override
                    public java.nio.file.Path locate(String relativePath) {
                        throw new UnsupportedOperationException("本用例不应触发文件定位");
                    }

                    @Override
                    public byte[] read(String relativePath) {
                        return wav;
                    }

                    @Override
                    public boolean delete(String relativePath) {
                        return false;
                    }
                };
        AsrClient stubClient =
                new AsrClient(new AsrProperties(), new ObjectMapper()) {
                    @Override
                    public AsrTranscriptVO transcribe(byte[] audio, String language) {
                        return new AsrTranscriptVO("今天我们学习分数的初步认识", 12.0, 1.2, "zh");
                    }
                };
        AsrEvaluator evaluator = new AsrEvaluator(stubClient, wavStorage, properties);

        TrialContext context =
                TrialContext.builder()
                        .taskId(1L)
                        .scriptText("今天我们学习分数的初步认识。同学们请拿出练习本。")
                        .audioPath("trial-media/2026-12/demo.wav")
                        .build();

        EvaluationResult result = evaluator.evaluate(context);

        assertNotNull(result);
        Object raw = result.getMediaAnalysis().get("sentenceFeedback");
        assertTrue(raw instanceof List<?>, String.valueOf(raw));
        @SuppressWarnings("unchecked")
        List<SentenceFeedback> feedbacks = (List<SentenceFeedback>) raw;
        // 第二句没有出现在转写里：逐句对齐应把它标成 BAD（偏差 100%）
        assertEquals(2, feedbacks.size());
        assertEquals("GOOD", feedbacks.get(0).level().name());
        assertEquals("BAD", feedbacks.get(1).level().name());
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
        AsrEvaluator evaluator = new AsrEvaluator(null, storageService, properties);

        assertEquals(
                40,
                evaluator.contributions().get(com.example.module.evaluate.Dimension.EXPRESSION));
        assertEquals("ASR", evaluator.code());
    }
}
