package com.example.module.resource.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 教学资源新建 / 修改请求 */
@Data
public class ResourceSaveRequest {

    /** 资源类型（字典 resource_type：LESSON_PLAN / BOARD / EXAMPLE / RUBRIC） */
    @NotBlank(message = "资源类型不能为空")
    @Size(max = 20, message = "资源类型编码不合法")
    private String type;

    /** 学科（字典 subject） */
    @NotBlank(message = "学科不能为空")
    @Size(max = 20, message = "学科编码不合法")
    private String subject;

    @NotBlank(message = "资源标题不能为空")
    @Size(max = 100, message = "资源标题不能超过 100 字")
    private String title;

    /** 文本内容；RUBRIC 类型必须是合法 JSON */
    private String content;

    @Size(max = 255, message = "附件路径不能超过 255 字")
    private String filePath;
}
