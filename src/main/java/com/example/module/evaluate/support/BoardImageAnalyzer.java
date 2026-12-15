package com.example.module.evaluate.support;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * 板书截图整洁度分析（技术方案 §2.5 4.5「板书字迹工整」的客观化实现）
 *
 * <p>不依赖外部模型，用三项图像指标刻画「字迹工整」：
 *
 * <ul>
 *   <li><b>清晰度</b>：拉普拉斯响应方差，越低说明拍摄模糊/对焦不准；
 *   <li><b>墨迹占比</b>：深色像素比例，过低说明板书内容太少，过高说明涂改/拥挤；
 *   <li><b>行整齐度</b>：按水平投影切分文本行，统计行高与行距的变异系数，越整齐越低。
 * </ul>
 *
 * <p>综合分 = 清晰度 40% + 墨迹占比 30% + 行整齐度 30%。本类只做纯计算（无 Spring、无 IO）， 输入为图片字节，便于单测； 文件读取由 trial 模块负责。
 */
public final class BoardImageAnalyzer {

    /** 分析前统一缩放到该宽度，控制计算量并降低分辨率差异的影响 */
    private static final int TARGET_WIDTH = 480;

    /** 清晰度归一化参考值：拉普拉斯方差达到该值即视为清晰 */
    private static final double SHARPNESS_REFERENCE = 2000.0;

    /** 理想墨迹占比（板书内容与留白的平衡点） */
    private static final double IDEAL_INK_RATIO = 0.16;

    private BoardImageAnalyzer() {}

    /**
     * 分析板书截图
     *
     * @param imageBytes 图片字节（PNG / JPG）
     * @return 指标 Map；图片无法解码时返回空 Map（调用方据此跳过板书客观评分）
     */
    public static Map<String, Double> analyze(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            return Map.of();
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(imageBytes));
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
        if (image == null || image.getWidth() <= 1 || image.getHeight() <= 1) {
            return Map.of();
        }

        BufferedImage gray = toGray(resize(image));
        double sharpness = laplacianVariance(gray);
        double inkRatio = inkRatio(gray);
        double alignment = alignmentDeviation(gray);

        double sharpScore =
                clamp(
                        100 * Math.log10(1 + sharpness) / Math.log10(1 + SHARPNESS_REFERENCE),
                        0,
                        100);
        double inkScore;
        if (inkRatio < 0.02) {
            inkScore = 25;
        } else if (inkRatio > 0.40) {
            inkScore = 45;
        } else {
            inkScore = clamp(100 - Math.abs(inkRatio - IDEAL_INK_RATIO) * 350, 0, 100);
        }
        double alignScore = clamp(100 * (1 - Math.min(1, alignment)), 0, 100);
        double total = 0.4 * sharpScore + 0.3 * inkScore + 0.3 * alignScore;

