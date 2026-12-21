package com.example.module.evaluate.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 语音语调（音高）指标计算（题目需求 7.1：跟读训练、语音语调纠正）
 *
 * <p>输入 16bit PCM WAV 字节，用自相关法估计有声帧基频 F0，输出音高起伏、稳定性与语调分。<b>纯函数、无 IO、无 Spring 依赖</b>，可直接单测：
 *
 * <ul>
 *   <li><b>平均音高</b>：有声帧 F0 中位数（Hz），用于提示偏高 / 偏低
 *   <li><b>音高起伏</b>：10%~90% 分位 F0 的半音差，反映语调变化幅度；也用于识别「语调平直」
 *   <li><b>音高稳定性</b>：各有声帧相对中位数音高的半音标准差
 *   <li><b>有声占比</b>：有声帧 / 全部分析帧，过低说明音量太小或环境太吵
 * </ul>
 *
 * <p>语调分：起伏落在 4~12 个半音为理想区间得 100 分；过平（&lt;4）每少 1 半音扣 12 分（下限 45）； 起伏过大（&gt;12）每多 1 半音扣 5 分（下限
 * 55）。格式不支持、有效人声不足（有声帧 &lt; 5）时返回 {@link Optional#empty()}，调用方应视为「未评测」而不是 0 分。
 */
public final class PitchMetrics {

    /** 分析帧长（毫秒） */
    private static final int FRAME_MS = 40;

    /** 帧移（毫秒） */
    private static final int HOP_MS = 20;

    /** 有声判定：帧 RMS（归一化到 0~1）低于该值视为静音 */
    private static final double MIN_VOICED_RMS = 0.01;

    /** 自相关峰值下限：低于该值说明不像周期信号（清音 / 噪声） */
    private static final double MIN_CORRELATION = 0.45;

    /** 基频搜索范围（Hz）：覆盖成人男女说话与朗读的常见音域 */
    private static final double MIN_HZ = 70.0;

    private static final double MAX_HZ = 500.0;

    /** 有效有声帧下限 */
    private static final int MIN_VOICED_FRAMES = 5;

    /** 理想音高起伏区间（半音） */
    private static final double IDEAL_MIN_SEMITONES = 4.0;

    private static final double IDEAL_MAX_SEMITONES = 12.0;

    /** 自相关分析统一降到约 8kHz，降低计算量（基频 &lt; 500Hz，4kHz 采样率足够） */
    private static final int ANALYSIS_RATE = 8000;

    private PitchMetrics() {}

    /**
     * 计算语音语调指标
     *
     * @param wav 16bit PCM WAV 文件字节（单 / 多声道均可）
     * @return 指标结果；格式不支持或有效人声不足时为空
     */
    public static Optional<Result> evaluate(byte[] wav) {
        WavFormat format = parseWav(wav);
        if (format == null) {
            return Optional.empty();
        }
        double[] samples = toMonoDecimated(wav, format);
        if (samples == null) {
            return Optional.empty();
        }
        int rate = format.sampleRate() / decimateFactor(format.sampleRate());
        int frameLen = Math.max(32, rate * FRAME_MS / 1000);
        int hop = Math.max(1, rate * HOP_MS / 1000);
        if (samples.length < frameLen) {
            return Optional.empty();
        }
        int minLag = Math.max(1, (int) Math.ceil(rate / MAX_HZ));
        int maxLag = Math.min(frameLen - 1, (int) Math.floor(rate / MIN_HZ));
        if (maxLag <= minLag) {
            return Optional.empty();
        }

        int totalFrames = (samples.length - frameLen) / hop + 1;
        List<Double> f0s = new ArrayList<>();
        double[] centered = new double[frameLen];
        double[] corr = new double[maxLag + 1];
        for (int frame = 0; frame < totalFrames; frame++) {
            int offset = frame * hop;
            double mean = 0;
            for (int i = 0; i < frameLen; i++) {
                mean += samples[offset + i];
            }
            mean /= frameLen;
            double energy = 0;
            for (int i = 0; i < frameLen; i++) {
                centered[i] = samples[offset + i] - mean;
                energy += centered[i] * centered[i];
            }
            double rms = Math.sqrt(energy / frameLen);
            if (rms < MIN_VOICED_RMS || energy <= 0) {
                continue;
            }
            int bestLag = -1;
            double bestCorr = MIN_CORRELATION;
            for (int lag = minLag; lag <= maxLag; lag++) {
                double sum = 0;
                int limit = frameLen - lag;
                for (int i = 0; i < limit; i++) {
                    sum += centered[i] * centered[i + lag];
                }
                double value = sum / energy;
                corr[lag] = value;
                if (value > bestCorr) {
                    bestCorr = value;
                    bestLag = lag;
                }
            }
            if (bestLag < 0) {
                continue;
            }
            // 倍周期（低八度）纠错：若 lag/2 处自相关同样足够强，取更短周期（更高基频）
            while (bestLag / 2 >= minLag && corr[bestLag / 2] >= bestCorr * 0.85) {
                bestLag /= 2;
                bestCorr = Math.max(bestCorr, corr[bestLag]);
            }
            double f0 = rate / (double) bestLag;
            if (f0 >= MIN_HZ && f0 <= MAX_HZ) {
                f0s.add(f0);
            }
        }
        if (f0s.size() < MIN_VOICED_FRAMES) {
            return Optional.empty();
        }
        Collections.sort(f0s);
        double median = percentile(f0s, 0.5);
        double p10 = percentile(f0s, 0.10);
        double p90 = percentile(f0s, 0.90);
        double rangeSemitones = 12 * log2(p90 / p10);
        double variance = 0;
        for (double f0 : f0s) {
            double semitoneOffset = 12 * log2(f0 / median);
            variance += semitoneOffset * semitoneOffset;
        }
        double stdSemitones = Math.sqrt(variance / f0s.size());
        double voicedRatio = f0s.size() / (double) totalFrames;
        double rangeRounded = round1(rangeSemitones);
        int score = scoreOf(rangeSemitones);
        List<String> findings = new ArrayList<>();
        if (rangeSemitones < IDEAL_MIN_SEMITONES) {
            findings.add(
                    String.format(
                            "语调偏平直（音高起伏约 %.1f 个半音，理想 4~12）：建议在重点词句加重语气，陈述句句末微降、疑问句句末上扬。",
                            rangeSemitones));
        } else if (rangeSemitones > IDEAL_MAX_SEMITONES) {
            findings.add(
                    String.format("语调起伏偏大（约 %.1f 个半音）：注意保持自然平稳，避免忽高忽低分散学生注意力。", rangeSemitones));
        }
        if (voicedRatio < 0.2) {
            findings.add(
                    String.format(
                            "有效人声占比偏低（%.0f%%）：录音音量偏小或环境嘈杂，建议靠近麦克风并在安静环境重录。", voicedRatio * 100));
        }
        return Optional.of(
                new Result(
                        round1(median),
                        rangeRounded,
                        round1(stdSemitones),
                        Math.round(voicedRatio * 1000) / 1000.0,
                        score,
                        findings));
    }

    /**
     * 语调分：起伏 4~12 半音得 100；过平 / 过大按梯度扣分（纯函数便于单测）
     *
     * @param rangeSemitones 10%~90% 分位音高的半音差
     */
    public static int scoreOf(double rangeSemitones) {
        if (!Double.isFinite(rangeSemitones) || rangeSemitones < 0) {
            return 45;
        }
        if (rangeSemitones < IDEAL_MIN_SEMITONES) {
            return (int) Math.round(clamp(100 - (IDEAL_MIN_SEMITONES - rangeSemitones) * 12, 45));
        }
        if (rangeSemitones > IDEAL_MAX_SEMITONES) {
            return (int) Math.round(clamp(100 - (rangeSemitones - IDEAL_MAX_SEMITONES) * 5, 55));
        }
        return 100;
    }

    private static double clamp(double value, double min) {
        return Math.max(min, Math.min(100, value));
    }

    private static double log2(double value) {
        return Math.log(value) / Math.log(2);
    }

    private static double percentile(List<Double> sorted, double ratio) {
        if (sorted.isEmpty()) {
            return 0;
        }
        double index = ratio * (sorted.size() - 1);
        int lower = (int) Math.floor(index);
        int upper = Math.min(sorted.size() - 1, lower + 1);
        double frac = index - lower;
        return sorted.get(lower) * (1 - frac) + sorted.get(upper) * frac;
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static int decimateFactor(int sampleRate) {
        return Math.max(1, sampleRate / ANALYSIS_RATE);
    }

    /** 解码为单声道并抽取到约 8kHz；非法数据返回 null */
    private static double[] toMonoDecimated(byte[] wav, WavFormat format) {
        int channels = format.channels();
        int frameBytes = channels * 2;
        int sampleFrames = format.dataLength() / frameBytes;
        if (sampleFrames <= 0) {
            return null;
        }
        int factor = decimateFactor(format.sampleRate());
        int outLength = sampleFrames / factor;
        if (outLength <= 0) {
            return null;
        }
        double[] output = new double[outLength];
        for (int out = 0; out < outLength; out++) {
            double sum = 0;
            for (int k = 0; k < factor; k++) {
                int sampleIndex = out * factor + k;
                int base = format.dataOffset() + sampleIndex * frameBytes;
                for (int ch = 0; ch < channels; ch++) {
                    short sample =
                            (short) ((wav[base + ch * 2 + 1] << 8) | (wav[base + ch * 2] & 0xFF));
                    sum += sample;
                }
            }
            output[out] = sum / (factor * channels * 32768.0);
        }
        return output;
    }

    /** 解析 16bit PCM WAV 头：返回声道数 / 采样率 / data 块偏移与长度；不支持时返回 null */
    private static WavFormat parseWav(byte[] wav) {
        if (wav == null || wav.length < 44) {
            return null;
        }
        if (wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F') {
            return null;
        }
        if (wav[8] != 'W' || wav[9] != 'A' || wav[10] != 'V' || wav[11] != 'E') {
            return null;
        }
        int position = 12;
        int channels = 0;
        int sampleRate = 0;
        int bitsPerSample = 0;
        int audioFormat = 0;
        int dataOffset = -1;
        int dataLength = 0;
        while (position + 8 <= wav.length) {
            String chunkId =
                    new String(wav, position, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int chunkSize = readIntLe(wav, position + 4);
            int payload = position + 8;
            if (chunkSize < 0) {
                return null;
            }
            if ("fmt ".equals(chunkId)) {
                if (chunkSize < 16 || payload + 16 > wav.length) {
                    return null;
                }
                audioFormat = readShortLe(wav, payload);
                channels = readShortLe(wav, payload + 2);
                sampleRate = readIntLe(wav, payload + 4);
                bitsPerSample = readShortLe(wav, payload + 14);
            } else if ("data".equals(chunkId)) {
                dataOffset = payload;
                dataLength = Math.min(chunkSize, wav.length - payload);
                break;
            }
            position = payload + chunkSize + (chunkSize & 1);
        }
        if (audioFormat != 1
                || channels < 1
                || channels > 2
                || sampleRate < 4000
                || sampleRate > 96000
                || bitsPerSample != 16
                || dataOffset < 0
                || dataLength <= 0) {
            return null;
        }
        return new WavFormat(channels, sampleRate, dataOffset, dataLength);
    }

    private static int readIntLe(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF)
                | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16)
                | ((bytes[offset + 3] & 0xFF) << 24);
    }

    private static int readShortLe(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }

    private record WavFormat(int channels, int sampleRate, int dataOffset, int dataLength) {}

    /**
     * 语音语调指标结果
     *
     * @param meanHz 平均音高（Hz，有声帧中位数）
     * @param pitchRangeSemitones 音高起伏（10%~90% 分位半音差）
     * @param pitchStdSemitones 音高标准差（相对中位数的半音）
     * @param voicedRatio 有效有声帧占比（0~1）
     * @param score 语调分（0~100 整数）
     * @param findings 面向学生的改进建议
     */
    public record Result(
            double meanHz,
            double pitchRangeSemitones,
            double pitchStdSemitones,
            double voicedRatio,
            int score,
            List<String> findings) {}
}
