package com.example.module.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * 覆盖某用户的个性化权限（PUT /api/v1/rbac/users/{userId}/permissions）
 *
 * <p>整体替换语义：请求中的列表就是该用户最终的覆盖集合；未出现在列表中的权限点恢复「继承角色」。 传空列表等价于清空全部个性化覆盖。
 */
@Data
public class UserPermissionOverrideRequest {

    /**
     * 用户级覆盖列表；同一权限点只允许出现一次。
     *
     * <p>字段必须出现：清空全部覆盖请显式传空数组 {@code []}，避免请求体缺字段时误清空。
     */
    @Valid
    @NotNull(message = "覆盖列表不能为空，清空全部覆盖请传空数组")
    @Size(max = 500, message = "单次最多提交 500 条覆盖")
    private List<Item> overrides;

    /** 单条覆盖 */
    @Data
    public static class Item {

        /** 权限点 id（sys_permission.id） */
        @NotNull(message = "权限点 id 不能为空")
        private Long permissionId;

        /** 覆盖效果：GRANT 额外授予 / DENY 单独收回 */
        @NotBlank(message = "覆盖效果不能为空")
        @Pattern(regexp = "GRANT|DENY", message = "覆盖效果只能是 GRANT 或 DENY")
        private String effect;
    }
}
