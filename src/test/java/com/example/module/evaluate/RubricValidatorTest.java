package com.example.module.evaluate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 评分标准 JSON 校验测试（任务发布与 RUBRIC 资源共用） */
class RubricValidatorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("合法 dimensions 通过校验")
    void acceptsValidRubric() throws Exception {
        JsonNode rubric =
                objectMapper.readTree(
                        """
                        {"dimensions":[
                          {"key":"content","name":"教学内容","weight":25},
                          {"key":"expression","name":"教学表达","weight":25}
                        ]}
                        """);
        assertDoesNotThrow(() -> RubricValidator.validate(rubric));
    }

    @Test
    @DisplayName("缺少 dimensions 或为空数组时拒绝")
    void rejectsEmptyDimensions() throws Exception {
        assertEquals(
                "评分标准必须包含非空的 dimensions 数组",
                assertThrows(
                                BizException.class,
                                () -> RubricValidator.validate(objectMapper.readTree("{}")))
                        .getMessage());
        assertThrows(
                BizException.class,
                () -> RubricValidator.validate(objectMapper.readTree("{\"dimensions\":[]}")));
    }

    @Test
    @DisplayName("未知维度 key 拒绝")
    void rejectsUnknownDimension() throws Exception {
        JsonNode rubric =
                objectMapper.readTree("{\"dimensions\":[{\"key\":\"unknown\",\"weight\":10}]}");
        assertThrows(BizException.class, () -> RubricValidator.validate(rubric));
    }

    @Test
    @DisplayName("权重必须大于 0")
    void rejectsNonPositiveWeight() throws Exception {
        JsonNode rubric =
                objectMapper.readTree("{\"dimensions\":[{\"key\":\"content\",\"weight\":0}]}");
        assertThrows(BizException.class, () -> RubricValidator.validate(rubric));
    }

    @Test
    @DisplayName("同一维度不得重复")
    void rejectsDuplicateDimension() throws Exception {
        JsonNode rubric =
                objectMapper.readTree(
                        """
                        {"dimensions":[
                          {"key":"content","weight":25},
                          {"key":"content","weight":25}
                        ]}
                        """);
        assertThrows(BizException.class, () -> RubricValidator.validate(rubric));
    }
}
