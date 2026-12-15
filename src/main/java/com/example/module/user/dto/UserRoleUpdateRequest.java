package com.example.module.user.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import lombok.Data;

/** 管理员调整用户角色请求（PUT /api/v1/users/{id}/roles，整体覆盖） */
@Data
public class UserRoleUpdateRequest {

    /** 角色码列表（STUDENT / TEACHER / ADMIN，至少一个） */
    @NotEmpty(message = "至少保留一个角色")
    private List<String> roles;
}
