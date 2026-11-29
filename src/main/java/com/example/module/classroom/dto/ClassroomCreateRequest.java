package com.example.module.classroom.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 创建虚拟课堂会话请求 */
@Data
public class ClassroomCreateRequest {

    @NotNull(message = "请选择试讲")
    private Long trialId;

    @Min(value = 1, message = "虚拟学生人数至少 1 人")
    @Max(value = 100, message = "虚拟学生人数不能超过 100 人")
    private Integer studentCount = 30;

    /** 课堂模式（字典 teach_mode，默认 FREE） */
    @NotBlank(message = "课堂模式不能为空")
    @Size(max = 20, message = "课堂模式编码不合法")
    private String mode = "FREE";
}
