package com.example.module.review.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 教师批阅视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewVO {

    private Long id;
    private Long trialId;
    private Long taskId;
    private String taskTitle;
    private Long studentId;
    private String studentName;
    private Long teacherId;
    private String teacherName;
    private BigDecimal score;
    private String comment;
    private LocalDateTime createdAt;
}
