package com.example.module.resource.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 题库题目视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionBankVO {

    private Long id;
    private String subject;
    private String stage;
    private String type;
    private String content;
    private String answerHint;
    private LocalDateTime createdAt;
}
