package com.example.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 个人资料修改请求（UC-S01：绑定专业与年级） */
@Data
public class UserProfileUpdateRequest {

    @NotBlank(message = "真实姓名不能为空")
    @Size(max = 50, message = "真实姓名不能超过 50 字")
    private String realName;

    /** 专业字典码，可为空表示暂不绑定 */
    @Size(max = 20, message = "专业编码不合法")
    private String major;

    /** 年级字典码（入学年份），可为空 */
    @Size(max = 20, message = "年级编码不合法")
    private String grade;
}
