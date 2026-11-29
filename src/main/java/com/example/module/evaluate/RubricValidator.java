package com.example.module.evaluate;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Set;

/**
 * 评分标准（rubric）JSON 校验
 *
 * <p>任务发布与评分细则模板资源共用同一套规则：必须包含非空 {@code dimensions} 数组， 每个维度 key 必须是 {@link Dimension} 的合法
 * key、weight &gt; 0，且维度不得重复。 把校验收口在这里，避免 task / resource 两个模块各写一份而规则漂移。
 */
public final class RubricValidator {

    private RubricValidator() {}

    /** 校验 rubric，不通过时抛出 {@link BizException}（BAD_REQUEST） */
    public static void validate(JsonNode rubric) {
        if (rubric == null || !rubric.isObject()) {
            throw new BizException(ResultCode.BAD_REQUEST, "评分标准必须是 JSON 对象");
        }
        JsonNode dimensions = rubric.get("dimensions");
        if (dimensions == null || !dimensions.isArray() || dimensions.isEmpty()) {
            throw new BizException(ResultCode.BAD_REQUEST, "评分标准必须包含非空的 dimensions 数组");
        }
        Set<String> keys = new HashSet<>();
        for (JsonNode dimension : dimensions) {
            String key = dimension.path("key").asText(null);
            int weight = dimension.path("weight").asInt(0);
            if (key == null || Dimension.fromKey(key).isEmpty()) {
                throw new BizException(ResultCode.BAD_REQUEST, "评分维度不合法：" + key);
            }
            if (weight <= 0) {
                throw new BizException(ResultCode.BAD_REQUEST, "评分维度权重必须大于 0：" + key);
            }
            if (!keys.add(key)) {
                throw new BizException(ResultCode.BAD_REQUEST, "评分维度重复：" + key);
            }
        }
    }
}
