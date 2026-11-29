package com.example.module.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 模拟统一身份认证账号实体（mock_sso_account 表，仅开发/演示）
 *
 * <p>与本地 sys_user 完全独立：账号密码只用于模拟 IdP 登录， 登录成功后通过 sys_user_identity 绑定到本地用户，再由本地 RBAC 授权。 生产环境使用真实
 * CAS/OIDC，本表不参与认证。
 */
@Data
@TableName("mock_sso_account")
public class MockSsoAccount {

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模拟学校账号（学号 / 工号） */
    private String externalId;

    /** 模拟学校账号密码（BCrypt 加密，仅演示用） */
    private String password;

    /** 模拟学校身份显示名 */
    private String displayName;

    /** 是否启用：0 停用 / 1 启用 */
    private Integer enabled;

    /** 创建时间（数据库默认值） */
    private LocalDateTime createdAt;

    /** 更新时间（数据库自动维护） */
    private LocalDateTime updatedAt;
}
