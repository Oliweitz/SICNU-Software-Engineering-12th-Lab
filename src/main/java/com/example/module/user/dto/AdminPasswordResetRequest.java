package com.example.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 管理员重置密码请求（PUT /api/v1/users/{id}/password） */
@Data
public class AdminPasswordResetRequest {

    /** 新密码（须满足密码强度策略，重置后旧令牌立即失效） */
    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度须为 6-32 位")
    private String newPassword;
}
