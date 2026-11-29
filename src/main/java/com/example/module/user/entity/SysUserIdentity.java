package com.example.module.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 用户-外部身份绑定实体（sys_user_identity 表）
 *
 * <p>把 CAS 学号/工号、OIDC sub 等外部身份映射到本地 sys_user。 统一身份认证只确认身份，本地 RBAC 仍按绑定后的用户加载权限。 解绑即物理删除，所以无
 * deleted 列。
 */
@Data
@TableName("sys_user_identity")
public class SysUserIdentity {

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 本地用户 id（sys_user.id） */
    private Long userId;

    /** 身份提供方（字典 identity_provider：CAS_MOCK / CAS_REAL / OIDC） */
    private String provider;

    /** 外部身份唯一标识（CAS 学号/工号、OIDC sub） */
    private String externalId;

    /** 绑定时间（数据库默认值） */
    private LocalDateTime createdAt;

    /** 更新时间（数据库自动维护） */
    private LocalDateTime updatedAt;
}
