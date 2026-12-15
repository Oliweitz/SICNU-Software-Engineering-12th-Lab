package com.example.module.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 管理员修改用户资料请求（PUT /api/v1/users/{id}；登录名不可修改） */
@Data
public class UserAdminUpdateRequest {

    /** 真实姓名 */
    @NotBlank(message = "真实姓名不能为空")
    @Size(max = 50, message = "真实姓名不能超过 50 个字符")
    private String realName;

    /** 专业（字典 major 的字典码，选填） */
    @Size(max = 20, message = "专业编码不能超过 20 个字符")
    private String major;

    /** 年级（字典 grade 的字典码，选填） */
    @Size(max = 20, message = "年级编码不能超过 20 个字符")
    private String grade;

    /** 手机号（选填；为空表示解绑） */
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "请输入正确的手机号")
    private String phone;

    /** 邮箱（选填；为空表示解绑） */
    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱不能超过 100 个字符")
    private String email;
}
