package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.Optional;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 音量指标计算（技术方案 §6.4 音量指标）：打分档位、问题定位与降级语义 */
class VolumeMetricsTest {

    private static final int SAMPLE_RATE = 16000;

    private static final double TWO_PI_440 = 2 * Math.PI * 440;

    @Test
    @DisplayName("正常讲话音量（约 -17 dBFS）：高分且无改进建议")
    void normalLoudnessScoresHigh() {
        VolumeMetrics.Result result = evaluate(tone(0.20, 1.0)).orElseThrow();

        assertTrue(
                result.averageDb() > -20 && result.averageDb() < -14, "响度：" + result.averageDb());
        assertTrue(result.score() >= 90, "得分：" + result.score());
        assertTrue(result.findings().isEmpty(), result.findings().toString());
    }

    @Test
    @DisplayName("音量过低（约 -43 dBFS）：明显扣分并提示后排听不清")
    void tooQuietScoresLow() {
        VolumeMetrics.Result result = evaluate(tone(0.01, 1.0)).orElseThrow();

        assertTrue(result.score() <= 60, "得分：" + result.score());
        assertTrue(findingContains(result, "偏低"), result.findings().toString());
    }

    @Test
    @DisplayName("音量过高且削波：识别爆音并给出提示")
    void clippingIsDetected() {
        byte[] square = wav(1.0, 1, 16, t -> Math.sin(TWO_PI_440 * t) >= 0 ? 0.999 : -0.999);

        VolumeMetrics.Result result = evaluate(square).orElseThrow();

        assertTrue(result.clippingRatio() > 0.5, "削波占比：" + result.clippingRatio());
        assertTrue(findingContains(result, "削波"), result.findings().toString());
        assertTrue(result.score() < 80, "得分：" + result.score());
    }

    @Test
    @DisplayName("音量忽大忽小：稳定性低并提示起伏")
    void unstableVolumeIsDetected() {
        byte[] uneven = wav(1.0, 1, 16, t -> (t < 0.5 ? 0.30 : 0.01) * Math.sin(TWO_PI_440 * t));

        VolumeMetrics.Result result = evaluate(uneven).orElseThrow();

        assertTrue(result.stabilityDb() > 10, "标准差：" + result.stabilityDb());
        assertTrue(findingContains(result, "起伏"), result.findings().toString());
    }

    @Test
    @DisplayName("静音占比过高：提示停顿偏多")
    void tooMuchSilenceIsDetected() {
        byte[] sparse = wav(1.8, 1, 16, t -> t < 1.2 ? 0 : 0.20 * Math.sin(TWO_PI_440 * t));

        VolumeMetrics.Result result = evaluate(sparse).orElseThrow();

        assertTrue(result.silenceRatio() > 0.5, "静音占比：" + result.silenceRatio());
        assertTrue(findingContains(result, "静音占比"), result.findings().toString());
    }

    @Test
    @DisplayName("立体声 WAV：声道平均后与单声道得分一致")
    void stereoHasSameScore() {
        int monoScore = evaluate(tone(0.20, 1.0)).orElseThrow().score();
        int stereoScore =
                evaluate(wav(1.0, 2, 16, t -> 0.20 * Math.sin(TWO_PI_440 * t)))
                        .orElseThrow()
                        .score();

        assertEquals(monoScore, stereoScore);
    }

    @Test
    @DisplayName("全程静音 / 音频过短：返回空（未评测），不记 0 分")
    void silentOrTooShortReturnsEmpty() {
        assertTrue(evaluate(tone(0, 1.0)).isEmpty());
        assertTrue(evaluate(tone(0.20, 0.2)).isEmpty());
    }

    @Test
    @DisplayName("非 PCM 16bit WAV（24bit）或非 WAV：返回空，交给自评量表兜底")
    void unsupportedFormatReturnsEmpty() {
        assertTrue(evaluate(wav(1.0, 1, 24, t -> 0.20 * Math.sin(TWO_PI_440 * t))).isEmpty());
        assertTrue(evaluate(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}).isEmpty());
        assertTrue(evaluate(new byte[0]).isEmpty());
    }

    private static Optional<VolumeMetrics.Result> evaluate(byte[] wav) {
        return VolumeMetrics.evaluate(wav);
    }

    private static boolean findingContains(VolumeMetrics.Result result, String keyword) {
        return result.findings().stream().anyMatch(finding -> finding.contains(keyword));
    }

    private static byte[] tone(double amplitude, double seconds) {
        return wav(seconds, 1, 16, t -> amplitude * Math.sin(TWO_PI_440 * t));
    }

    /**
     * 生成 PCM WAV
     *
     * @param seconds 时长（秒）
     * @param channels 声道数
     * @param bits 位深（16 / 24）
     * @param valueAt 采样值函数，入参为秒，返回 -1~1 的归一化振幅
     */
    private static byte[] wav(double seconds, int channels, int bits, DoubleUnaryOperator valueAt) {
        int bytesPerSample = bits / 8;
        int samples = (int) (SAMPLE_RATE * seconds);
        long max = (1L << (bits - 1)) - 1;
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        for (int i = 0; i < samples; i++) {
            double value = valueAt.applyAsDouble((double) i / SAMPLE_RATE);
            long raw = Math.round(value * max);
            for (int c = 0; c < channels; c++) {
                for (int b = 0; b < bytesPerSample; b++) {
                    pcm.write((int) ((raw >> (8 * b)) & 0xFF));
                }
            }
        }
        byte[] data = pcm.toByteArray();
        int blockAlign = channels * bytesPerSample;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "RIFF");
        writeInt(out, 36 + data.length);
        writeAscii(out, "WAVE");
        writeAscii(out, "fmt ");
        writeInt(out, 16);
        writeShort(out, 1);
        writeShort(out, channels);
        writeInt(out, SAMPLE_RATE);
        writeInt(out, SAMPLE_RATE * blockAlign);
        writeShort(out, blockAlign);
        writeShort(out, bits);
        writeAscii(out, "data");
        writeInt(out, data.length);
        out.writeBytes(data);
        return out.toByteArray();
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
