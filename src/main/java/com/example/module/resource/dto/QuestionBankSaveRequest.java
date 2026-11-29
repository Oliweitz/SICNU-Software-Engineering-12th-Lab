package com.example.module.resource.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 题库题目新建 / 修改请求 */
@Data
public class QuestionBankSaveRequest {

    @NotBlank(message = "学科不能为空")
    @Size(max = 20, message = "学科编码不合法")
    private String subject;

    @NotBlank(message = "学段不能为空")
    @Size(max = 20, message = "学段编码不合法")
    private String stage;

    /** 题目类型（字典 question_type：TRIAL / STRUCTURED / REAL） */
    @NotBlank(message = "题目类型不能为空")
    @Size(max = 20, message = "题目类型编码不合法")
    private String type;

    @NotBlank(message = "题目内容不能为空")
    private String content;

    private String answerHint;
}
