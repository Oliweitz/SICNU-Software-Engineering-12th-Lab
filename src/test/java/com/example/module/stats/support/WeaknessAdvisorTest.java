package com.example.module.stats.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.stats.dto.DimensionAvgVO;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 薄弱项分析（技术方案 §2.5 9.2） */
class WeaknessAdvisorTest {

    @Test
    @DisplayName("只挑低于待提高线的维度，并按分数升序、最多 3 项")
    void picksWeakDimensionsSortedAscending() {
        List<DimensionAvgVO> dimensions =
                List.of(
                        dim("content", "教学内容", 86.0),
                        dim("expression", "教学表达", 68.0),
                        dim("interaction", "课堂互动", 75.5),
                        dim("board", "板书呈现", 79.9),
                        dim("posture", "教姿教态", 95.0));

        List<WeaknessAdvisor.Weakness> weaknesses = WeaknessAdvisor.analyze(dimensions);

        assertEquals(3, weaknesses.size());
        assertEquals("expression", weaknesses.get(0).key());
        assertEquals("interaction", weaknesses.get(1).key());
        assertEquals("board", weaknesses.get(2).key());
        assertEquals(68.0, weaknesses.get(0).avgScore(), 0.01);
        assertTrue(weaknesses.get(0).reason().contains("教学表达"), weaknesses.get(0).reason());
    }

    @Test
    @DisplayName("全部达到待提高线：返回空列表（不硬凑推荐）")
    void noWeaknessWhenAllAboveThreshold() {
        List<DimensionAvgVO> dimensions =
                List.of(dim("content", "教学内容", 88.0), dim("time", "时间管理", 80.0));

        assertTrue(WeaknessAdvisor.analyze(dimensions).isEmpty());
    }

    @Test
    @DisplayName("空输入或无分数维度：安全返回空列表")
    void handlesEmptyAndNullScores() {
        assertTrue(WeaknessAdvisor.analyze(null).isEmpty());
        assertTrue(WeaknessAdvisor.analyze(List.of()).isEmpty());
        assertTrue(
                WeaknessAdvisor.analyze(
                                List.of(
                                        DimensionAvgVO.builder()
                                                .key("content")
                                                .name("教学内容")
                                                .build()))
                        .isEmpty());
    }

    @Test
    @DisplayName("未知维度也给出兜底建议，不抛异常")
    void unknownDimensionFallsBackToGenericTip() {
        List<WeaknessAdvisor.Weakness> weaknesses =
                WeaknessAdvisor.analyze(List.of(dim("unknown", "未知维度", 50.0)));

        assertEquals(1, weaknesses.size());
        assertTrue(weaknesses.get(0).reason().contains("加强练习"), weaknesses.get(0).reason());
    }

    private DimensionAvgVO dim(String key, String name, Double avg) {
        return DimensionAvgVO.builder().key(key).name(name).avgScore(avg).build();
    }
}
