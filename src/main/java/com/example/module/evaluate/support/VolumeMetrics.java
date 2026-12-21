package com.example.module.evaluate.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 试讲音频音量指标计算（技术方案 §6.4 音量指标）
 *
 * <p>输入 16bit PCM WAV 字节，输出四项 0~100 的指标与加权总分。<b>纯函数、无 IO、无 Spring 依赖</b>，可直接单测：
 *
 * <ul>
 *   <li><b>响度</b>：有效人声帧的平均响度（dBFS）。教室场景下 -26~-12 dBFS 清晰且不失真，过低后排听不清， 过高易爆音
 *   <li><b>稳定性</b>：人声帧响度的标准差。忽大忽小（<b>音量波动</b>）会打断听课节奏
 *   <li><b>清晰度</b>：接近 16bit 满幅的采样占比（削波/爆音）
 *   <li><b>连贯性</b>：静音帧占比。停顿过多说明讲解不连贯
 * </ul>
 *
 * <p>总分 = 响度 50% + 稳定性 20% + 连贯性 20% + 清晰度 10%。格式不支持（非 PCM / 非 16bit / 缺少 data 块）或有效人声不足 0.5s 时返回
 * {@link Optional#empty()}，调用方应视为「未评测」而不是 0 分。
 */
public final class VolumeMetrics {

    /** 分析帧长（毫秒）：50ms 兼顾时间分辨率与统计稳定性 */
    private static final int FRAME_MS = 50;

    /** 低于该响度视为静音帧（dBFS） */
    private static final double SILENCE_DBFS = -45.0;

    /** 理想讲话响度区间（dBFS）：教室场景的常用录音电平 */
    private static final double IDEAL_MIN_DBFS = -26.0;

    private static final double IDEAL_MAX_DBFS = -12.0;

    /** 接近 16bit 满幅（32767）即计为削波采样 */
    private static final int CLIP_AMPLITUDE = 32000;

    /** 有效人声帧下限（50ms × 10 = 0.5s），过短无法评估音量习惯 */
    private static final int MIN_SPEECH_FRAMES = 10;

    private VolumeMetrics() {}

    /**
     * 计算音量指标
     *
     * @param wav 16bit PCM WAV 文件字节（单/多声道均可）
     * @return 指标结果；格式不支持或有效人声不足时为空
     */
    public static Optional<Result> evaluate(byte[] wav) {
        WavFormat format = parseWav(wav);
        if (format == null) {
            return Optional.empty();
        }
        int frameSamples = Math.max(1, format.sampleRate * FRAME_MS / 1000);
        int frameCount = format.dataLength / (frameSamples * format.channels * 2);
        if (frameCount < 2) {
            return Optional.empty();
        }

        double[] frameDb = new double[frameCount];
        long clippedSamples = 0;
        long totalSamples = 0;
        int position = format.dataOffset;
        for (int frame = 0; frame < frameCount; frame++) {
            long sumSquares = 0;
            int samplesInFrame = frameSamples * format.channels;
            for (int i = 0; i < samplesInFrame; i++) {
                short sample = (short) ((wav[position + 1] << 8) | (wav[position] & 0xFF));
                if (sample >= CLIP_AMPLITUDE || sample <= -CLIP_AMPLITUDE) {
                    clippedSamples++;
                }
                sumSquares += (long) sample * sample;
                position += 2;
                totalSamples++;
            }
            double rms = Math.sqrt(sumSquares / (double) samplesInFrame) / 32768.0;
            frameDb[frame] = 20 * Math.log10(rms + 1e-9);
        }

        int speechFrames = 0;
        double dbSum = 0;
        for (double db : frameDb) {
            if (db > SILENCE_DBFS) {
                speechFrames++;
                dbSum += db;
            }
        }
        if (speechFrames < MIN_SPEECH_FRAMES) {
            // 全程近乎无声：多半是录音失败，不能据此判定「音量不达标」
            return Optional.empty();
        }
        double averageDb = dbSum / speechFrames;

        double variance = 0;
        for (double db : frameDb) {
            if (db > SILENCE_DBFS) {
                variance += (db - averageDb) * (db - averageDb);
            }
        }
        double stabilityDb = Math.sqrt(variance / speechFrames);
        double silenceRatio = (frameCount - speechFrames) / (double) frameCount;
        double clippingRatio = totalSamples == 0 ? 0 : clippedSamples / (double) totalSamples;

        double total =
                0.50 * loudnessScore(averageDb)
                        + 0.20 * stabilityScore(stabilityDb)
                        + 0.20 * continuityScore(silenceRatio)
                        + 0.10 * clippingScore(clippingRatio);
        int score = (int) Math.max(0, Math.min(100, Math.round(total)));

        return Optional.of(
                new Result(
                        averageDb,
                        stabilityDb,
                        silenceRatio,
                        clippingRatio,
                        score,
                        findingsOf(averageDb, stabilityDb, silenceRatio, clippingRatio)));
    }

    /** 响度分：理想区间满分，偏离 1dB 扣 8 分，最低 10 分（不直接判 0，留给教师复核） */
    private static double loudnessScore(double db) {
        if (db >= IDEAL_MIN_DBFS && db <= IDEAL_MAX_DBFS) {
            return 100;
        }
        if (db < IDEAL_MIN_DBFS) {
            return clamp(100 - (IDEAL_MIN_DBFS - db) * 8, 10, 100);
        }
        return clamp(100 - (db - IDEAL_MAX_DBFS) * 8, 10, 100);
    }

    /** 稳定性分：标准差 ≤4dB 满分，4~8dB 线性下降到 70，8~14dB 下降到 40，更大固定 40 */
    private static double stabilityScore(double standardDeviation) {
        if (standardDeviation <= 4) {
            return 100;
        }
        if (standardDeviation <= 8) {
            return 100 - (standardDeviation - 4) * 7.5;
        }
        if (standardDeviation <= 14) {
            return clamp(70 - (standardDeviation - 8) * 5, 40, 70);
        }
        return 40;
    }

    /** 清晰度分：削波采样占比越高扣分越多 */
    private static double clippingScore(double clippingRatio) {
        if (clippingRatio <= 0.001) {
            return 100;
        }
        if (clippingRatio <= 0.01) {
            return 85;
        }
        if (clippingRatio <= 0.05) {
            return 70;
        }
        return 50;
    }

    /** 连贯性分：静音帧占比越高说明停顿越多，超过 60% 视为讲解不连贯 */
    private static double continuityScore(double silenceRatio) {
        if (silenceRatio <= 0.30) {
            return 100;
        }
        if (silenceRatio <= 0.45) {
            return 80;
        }
        if (silenceRatio <= 0.60) {
            return 55;
        }
        return 35;
    }

    /** 面向学生的改进建议（可直接写入报告 issues） */
    private static List<String> findingsOf(
            double averageDb, double stabilityDb, double silenceRatio, double clippingRatio) {
        List<String> findings = new ArrayList<>();
        if (averageDb < -30) {
            findings.add(String.format("平均讲话音量偏低（%.1f dBFS），后排学生可能听不清，建议靠近麦克风或提高音量", averageDb));
        } else if (averageDb > -10) {
            findings.add(String.format("平均讲话音量偏高（%.1f dBFS），容易爆音并让听众疲劳，建议离麦克风远一些", averageDb));
        }
        if (clippingRatio > 0.01) {
            findings.add(
                    String.format("约 %.1f%% 的采样接近满幅（削波失真），建议降低录音增益或远离音源", clippingRatio * 100));
        }
        if (stabilityDb > 10) {
            findings.add(
                    String.format(
                            "音量起伏较大（标准差 %.1f dB），忽大忽小会打断听课节奏，" + "建议保持稳定发声、避免身体大幅远离麦克风",
                            stabilityDb));
        }
        if (silenceRatio > 0.50) {
            findings.add(String.format("静音占比 %.0f%%，停顿偏多，建议用过渡语衔接各环节", silenceRatio * 100));
        }
        return findings;
    }

    /** 解析 WAV 头：只接受 PCM / 16bit / 1~8 声道，其余格式交给调用方降级 */
    private static WavFormat parseWav(byte[] wav) {
        if (wav == null
                || wav.length < 44
                || wav[0] != 'R'
                || wav[1] != 'I'
                || wav[2] != 'F'
                || wav[3] != 'F'
                || wav[8] != 'W'
                || wav[9] != 'A'
                || wav[10] != 'V'
                || wav[11] != 'E') {
            return null;
        }
        Integer audioFormat = null;
        Integer channels = null;
        Integer sampleRate = null;
        Integer bitsPerSample = null;
        int dataOffset = -1;
        int dataLength = 0;
        int offset = 12;
        while (offset + 8 <= wav.length) {
            long size = readUInt32Le(wav, offset + 4);
            int body = offset + 8;
            if (body > wav.length) {
                return null;
            }
            if (isChunk(wav, offset, "fmt ") && size >= 16 && body + 16 <= wav.length) {
                audioFormat = readUInt16Le(wav, body);
                channels = readUInt16Le(wav, body + 2);
                sampleRate = (int) readUInt32Le(wav, body + 4);
                bitsPerSample = readUInt16Le(wav, body + 14);
            } else if (isChunk(wav, offset, "data")) {
                dataOffset = body;
                dataLength = (int) Math.min(size, wav.length - body);
            }
            long next = body + size + (size % 2);
            if (next <= offset || next > wav.length) {
                break;
            }
            offset = (int) next;
        }
        if (audioFormat == null
                || audioFormat != 1
                || channels == null
                || channels < 1
                || channels > 8
                || sampleRate == null
                || sampleRate <= 0
                || bitsPerSample == null
                || bitsPerSample != 16
                || dataOffset < 0
                || dataLength <= 0) {
            return null;
        }
        return new WavFormat(channels, sampleRate, dataOffset, dataLength);
    }

    private static boolean isChunk(byte[] bytes, int offset, String id) {
        return bytes[offset] == id.charAt(0)
                && bytes[offset + 1] == id.charAt(1)
                && bytes[offset + 2] == id.charAt(2)
                && bytes[offset + 3] == id.charAt(3);
    }

    private static int readUInt16Le(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }

    private static long readUInt32Le(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFFL)
                | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 3] & 0xFFL) << 24);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record WavFormat(int channels, int sampleRate, int dataOffset, int dataLength) {}

    /**
     * 音量指标结果
     *
     * @param averageDb 有效人声帧的平均响度（dBFS，负数）
     * @param stabilityDb 人声帧响度标准差（dB），越小越稳定
     * @param silenceRatio 静音帧占比（0~1）
     * @param clippingRatio 削波采样占比（0~1）
     * @param score 加权总分（0~100 整数）
     * @param findings 面向学生的改进建议（可直接写入报告 issues）
     */
    public record Result(
            double averageDb,
            double stabilityDb,
            double silenceRatio,
            double clippingRatio,
            int score,
            List<String> findings) {}
}
