package com.example.module.notice.support;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import com.example.module.notice.support.WeaknessNoticeBuilder.Draft;
import com.example.module.stats.support.WeaknessAdvisor;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 薄弱项推送文案：阈值、条数上限与话术复用（纯计算，不依赖 Spring） */
class WeaknessNoticeBuilderTest {

    private static DimensionScore score(Dimension dimension, double value) {
        return DimensionScore.builder()
                .key(dimension.getKey())
                .name(dimension.getName())
                .score(value)
                .build();
    }

    @Test
    @DisplayName("全部维度达标：不推送，避免打扰学生")
    void noPushWhenAllGood() {
        List<DimensionScore> dimensions =
                List.of(score(Dimension.CONTENT, 92), score(Dimension.EXPRESSION, 85));

        assertTrue(WeaknessNoticeBuilder.build(dimensions, "分数的初步认识").isEmpty());
    }

    @Test
    @DisplayName("存在薄弱维度：按分数升序取前 3 个，正文含维度分与训练建议")
    void pushWeaknessWithTips() {
        List<DimensionScore> dimensions =
                List.of(
                        score(Dimension.CONTENT, 88),
                        score(Dimension.BOARD, 61.5),
                        score(Dimension.EXPRESSION, 72),
                        score(Dimension.POSTURE, 78),
                        score(Dimension.INTERACTION, 55));

        Draft draft = WeaknessNoticeBuilder.build(dimensions, "分数的初步认识").orElseThrow();

        assertTrue(draft.title().contains("分数的初步认识"));
        assertTrue(draft.content().contains("3 个维度"));
        assertTrue(draft.content().contains("「课堂互动」"));
        assertTrue(draft.content().contains("55.0 分"));
        // 升序前三：互动 55 → 板书 61.5 → 表达 72，教姿教态 78 被上限截断
        assertFalse(draft.content().contains("「教姿教态」"));
        assertTrue(draft.content().contains(WeaknessAdvisor.tipOf(Dimension.INTERACTION.getKey())));
        assertTrue(draft.content().contains("推荐题库"));
    }

    @Test
    @DisplayName("没有维度分：不推送（空报告不产生通知）")
    void noPushWhenNoDimensions() {
        assertTrue(WeaknessNoticeBuilder.build(List.of(), "分数的初步认识").isEmpty());
        assertTrue(WeaknessNoticeBuilder.build(null, "分数的初步认识").isEmpty());
    }

    @Test
    @DisplayName("任务标题为空：标题退化为「本次试讲」")
    void titleFallback() {
        Draft draft =
                WeaknessNoticeBuilder.build(List.of(score(Dimension.TIME, 60)), " ").orElseThrow();

        assertTrue(draft.title().contains("本次试讲"));
        assertTrue(draft.content().contains("「时间管理」"));
    }
}
