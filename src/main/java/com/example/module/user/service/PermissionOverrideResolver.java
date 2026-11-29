package com.example.module.user.service;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 用户级权限覆盖计算（纯函数，便于单元测试）
 *
 * <p>有效权限 =（角色基线权限并集 ∪ GRANT）− DENY。DENY 优先级最高， 即使用户同时通过某个角色持有该权限，也会被单独收回。
 */
public final class PermissionOverrideResolver {

    /** 额外授予：角色基线没有、但单独给该用户增加 */
    public static final String GRANT = "GRANT";

    /** 单独收回：角色基线有、但单独从该用户身上移除 */
    public static final String DENY = "DENY";

    private PermissionOverrideResolver() {}

    /** 覆盖效果是否合法（与字典 user_perm_effect 的两个取值一致） */
    public static boolean isValidEffect(String effect) {
        return GRANT.equals(effect) || DENY.equals(effect);
    }

    /**
     * 计算用户的有效权限点 id 集合
     *
     * @param basePermissionIds 角色基线权限点 id（可为 null / 空）
     * @param overrides 用户级覆盖（permissionId → GRANT / DENY，可为 null / 空）
     * @return 新的可变集合，调用方可继续修改
     */
    public static Set<Long> resolve(
            Collection<Long> basePermissionIds, Map<Long, String> overrides) {
        Set<Long> effective =
                basePermissionIds == null ? new HashSet<>() : new HashSet<>(basePermissionIds);
        if (overrides == null || overrides.isEmpty()) {
            return effective;
        }
        overrides.forEach(
                (permissionId, effect) -> {
                    if (!isValidEffect(effect)) {
                        throw new IllegalArgumentException("未知的权限覆盖效果: " + effect);
                    }
                    if (GRANT.equals(effect)) {
                        effective.add(permissionId);
                    } else {
                        effective.remove(permissionId);
                    }
                });
        return effective;
    }
}
