package com.example.module.user.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 某用户的完整权限视图（GET /api/v1/rbac/users/{userId}/permissions）
 *
 * <p>管理员授权面板的数据源：逐权限点展示角色基线、用户覆盖与最终生效结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPermissionDetailVO {

    /** 用户 id */
    private Long userId;

    /** 登录名（学号 / 工号） */
    private String username;

    /** 真实姓名 */
    private String realName;

    /** 角色码列表 */
    private List<String> roles;

    /** 角色基线权限数量 */
    private int rolePermissionCount;

    /** 当前有效权限数量 */
    private int permissionCount;

    /** 额外授予数量 */
    private int grantCount;

    /** 单独收回数量 */
    private int denyCount;

    /** 全部权限点（按 sortNo 升序） */
    private List<UserPermissionItemVO> permissions;
}
