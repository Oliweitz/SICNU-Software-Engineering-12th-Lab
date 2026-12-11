package com.example.module.task.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import lombok.Data;

/** 发布 / 修改试讲任务请求 */
@Data
public class TaskSaveRequest {

    @NotBlank(message = "任务标题不能为空")
    @Size(max = 100, message = "任务标题不能超过 100 字")
    private String title;

    @NotNull(message = "请选择发布班级")
    private Long clazzId;

    /**
     * 指定小组（可空）：为空表示发给全班；有值表示只发给该小组（须属于所选班级）
     *
     * <p>对应题目需求 1.3「小组训练」。
     */
    private Long groupId;

    /** 学科（字典 subject），须与班级课程一致 */
    @NotBlank(message = "学科不能为空")
    @Size(max = 20, message = "学科编码不合法")
    private String subject;

    /** 学段（字典 stage） */
    @NotBlank(message = "学段不能为空")
    @Size(max = 20, message = "学段编码不合法")
    private String stage;

    /** 教材版本（字典 textbook_version，可空） */
    @Size(max = 20, message = "教材版本编码不合法")
    private String textbookVersion;

    /** 训练模式（字典 teach_mode） */
    @NotBlank(message = "训练模式不能为空")
    @Size(max = 20, message = "训练模式编码不合法")
    private String mode;

    @NotNull(message = "规定时长不能为空")
    @Min(value = 1, message = "规定时长至少 1 分钟")
    @Max(value = 300, message = "规定时长不能超过 300 分钟")
    private Integer durationMinutes;

    /** 截止时间，可空表示不设截止 */
    private LocalDateTime deadline;

    /**
     * 评分标准：{@code {"dimensions":[{"key":"content","name":"教学内容","weight":25},...],
     * "knowledgePoints":["平均分","分数单位"]}}
     */
    @NotNull(message = "评分标准不能为空")
    private JsonNode rubric;
}
