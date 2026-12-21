package com.example.module.user.dto;

import com.example.security.DecryptField;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 密码登录请求（POST /api/v1/auth/login） */
@Data
public class LoginRequest {

    /** 登录名（学号/工号） */
    @NotBlank(message = "用户名不能为空")
    private String username;

    /**
     * 密码：前端 RSA-OAEP 密文 ENC1:...（@DecryptField 在 Bean Validation 前解密），兼容脚本/测试明文；服务端与 BCrypt
     * 哈希比对，不落库
     */
    @DecryptField
    @NotBlank(message = "密码不能为空")
    private String password;

    /** 图形验证码标识 */
    @NotBlank(message = "图形验证码不能为空")
    private String captchaId;

    /** 图形验证码 */
    @NotBlank(message = "图形验证码不能为空")
    private String captchaCode;
}
