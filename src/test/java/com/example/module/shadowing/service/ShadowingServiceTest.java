package com.example.module.shadowing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 跟读训练评分辅助逻辑（纯函数，不依赖 ASR / 数据库） */
class ShadowingServiceTest {

    @Test
    @DisplayName("语速分：120~280 字/分钟满分，偏慢 / 偏快按差值扣分，无时长返回空")
    void fluencyScore() {
        assertNull(ShadowingService.fluencyScore(0, 0));
        assertNull(ShadowingService.fluencyScore(160, 0));
        assertEquals(100.0, ShadowingService.fluencyScore(120, 10));
        assertEquals(100.0, ShadowingService.fluencyScore(200, 10));
        assertEquals(100.0, ShadowingService.fluencyScore(280, 10));
        assertEquals(87.5, ShadowingService.fluencyScore(70, 10));
        assertEquals(70.0, ShadowingService.fluencyScore(400, 10));
        assertEquals(70.0, ShadowingService.fluencyScore(0.1, 10));
    }

    @Test
    @DisplayName("综合分：按有效项权重归一化（普通话 50 / 语调 20 / 音量 15 / 语速 15）")
    void weightedTotal() {
        assertEquals(86.5, ShadowingService.weightedTotal(90, 70.0, 80.0, 100.0));
        assertEquals(82.0, ShadowingService.weightedTotal(82, null, null, null));
        assertEquals(90.0, ShadowingService.weightedTotal(90, null, null, 90.0));
        assertEquals(
                82.3, ShadowingService.weightedTotal(80, 90.0, null, null), "仅音量有效时按 50:15 归一");
    }

    @Test
    @DisplayName("有效字数：仅统计汉字、字母与数字")
    void countChars() {
        assertEquals(0, ShadowingService.countChars(null));
        assertEquals(0, ShadowingService.countChars("，。！？ "));
        assertEquals(12, ShadowingService.countChars("同学们，好！Hello 123"));
    }
}
