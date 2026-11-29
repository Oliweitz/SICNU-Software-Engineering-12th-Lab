package com.example.module.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 用户-权限覆盖实体（sys_user_permission 表，见 docs/init.sql 5.3 第 17 表）
 *
 * <p>在角色基线之上给单个用户额外授予（GRANT）或单独收回（DENY）权限点： 有效权限 =（所属角色的权限并集 ∪ GRANT）− DENY。
 *
 * <p>覆盖解除（恢复继承角色）即物理删除，因此无 deleted 列；effect 可在 GRANT / DENY 间修改， 保留 updated_at 记录最后调整时间。
 */
@Data
@TableName("sys_user_permission")
public class SysUserPermission {

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 id（sys_user.id） */
    private Long userId;

    /** 权限点 id（sys_permission.id） */
    private Long permissionId;

    /** 覆盖效果（字典 user_perm_effect：GRANT 额外授予 / DENY 单独收回） */
    private String effect;

    /** 授权时间（数据库默认值） */
    private LocalDateTime createdAt;

    /** 更新时间（数据库自动维护） */
    private LocalDateTime updatedAt;
}
