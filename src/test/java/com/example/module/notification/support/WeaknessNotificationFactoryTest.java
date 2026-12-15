package com.example.module.notification.support;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 薄弱项通知内容生成单元测试 */
class WeaknessNotificationFactoryTest {

    @Test
    @DisplayName("存在低于 80 分的维度：生成含薄弱项与建议的通知")
    void buildsDraftForWeakDimensions() {
        WeaknessNotificationFactory.Draft draft =
                WeaknessNotificationFactory.fromTrial(
                        9L,
                        List.of(
                                score(Dimension.CONTENT, 72.5),
                                score(Dimension.EXPRESSION, 91.0),
                                score(Dimension.BOARD, 55.0)));

        assertTrue(draft != null);
        assertTrue(draft.content().contains("教学内容"));
        assertTrue(draft.content().contains("板书呈现"));
        assertTrue(draft.content().contains("2 项"));
        assertTrue(draft.content().contains("建议"));
        assertTrue(draft.bizKey().equals("trial:9:weakness"));
        assertTrue(draft.link().startsWith("/"));
    }

    @Test
    @DisplayName("全部达标：不生成通知")
    void skipsWhenAllDimensionsPass() {
        assertNull(
                WeaknessNotificationFactory.fromTrial(
                        9L, List.of(score(Dimension.CONTENT, 88.0), score(Dimension.BOARD, 80.0))));
        assertNull(WeaknessNotificationFactory.fromTrial(9L, List.of()));
        assertNull(WeaknessNotificationFactory.fromTrial(9L, null));
    }

    private DimensionScore score(Dimension dimension, double value) {
        return DimensionScore.builder()
                .key(dimension.getKey())
                .name(dimension.getName())
                .score(value)
                .weight(10)
                .build();
    }
}
