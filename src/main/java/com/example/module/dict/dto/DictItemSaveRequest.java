package com.example.module.dict.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 字典项新建 / 修改请求（POST|PUT /api/v1/dicts/{dictType}/items） */
@Data
public class DictItemSaveRequest {

    /** 字典码（业务表实际存储值；修改接口忽略该字段） */
    @NotBlank(message = "字典码不能为空")
    @Size(max = 20, message = "字典码不能超过 20 个字符")
    private String itemValue;

    /** 中文标签 */
    @NotBlank(message = "字典标签不能为空")
    @Size(max = 50, message = "字典标签不能超过 50 个字符")
    private String itemLabel;

    /** 排序号，为空按 0 处理 */
    private Integer sortNo;

    /** 启用状态：1 启用 / 0 停用，为空按 1 处理 */
    private Integer enabled;
}