        Map<String, Double> metrics = new LinkedHashMap<>();
        metrics.put("sharpness", round2(sharpness));
        metrics.put("inkRatio", round2(inkRatio));
        metrics.put("alignment", round2(alignment));
        metrics.put("bands", (double) bandCount(gray));
        metrics.put("sharpScore", round2(sharpScore));
        metrics.put("inkScore", round2(inkScore));
        metrics.put("alignScore", round2(alignScore));
        metrics.put("score", round2(total));
        return metrics;
    }

    private static BufferedImage resize(BufferedImage source) {
        if (source.getWidth() <= TARGET_WIDTH) {
            return source;
        }
        int height = Math.max(1, source.getHeight() * TARGET_WIDTH / source.getWidth());
        BufferedImage target = new BufferedImage(TARGET_WIDTH, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, TARGET_WIDTH, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    /** 转灰度：按人眼亮度权重加权 RGB */
    private static BufferedImage toGray(BufferedImage source) {
        BufferedImage gray =
                new BufferedImage(
                        source.getWidth(), source.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = gray.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return gray;
    }

    /** 拉普拉斯响应方差：边缘越锐利、细节越丰富，方差越大 */
    private static double laplacianVariance(BufferedImage gray) {
        int width = gray.getWidth();
        int height = gray.getHeight();
        if (width < 3 || height < 3) {
            return 0;
        }
        double sum = 0;
        double squareSum = 0;
        int count = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int response =
                        -4 * luminance(gray, x, y)
                                + luminance(gray, x - 1, y)
                                + luminance(gray, x + 1, y)
                                + luminance(gray, x, y - 1)
                                + luminance(gray, x, y + 1);
                sum += response;
                squareSum += (double) response * response;
                count++;
            }
        }
        if (count == 0) {
            return 0;
        }
        double mean = sum / count;
        return Math.max(0, squareSum / count - mean * mean);
    }

    /** 墨迹占比：低于自适应阈值的像素视为板书笔迹 */
    private static double inkRatio(BufferedImage gray) {
        double[] stats = luminanceStats(gray);
        double threshold = clamp(stats[0] - stats[1], 40, 200);
        int ink = 0;
        int total = gray.getWidth() * gray.getHeight();
        for (int y = 0; y < gray.getHeight(); y++) {
            for (int x = 0; x < gray.getWidth(); x++) {
                if (luminance(gray, x, y) < threshold) {
                    ink++;
                }
            }
        }
        return total == 0 ? 0 : ink * 1.0 / total;
    }

    /** 行整齐度偏差：文本行高与行距的变异系数均值，0 表示完全规整 */
    private static double alignmentDeviation(BufferedImage gray) {
        int[] rowInk = rowInkCounts(gray);
        int max = 0;
        for (int value : rowInk) {
            max = Math.max(max, value);
        }
        if (max <= 0) {
            return 0.7;
        }
        int rowThreshold = Math.max(1, (int) Math.round(max * 0.2));
        int[] bandHeights = new int[rowInk.length];
        int bandCount = 0;
        int run = 0;
        boolean inBand = false;
        for (int value : rowInk) {
            boolean inkRow = value > rowThreshold;
            if (inkRow) {
                run++;
                inBand = true;
            } else if (inBand) {
                bandHeights[bandCount++] = run;
                run = 0;
                inBand = false;
            }
        }
        if (inBand) {
            bandHeights[bandCount++] = run;
        }
        if (bandCount < 2) {
            return 0.6;
        }
        double bandCv = coefficientOfVariation(bandHeights, bandCount);
        double gapCv = gapVariation(rowInk, rowThreshold);
        return clamp((bandCv + gapCv) / 2, 0, 1.5);
    }

    /** 行间距变异系数：只统计相邻文本带之间的连续空白行数 */
    private static double gapVariation(int[] rowInk, int rowThreshold) {
        int[] gaps = new int[rowInk.length];
        int gapCount = 0;
        int blankRun = 0;
        boolean seenBand = false;
        for (int value : rowInk) {
            boolean inkRow = value > rowThreshold;
            if (inkRow) {
                if (seenBand && blankRun > 0) {
                    gaps[gapCount++] = blankRun;
                }
                blankRun = 0;
                seenBand = true;
            } else if (seenBand) {
                blankRun++;
            }
        }
        return gapCount < 2 ? 0.35 : coefficientOfVariation(gaps, gapCount);
    }

    private static int bandCount(BufferedImage gray) {
        int[] rowInk = rowInkCounts(gray);
        int max = 0;
        for (int value : rowInk) {
            max = Math.max(max, value);
        }
        if (max <= 0) {
            return 0;
        }
        int threshold = Math.max(1, (int) Math.round(max * 0.2));
        int count = 0;
        boolean inBand = false;
        for (int value : rowInk) {
            boolean inkRow = value > threshold;
            if (inkRow && !inBand) {
                count++;
            }
            inBand = inkRow;
        }
        return count;
    }

    private static int[] rowInkCounts(BufferedImage gray) {
        double[] stats = luminanceStats(gray);
        double threshold = clamp(stats[0] - stats[1], 40, 200);
        int[] counts = new int[gray.getHeight()];
        for (int y = 0; y < gray.getHeight(); y++) {
            int count = 0;
            for (int x = 0; x < gray.getWidth(); x++) {
                if (luminance(gray, x, y) < threshold) {
                    count++;
                }
            }
            counts[y] = count;
        }
        return counts;
    }

    /** 返回 [均值, 标准差] */
    private static double[] luminanceStats(BufferedImage gray) {
        long sum = 0;
        long squareSum = 0;
        int count = gray.getWidth() * gray.getHeight();
        for (int y = 0; y < gray.getHeight(); y++) {
            for (int x = 0; x < gray.getWidth(); x++) {
                int value = luminance(gray, x, y);
                sum += value;
                squareSum += (long) value * value;
            }
        }
        if (count == 0) {
            return new double[] {0, 0};
        }
        double mean = sum * 1.0 / count;
        double variance = squareSum * 1.0 / count - mean * mean;
        return new double[] {mean, Math.sqrt(Math.max(0, variance))};
    }

    private static double coefficientOfVariation(int[] values, int count) {
        if (count == 0) {
            return 0;
        }
        double sum = 0;
        for (int i = 0; i < count; i++) {
            sum += values[i];
        }
        double mean = sum / count;
        if (mean <= 0) {
            return 0;
        }
        double squareSum = 0;
        for (int i = 0; i < count; i++) {
            double diff = values[i] - mean;
            squareSum += diff * diff;
        }
        return Math.sqrt(squareSum / count) / mean;
    }

    private static int luminance(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return (int) Math.round(0.299 * red + 0.587 * green + 0.114 * blue);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
