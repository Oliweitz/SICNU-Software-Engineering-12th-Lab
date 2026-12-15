package com.example.module.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.constants.IdentityProviders;
import com.example.common.constants.PermissionCodes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * RBAC 种子与代码常量一致性测试
 *
 * <p>docs/init.sql 是权限数据的唯一权威源：本测试直接解析脚本，确保「脚本有、代码也有」， 避免权限码在 SQL 与 Java 之间漂移。
 */
class RbacSeedConsistencyTest {

    private static final Path INIT_SQL = Path.of("docs", "init.sql");

    private static String readInitSql() throws IOException {
        return Files.readString(INIT_SQL, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("权限点种子与 PermissionCodes 常量一一对应")
    void permissionSeedsMatchConstants() throws IOException {
        String sql = readInitSql();
        Matcher matcher = Pattern.compile("\\((\\d+),\\s*'([a-z]+:[a-z]+)',").matcher(sql);
        Set<String> seeded = new HashSet<>();
        while (matcher.find()) {
            seeded.add(matcher.group(2));
        }

        assertEquals(PermissionCodes.ALL, seeded, "权限码在 init.sql 与 PermissionCodes 之间不一致");
    }

    @Test
    @DisplayName("角色-权限授权数量：STUDENT 8 / TEACHER 10 / ADMIN 21（合计 39）")
    void rolePermissionCounts() throws IOException {
        String sql = readInitSql();
        int start = sql.indexOf("INSERT INTO sys_role_permission");
        assertTrue(start > 0, "init.sql 缺少 sys_role_permission 种子");
        String block = sql.substring(start, sql.indexOf(';', start));

        Map<String, Integer> counts = new LinkedHashMap<>();
        Matcher matcher = Pattern.compile("\\((\\d+),\\s*(\\d+)\\)").matcher(block);
        while (matcher.find()) {
            counts.merge(matcher.group(1), 1, Integer::sum);
        }

        assertEquals(8, counts.getOrDefault("1", 0), "STUDENT 权限数应为 8（含 clazz:read）");
        assertEquals(10, counts.getOrDefault("2", 0), "TEACHER 权限数应为 10");
        assertEquals(21, counts.getOrDefault("3", 0), "ADMIN 应持有全部 21 个权限点");
        assertEquals(
                39,
                counts.values().stream().mapToInt(Integer::intValue).sum(),
                "角色授权总数应为 39（8 + 10 + 21）");
    }

    @Test
    @DisplayName("sys_user 不再持有 role 列，字典 user_role 已移除")
    void legacyRoleColumnRemoved() throws IOException {
        String sql = readInitSql();

        int tableStart = sql.indexOf("CREATE TABLE sys_user (");
        assertTrue(tableStart > 0, "init.sql 缺少 sys_user 建表语句");
        String table = sql.substring(tableStart, sql.indexOf("ENGINE = InnoDB", tableStart));

        assertFalse(table.contains("\n    role "), "sys_user 仍保留 role 列");
        assertFalse(sql.contains("('user_role'"), "字典 user_role 仍在种子数据中");
        assertTrue(sql.contains("('perm_type'"), "缺少 perm_type 字典类型种子");
    }

    @Test
    @DisplayName("用户级权限覆盖表与 user_perm_effect 字典已登记")
    void userPermissionOverrideSeeded() throws IOException {
        String sql = readInitSql();

        int tableStart = sql.indexOf("CREATE TABLE sys_user_permission (");
        assertTrue(tableStart > 0, "init.sql 缺少 sys_user_permission 建表语句");
        String table = sql.substring(tableStart, sql.indexOf("ENGINE = InnoDB", tableStart));

        assertTrue(table.contains("uk_user_permission (user_id, permission_id)"), "缺少用户+权限点唯一键");
        assertTrue(table.contains("idx_permission_id (permission_id)"), "缺少权限点反查索引");
        assertTrue(table.contains("effect        VARCHAR(20) NOT NULL"), "effect 列定义缺失");

        assertTrue(sql.contains("('user_perm_effect', '用户权限覆盖效果'"), "缺少 user_perm_effect 字典类型");
        assertTrue(sql.contains("('user_perm_effect', 'GRANT',"), "缺少 GRANT 字典项");
        assertTrue(sql.contains("('user_perm_effect', 'DENY',"), "缺少 DENY 字典项");
    }

    @Test
    @DisplayName("模拟 IdP 账号表、外部身份绑定表与 identity_provider 字典已登记")
    void mockSsoSeeded() throws IOException {
        String sql = readInitSql();

        assertTrue(sql.contains("CREATE TABLE mock_sso_account ("), "缺少 mock_sso_account 建表语句");
        assertTrue(sql.contains("CREATE TABLE sys_user_identity ("), "缺少 sys_user_identity 建表语句");
        assertTrue(
                sql.contains("uk_provider_external (provider, external_id)"),
                "sys_user_identity 缺少 provider+external_id 唯一键");
        assertTrue(
                sql.contains("uk_external_id (external_id)"),
                "mock_sso_account 缺少 external_id 唯一键");

        assertTrue(sql.contains("('identity_provider', '身份提供方'"), "缺少 identity_provider 字典类型");
        for (String provider : IdentityProviders.ALL) {
            assertTrue(
                    sql.contains("('identity_provider', '" + provider + "'"),
                    "缺少 " + provider + " 字典项");
        }
        assertEquals(
                Set.of("CAS_MOCK", "CAS_REAL", "OIDC"),
                IdentityProviders.ALL,
                "IdentityProviders 常量与字典取值不一致");

        assertTrue(
                Files.exists(Path.of("docs", "migration", "V6__mock_sso.sql")),
                "缺少 V6__mock_sso.sql 增量迁移脚本");
    }

    @Test
    @DisplayName("系统日志表、三本日志字典与 log:read 权限已登记")
    void systemLogSeeded() throws IOException {
        String sql = readInitSql();

        assertTrue(sql.contains("CREATE TABLE sys_log ("), "缺少 sys_log 建表语句");
        assertTrue(sql.contains("idx_created (created_at)"), "sys_log 缺少时间索引");
        assertTrue(sql.contains("idx_type_level (log_type, log_level)"), "sys_log 缺少类型+级别索引");
        assertTrue(sql.contains("instance_id   VARCHAR(100)"), "sys_log 缺少 instance_id 列");
        assertTrue(sql.contains("PRIMARY KEY (id, created_at)"), "sys_log 主键必须包含分区键 created_at");
        assertTrue(
                sql.contains("PARTITION BY RANGE COLUMNS (created_at)"),
                "sys_log 缺少按 created_at 的月度分区定义");
        assertTrue(sql.contains("PARTITION p_max"), "sys_log 缺少 p_max 兜底分区");

        assertTrue(sql.contains("('log_type',         '日志类型'"), "缺少 log_type 字典类型");
        assertTrue(sql.contains("('log_level',        '日志级别'"), "缺少 log_level 字典类型");
        assertTrue(sql.contains("('log_module',       '日志模块'"), "缺少 log_module 字典类型");
        assertTrue(sql.contains("('log_type',         'EXCEPTION'"), "缺少 EXCEPTION 日志类型");
        assertTrue(sql.contains("('log_level',        'ERROR'"), "缺少 ERROR 日志级别");

        assertTrue(sql.contains("'log:read'"), "缺少 log:read 权限点");
        assertTrue(sql.contains("'log:export'"), "缺少 log:export 导出权限点");
        assertTrue(
                PermissionCodes.ALL.contains(PermissionCodes.LOG_READ),
                "PermissionCodes 缺少 LOG_READ");
        assertTrue(
                PermissionCodes.ALL.contains(PermissionCodes.LOG_EXPORT),
                "PermissionCodes 缺少 LOG_EXPORT");
        assertTrue(
                Files.exists(Path.of("docs", "migration", "V7__log.sql")), "缺少 V7__log.sql 增量迁移脚本");
        assertTrue(
                Files.exists(Path.of("docs", "migration", "V9__log_ops.sql")),
                "缺少 V9__log_ops.sql 增量迁移脚本");
    }

    @Test
    @DisplayName("虚拟课堂两表、student_behavior 字典与 V8 迁移已登记")
    void classroomSeeded() throws IOException {
        String sql = readInitSql();

        assertTrue(sql.contains("CREATE TABLE classroom_session ("), "缺少 classroom_session 建表语句");
        assertTrue(
                sql.contains("CREATE TABLE student_behavior_event ("),
                "缺少 student_behavior_event 建表语句");
        assertTrue(sql.contains("idx_session_occurred (session_id, occurred_at)"), "缺少会话+时间索引");
        assertTrue(sql.contains("('student_behavior', '虚拟学生行为'"), "缺少 student_behavior 字典类型");
        for (String behavior : List.of("FOCUS", "DISTRACT", "RAISE_HAND", "ASK", "WHISPER")) {
            assertTrue(
                    sql.contains("('student_behavior', '" + behavior + "'"), "缺少行为字典项：" + behavior);
        }
        assertTrue(
                Files.exists(Path.of("docs", "migration", "V8__classroom.sql")),
                "缺少 V8__classroom.sql 增量迁移脚本");
    }
}
