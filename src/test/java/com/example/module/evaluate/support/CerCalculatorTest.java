package com.example.module.evaluate.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 字错率计算（技术方案 §6.4） */
class CerCalculatorTest {

    @Test
    @DisplayName("归一化：去掉 [板书] 标记、标点与空白，不影响实际字音比对")
    void normalizeStripsMarkersPunctuationAndSpaces() {
        String raw = "[环节]导入：同学们好，[板书] 分数的初步认识！";

        assertEquals("导入同学们好分数的初步认识", CerCalculator.normalize(raw));
    }

    @Test
    @DisplayName("完全一致：字错率为 0")
    void identicalTextHasZeroCer() {
        assertEquals(0.0, CerCalculator.cer("同学们好，今天我们学习分数", "同学们好，今天我们学习分数"));
    }

    @Test
    @DisplayName("替换 1 个字：字错率 = 1 / 参考字数")
    void singleSubstitution() {
        // 参考 8 字，识别错 1 字 → 1/8
        assertEquals(0.125, CerCalculator.cer("一二三四五六七八", "一二三四五六七九"), 1e-9);
    }

    @Test
    @DisplayName("多识别 2 个字：按插入计入字错率")
    void insertionCountsAsError() {
        // 参考 4 字，插入 2 字 → 2/4
        assertEquals(0.5, CerCalculator.cer("今天上课", "今天我们上课"), 1e-9);
    }

    @Test
    @DisplayName("漏识 3 个字：按删除计入字错率")
    void deletionCountsAsError() {
        // 参考 7 字，漏识「们来」共 3 字 → 3/7
        assertEquals(3.0 / 7, CerCalculator.cer("今天我们来上课", "今天上课"), 1e-9);
    }

    @Test
    @DisplayName("参考文本为空：无法比对，返回 1.0（最差）")
    void emptyReferenceReturnsWorstCase() {
        assertEquals(1.0, CerCalculator.cer(null, "任意识别结果"));
        assertEquals(1.0, CerCalculator.cer("   ", "任意识别结果"));
    }

    @Test
    @DisplayName("只有标点/标记差异时不应产生字错率")
    void punctuationOnlyDifferenceIsIgnored() {
        double cer = CerCalculator.cer("[环节]导入：同学们好！", "导入 同学们好");
        assertTrue(cer == 0.0, "标点与标记差异不应计入字错率，实际：" + cer);
    }
}
