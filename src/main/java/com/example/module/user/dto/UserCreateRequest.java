package com.example.module.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 管理员新建用户请求（POST /api/v1/users） */
@Data
public class UserCreateRequest {

    /** 登录名（学号/工号） */
    @NotBlank(message = "登录名不能为空")
    @Pattern(regexp = "^[A-Za-z0-9_]{4,50}$", message = "登录名只能包含字母、数字、下划线，长度 4-50")
    private String username;

    /** 真实姓名 */
    @NotBlank(message = "真实姓名不能为空")
    @Size(max = 50, message = "真实姓名不能超过 50 个字符")
    private String realName;

    /** 初始密码 */
    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度须为 6-32 位")
    private String password;

    /** 专业（字典 major 的字典码，选填） */
    @Size(max = 20, message = "专业编码不能超过 20 个字符")
    private String major;

    /** 年级（字典 grade 的字典码，选填） */
    @Size(max = 20, message = "年级编码不能超过 20 个字符")
    private String grade;

    /** 手机号（选填；为空表示未绑定） */
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "请输入正确的手机号")
    private String phone;

    /** 邮箱（选填；为空表示未绑定） */
    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱不能超过 100 个字符")
    private String email;

    /** 角色码列表（选填，为空默认 STUDENT） */
    private List<String> roles;
}
