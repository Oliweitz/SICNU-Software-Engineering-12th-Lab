package com.example.module.clazz.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新建 / 修改班级请求 */
@Data
public class ClazzSaveRequest {

    @NotBlank(message = "班级名称不能为空")
    @Size(max = 50, message = "班级名称不能超过 50 字")
    private String name;

    /** 课程（字典 subject 字典码） */
    @NotBlank(message = "课程不能为空")
    @Size(max = 20, message = "课程编码不合法")
    private String course;

    /** 带班教师 id，仅管理员创建 / 修改时可指定；教师本人操作时忽略 */
    private Long teacherId;
}
