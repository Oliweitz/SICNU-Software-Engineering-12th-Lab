package com.example.module.dict.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 字典类型新建 / 修改请求（POST /api/v1/dicts、PUT /api/v1/dicts/{dictType}） */
@Data
public class DictTypeSaveRequest {

    /** 字典类型编码（小写字母开头，仅小写字母、数字与下划线） */
    @NotBlank(message = "字典类型编码不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9_]{1,49}$", message = "字典类型编码须以小写字母开头，仅含小写字母、数字与下划线，长度 2-50")
    private String dictType;

    /** 字典名称 */
    @NotBlank(message = "字典名称不能为空")
    @Size(max = 50, message = "字典名称不能超过 50 个字符")
    private String dictName;

    /** 用途说明 */
    @Size(max = 200, message = "备注不能超过 200 个字符")
    private String remark;
}
