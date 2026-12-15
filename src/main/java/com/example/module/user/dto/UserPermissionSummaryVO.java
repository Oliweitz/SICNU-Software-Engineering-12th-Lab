package com.example.module.user.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理员用户列表中的授权摘要（GET /api/v1/rbac/users）
 *
 * <p>用于左侧用户列表一眼看出该用户的角色、有效权限数量与个性化覆盖数量。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPermissionSummaryVO {

    /** 用户 id */
    private Long userId;

    /** 登录名（学号 / 工号） */
    private String username;

    /** 真实姓名 */
    private String realName;

    /** 角色码列表 */
    private List<String> roles;

    /** 角色基线权限数量（角色并集，不含用户覆盖） */
    private int rolePermissionCount;

    /** 当前有效权限数量（角色基线 ∪ GRANT − DENY） */
    private int permissionCount;

    /** 额外授予数量 */
    private int grantCount;

    /** 单独收回数量 */
    private int denyCount;

    /** 是否已逻辑删除（仅 includeDeleted=true 的列表可能出现 true） */
    private Boolean deleted;
}
