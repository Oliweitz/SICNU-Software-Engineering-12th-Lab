package com.example.module.user.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条权限点的授权明细（GET /api/v1/rbac/users/{userId}/permissions）
 *
 * <p>同时给出角色基线、用户覆盖与最终结果，前端据此渲染「继承 / 额外授予 / 单独收回」三态。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPermissionItemVO {

    /** 权限点 id */
    private Long id;

    /** 权限码（模块:动作） */
    private String permCode;

    /** 权限名称 */
    private String permName;

    /** 所属模块 */
    private String module;

    /** 权限类型（字典 perm_type：API / MENU） */
    private String permType;

    /** 排序号 */
    private Integer sortNo;

    /** 角色基线是否已授予（所属角色的并集） */
    private boolean roleGranted;

    /** 用户级覆盖：GRANT / DENY；null 表示继承角色（显式输出 null，避免全局 non_null 省略字段） */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private String effect;

    /** 最终是否生效（角色基线 ∪ GRANT − DENY） */
    private boolean effective;
}
