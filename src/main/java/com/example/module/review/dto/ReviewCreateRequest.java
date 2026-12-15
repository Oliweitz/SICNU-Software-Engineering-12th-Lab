package com.example.module.review.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.Data;

/** 教师批阅请求（同一教师对同一试讲重复提交时覆盖为最新评分） */
@Data
public class ReviewCreateRequest {

    @NotNull(message = "试讲 id 不能为空")
    private Long trialId;

    @NotNull(message = "评分不能为空")
    @DecimalMin(value = "0.0", message = "评分不能低于 0")
    @DecimalMax(value = "100.0", message = "评分不能高于 100")
    private BigDecimal score;

    @Size(max = 5000, message = "评语不能超过 5000 字")
    private String comment;

    /** 板书字迹评分（可空，0.0~100.0；技术方案 §2.5 4.5「字迹工整走教师评分」） */
    @DecimalMin(value = "0.0", message = "板书字迹评分不能低于 0")
    @DecimalMax(value = "100.0", message = "板书字迹评分不能高于 100")
    private BigDecimal boardScore;

    /** 板书字迹评语（可空） */
    @Size(max = 500, message = "板书评语不能超过 500 字")
    private String boardComment;
}
