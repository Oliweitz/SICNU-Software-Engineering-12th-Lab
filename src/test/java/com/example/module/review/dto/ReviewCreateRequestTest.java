package com.example.module.review.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 批阅请求校验：板书字迹评分可留空，填了就必须落在 0~100 */
class ReviewCreateRequestTest {

    private static ValidatorFactory factory;

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private ReviewCreateRequest validRequest() {
        ReviewCreateRequest request = new ReviewCreateRequest();
        request.setTrialId(1L);
        request.setScore(new BigDecimal("86.5"));
        request.setComment("讲解条理清晰，建议增加提问互动。");
        return request;
    }

    @Test
    @DisplayName("板书字迹评分可留空：不填不产生校验错误")
    void boardScoreIsOptional() {
        ReviewCreateRequest request = validRequest();

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    @DisplayName("板书字迹评分超出 0~100：校验失败")
    void boardScoreOutOfRange() {
        ReviewCreateRequest tooHigh = validRequest();
        tooHigh.setBoardScore(new BigDecimal("101"));
        assertEquals(1, validator.validate(tooHigh).size());

        ReviewCreateRequest tooLow = validRequest();
        tooLow.setBoardScore(new BigDecimal("-0.5"));
        assertEquals(1, validator.validate(tooLow).size());
    }

    @Test
    @DisplayName("板书评语超过 500 字：校验失败")
    void boardCommentTooLong() {
        ReviewCreateRequest request = validRequest();
        request.setBoardScore(new BigDecimal("90"));
        request.setBoardComment("板书".repeat(251));

        assertEquals(1, validator.validate(request).size());
    }
}
