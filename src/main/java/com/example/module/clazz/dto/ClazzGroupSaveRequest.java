package com.example.module.clazz.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新建 / 重命名小组请求 */
@Data
public class ClazzGroupSaveRequest {

    @NotBlank(message = "小组名称不能为空")
    @Size(max = 50, message = "小组名称最多 50 个字符")
    private String name;
}
