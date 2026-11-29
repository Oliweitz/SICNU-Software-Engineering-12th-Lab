package com.example.common.enums;

/**
 * 用户角色（见 docs/技术方案.md 第 2.1 节）
 *
 * <p>与 {@code sys_role.role_code} 一一对应（STUDENT / TEACHER / ADMIN）。 V3 起角色不在 sys_user 表，经
 * sys_user_role 多对多授予；鉴权仍以权限码为准。
 */
public enum Role {
    STUDENT,
    TEACHER,
    ADMIN
}
