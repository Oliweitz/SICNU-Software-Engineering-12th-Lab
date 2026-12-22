package com.example.module.evaluate.support;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 字错率（CER, Character Error Rate）计算（技术方案 §6.4）
 *
 * <p>用于普通话维度：ASR 识别文本 vs 试讲稿 → CER =（替换 + 删除 + 插入字符数）÷ 试讲稿字数。 按《普通话水平测试》口径，CER ≤ 3% 可视为「发音标准」，超过
 * 10% 说明存在明显的字音偏差或识别不清。
 *
 * <p>比对前先**归一化**：去掉 {@code [环节]} / {@code [板书]} 之类的标记、标点符号与空白——这些差异不代表发音错误， 不归一化会虚高 CER。
 */
public final class CerCalculator {

    /*
     * 代码导读（CER 计算）：
     * - normalize(): 去掉 [板书] 等标记、标点与空白并转小写，避免格式差异抬高字错率；
     * - cer(): Levenshtein 编辑距离 / 参考文本长度，结果截断到 0~1；参考为空按 1.0 处理；
     * - editDistance(): 替换/删除/插入代价均为 1，用两行滚动数组，空间复杂度 O(min(m,n))；
     * - 实现无 Spring/IO 依赖，便于直接列出“同字、替换、漏字、多字”四类单测。
     */
    /** 方括号标记：[板书] [环节] … */
    private static final Pattern MARKER = Pattern.compile("\\[[^]]*]");

    /** 标点与空白（中英文） */
    private static final Pattern PUNCTUATION =
            Pattern.compile("[\\p{Punct}\\p{IsPunctuation}\\s\\u3000]+");

    private CerCalculator() {}

    /**
     * 归一化文本：去标记 → 去标点空白 → 转小写
     *
     * @param text 原始文本（可为 null）
     * @return 归一化结果，null 视为空串
     */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String withoutMarkers = MARKER.matcher(text).replaceAll("");
        String withoutPunctuation = PUNCTUATION.matcher(withoutMarkers).replaceAll("");
        return withoutPunctuation.toLowerCase(Locale.ROOT);
    }

    /**
     * 计算字错率
     *
     * @param reference 参考文本（试讲稿）
     * @param hypothesis 识别文本（ASR 输出）
     * @return 0~1 之间的字错率；参考文本为空时返回 1.0（无法比对，按最差处理）
     */
    public static double cer(String reference, String hypothesis) {
        String ref = normalize(reference);
        String hyp = normalize(hypothesis);
        if (ref.isEmpty()) {
            return 1.0;
        }
        int distance = editDistance(ref, hyp);
        return Math.min(1.0, (double) distance / ref.length());
    }

    /**
     * 编辑距离（Levenshtein）：插入 / 删除 / 替换代价均为 1
     *
     * <p>实现用两行滚动数组，内存 O(min(m,n))。
     */
    static int editDistance(String left, String right) {
        int leftLength = left.length();
        int rightLength = right.length();
        if (leftLength == 0) {
            return rightLength;
        }
        if (rightLength == 0) {
            return leftLength;
        }
        int[] previous = new int[rightLength + 1];
        int[] current = new int[rightLength + 1];
        for (int j = 0; j <= rightLength; j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= leftLength; i++) {
            current[0] = i;
            char leftChar = left.charAt(i - 1);
            for (int j = 1; j <= rightLength; j++) {
                int cost = leftChar == right.charAt(j - 1) ? 0 : 1;
                current[j] =
                        Math.min(
                                Math.min(current[j - 1] + 1, previous[j] + 1),
                                previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[rightLength];
    }
}
