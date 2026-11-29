package com.example.module.task.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 试讲任务视图 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskVO {

    private Long id;
    private String title;
    private Long clazzId;
    private String clazzName;
    private String subject;
    private String stage;
    private String textbookVersion;
    private String mode;
    private Integer durationMinutes;
    private LocalDateTime deadline;
    private JsonNode rubric;
    private String status;
    private Long createdBy;
    private String creatorName;
    private LocalDateTime createdAt;

    /** 当前学生在该任务下的试讲 id（未提交为空） */
    private Long myTrialId;

    /** 该任务的试讲数量（教师 / 管理员视角） */
    private Long trialCount;
}
