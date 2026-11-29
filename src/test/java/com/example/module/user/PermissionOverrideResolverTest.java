package com.example.module.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.user.service.PermissionOverrideResolver;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 用户级权限覆盖计算单元测试 */
class PermissionOverrideResolverTest {

    @Test
    @DisplayName("角色基线 ∪ GRANT − DENY，DENY 优先于角色基线")
    void grantAndDenyResolve() {
        Set<Long> base = Set.of(1L, 2L, 3L);
        Map<Long, String> overrides =
                Map.of(
                        2L, PermissionOverrideResolver.DENY,
                        4L, PermissionOverrideResolver.GRANT,
                        5L, PermissionOverrideResolver.DENY);

        assertEquals(Set.of(1L, 3L, 4L), PermissionOverrideResolver.resolve(base, overrides));
    }

    @Test
    @DisplayName("没有覆盖时保持角色基线原样")
    void noOverridesKeepsBase() {
        assertEquals(Set.of(1L, 2L), PermissionOverrideResolver.resolve(Set.of(1L, 2L), Map.of()));
        assertEquals(Set.of(), PermissionOverrideResolver.resolve(null, null));
    }

    @Test
    @DisplayName("只有 GRANT 可以给无角色用户增加权限")
    void grantWithoutRole() {
        assertEquals(
                Set.of(9L),
                PermissionOverrideResolver.resolve(
                        Set.of(), Map.of(9L, PermissionOverrideResolver.GRANT)));
    }

    @Test
    @DisplayName("未知覆盖效果直接拒绝，避免脏数据静默生效")
    void invalidEffectRejected() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> PermissionOverrideResolver.resolve(Set.of(), Map.of(1L, "ALLOW")));
        assertTrue(e.getMessage().contains("未知的权限覆盖效果"));
    }
}
