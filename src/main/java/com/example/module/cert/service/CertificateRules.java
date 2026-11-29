package com.example.module.cert.service;

import com.example.module.evaluate.DimensionScore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 证书达标规则（纯函数，便于单元测试） */
public final class CertificateRules {

    static final double THRESHOLD = 85.0;

    private CertificateRules() {}

    /** 返回达到阈值的证书类型 → 对应维度分 */
    public static Map<String, Double> qualifiedCertificates(List<DimensionScore> dimensions) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (dimensions == null) {
            return result;
        }
        for (DimensionScore dimension : dimensions) {
            if (dimension == null || dimension.getScore() < THRESHOLD) {
                continue;
            }
            switch (dimension.getKey()) {
                case "expression" -> result.put("EXPRESSION", dimension.getScore());
                case "interaction" -> {
                    result.put("INTERACTION", dimension.getScore());
                    result.put("CONTROL", dimension.getScore());
                }
                case "time" -> result.put("TIME", dimension.getScore());
                default -> {
                    // content / board / posture 不对应证书类型
                }
            }
        }
        return result;
    }
}
