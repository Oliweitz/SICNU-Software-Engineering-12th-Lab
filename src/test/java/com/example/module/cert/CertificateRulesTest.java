package com.example.module.cert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.cert.service.CertificateService;
import com.example.module.evaluate.Dimension;
import com.example.module.evaluate.DimensionScore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 证书达标规则测试：阈值 85，互动维度同时对应「课堂互动 / 课堂控场」两类证书 */
class CertificateRulesTest {

    private static DimensionScore score(Dimension dimension, double value) {
        return DimensionScore.builder()
                .key(dimension.getKey())
                .name(dimension.getName())
                .score(value)
                .build();
    }

    @Test
    @DisplayName("表达 / 互动 / 时间达到阈值时颁发对应证书")
    void issuesQualifiedTypes() {
        Map<String, Double> result =
                CertificateService.qualifiedCertificates(
                        List.of(
                                score(Dimension.EXPRESSION, 86),
                                score(Dimension.INTERACTION, 90),
                                score(Dimension.TIME, 85)));

        assertEquals(86.0, result.get("EXPRESSION"));
        assertEquals(90.0, result.get("INTERACTION"));
        assertEquals(90.0, result.get("CONTROL"));
        assertEquals(85.0, result.get("TIME"));
    }

    @Test
    @DisplayName("低于 85 分不颁发；内容 / 板书维度不对应证书")
    void skipsBelowThresholdAndNonCertDimensions() {
        Map<String, Double> result =
                CertificateService.qualifiedCertificates(
                        List.of(
                                score(Dimension.EXPRESSION, 84.9),
                                score(Dimension.CONTENT, 100),
                                score(Dimension.BOARD, 100)));

        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("空维度不颁发任何证书")
    void handlesEmptyDimensions() {
        assertTrue(CertificateService.qualifiedCertificates(List.of()).isEmpty());
        assertTrue(CertificateService.qualifiedCertificates(null).isEmpty());
    }
}
