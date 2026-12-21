package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 语音语调（音高）指标：自相关基频、起伏半音、语调分与降级 */
class PitchMetricsTest {

    @Test
    @DisplayName("平稳单音（220Hz）：有效、音高≈220，语调偏平直并给出建议")
    void flatTone() {
        byte[] wav = constantWav(16000, 1, 2.0, 220.0);

        Optional<PitchMetrics.Result> result = PitchMetrics.evaluate(wav);

        assertTrue(result.isPresent());
        PitchMetrics.Result r = result.get();
        assertEquals(220.0, r.meanHz(), 8.0);
        assertTrue(r.pitchRangeSemitones() < 1.5, "平稳单音起伏应很小：" + r.pitchRangeSemitones());
        assertTrue(r.score() < 100, "语调平直应扣分：" + r.score());
        assertTrue(r.voicedRatio() > 0.5, "有声占比应较高：" + r.voicedRatio());
        assertTrue(
                r.findings().stream().anyMatch(f -> f.contains("语调偏平直")),
                "应提示语调平直：" + r.findings());
    }

    @Test
    @DisplayName("频率滑音（150→320Hz）：起伏落在理想区间，语调满分且无平直告警")
    void glidingTone() {
        byte[] wav = glideWav(16000, 2.0, 150.0, 320.0);

        PitchMetrics.Result r = PitchMetrics.evaluate(wav).orElseThrow();

        assertTrue(r.pitchRangeSemitones() > 4.0, "滑音起伏应明显：" + r.pitchRangeSemitones());
        assertTrue(r.pitchRangeSemitones() <= 12.0, "滑音起伏应落在理想区间：" + r.pitchRangeSemitones());
        assertEquals(100, r.score());
        assertTrue(
                r.findings().stream().noneMatch(f -> f.contains("语调偏平直")),
                "不应误报平直：" + r.findings());
    }

    @Test
    @DisplayName("静音 / 非法输入 / 过短音频：返回空（未评测，不是 0 分）")
    void returnsEmptyOnInvalid() {
        assertTrue(PitchMetrics.evaluate(silenceWav(16000, 2.0)).isEmpty(), "静音无有效人声");
        assertTrue(PitchMetrics.evaluate(new byte[10]).isEmpty());
        assertTrue(PitchMetrics.evaluate(null).isEmpty());
        assertTrue(PitchMetrics.evaluate("not a wav file at all".getBytes()).isEmpty());
        assertTrue(PitchMetrics.evaluate(constantWav(16000, 1, 0.1, 200.0)).isEmpty(), "过短");
    }

    @Test
    @DisplayName("双声道 WAV 同样可分析")
    void supportsStereo() {
        byte[] wav = constantWav(16000, 2, 1.5, 180.0);
        PitchMetrics.Result r = PitchMetrics.evaluate(wav).orElseThrow();
        assertEquals(180.0, r.meanHz(), 10.0);
    }

    @Test
    @DisplayName("语调分：4~12 半音满分；过平 / 过大按梯度扣分且有下限")
    void scoreThresholds() {
        assertEquals(100, PitchMetrics.scoreOf(4.0));
        assertEquals(100, PitchMetrics.scoreOf(8.0));
        assertEquals(100, PitchMetrics.scoreOf(12.0));
        assertEquals(76, PitchMetrics.scoreOf(2.0));
        assertEquals(52, PitchMetrics.scoreOf(0.0));
        assertEquals(80, PitchMetrics.scoreOf(16.0));
        assertEquals(60, PitchMetrics.scoreOf(20.0));
        assertEquals(45, PitchMetrics.scoreOf(-1));
        assertEquals(45, PitchMetrics.scoreOf(Double.NaN));
    }

    @Test
    @DisplayName("稳定性：滑音的音高标准差应显著大于平稳单音")
    void stabilityDistinguishesGlide() {
        PitchMetrics.Result flat =
                PitchMetrics.evaluate(constantWav(16000, 1, 2.0, 220.0)).orElseThrow();
        PitchMetrics.Result glide =
                PitchMetrics.evaluate(glideWav(16000, 2.0, 150.0, 320.0)).orElseThrow();

        assertTrue(glide.pitchStdSemitones() > flat.pitchStdSemitones() + 1.0);
        assertTrue(flat.pitchStdSemitones() < 0.5);
    }

    // ---------- 测试用 16bit PCM WAV 合成 ----------

    /** 恒定频率正弦波 WAV（振幅 0.3，不削波） */
    private static byte[] constantWav(int sampleRate, int channels, double seconds, double hz) {
        return synthWav(
                sampleRate, channels, seconds, timeSeconds -> 2 * Math.PI * hz * timeSeconds);
    }

    /** 频率从 startHz 线性滑到 endHz 的正弦波（相位为频率的积分） */
    private static byte[] glideWav(int sampleRate, double seconds, double startHz, double endHz) {
        double slope = (endHz - startHz) / seconds;
        return synthWav(
                sampleRate,
                1,
                seconds,
                timeSeconds ->
                        2
                                * Math.PI
                                * (startHz * timeSeconds
                                        + 0.5 * slope * timeSeconds * timeSeconds));
    }

    /** 合法 WAV 头 + 全零 PCM（静音） */
    private static byte[] silenceWav(int sampleRate, double seconds) {
        int frames = (int) Math.round(sampleRate * seconds);
        return wrapWav(sampleRate, 1, new byte[frames * 2]);
    }

    private static byte[] synthWav(
            int sampleRate, int channels, double seconds, DoubleUnaryOperator phaseAt) {
        int frames = (int) Math.round(sampleRate * seconds);
        ByteBuffer pcm = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            double timeSeconds = i / (double) sampleRate;
            short sample =
                    (short) Math.round(Math.sin(phaseAt.applyAsDouble(timeSeconds)) * 0.3 * 32767);
            for (int channel = 0; channel < channels; channel++) {
                pcm.putShort(sample);
            }
        }
        return wrapWav(sampleRate, channels, pcm.array());
    }

    private static byte[] wrapWav(int sampleRate, int channels, byte[] data) {
        ByteBuffer buffer = ByteBuffer.allocate(44 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes());
        buffer.putInt(36 + data.length);
        buffer.put("WAVE".getBytes());
        buffer.put("fmt ".getBytes());
        buffer.putInt(16);
        buffer.putShort((short) 1);
        buffer.putShort((short) channels);
        buffer.putInt(sampleRate);
        buffer.putInt(sampleRate * channels * 2);
        buffer.putShort((short) (channels * 2));
        buffer.putShort((short) 16);
        buffer.put("data".getBytes());
        buffer.putInt(data.length);
        buffer.put(data);
        return buffer.array();
    }
}
