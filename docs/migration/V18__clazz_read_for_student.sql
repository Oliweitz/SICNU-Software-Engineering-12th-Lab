-- ============================================================
-- V18__clazz_read_for_student.sql —— STUDENT 补授 clazz:read
-- 适用版本：V17 之后、未执行 V18 的库
-- 目标版本：与 docs/init.sql 的 sys_role_permission 种子一致
--
-- 背景：
--   班级查询接口（GET /api/v1/clazzes、/{id}、/{id}/students）原先只要求「已登录」，
--   权限点 clazz:read（permission_id=3）实际未被任何接口使用，STUDENT 也就从未被授权。
--   V18 起三个读接口统一要求 clazz:read 或 clazz:manage，若不补授，学生将无法查看
--   自己已加入的班级，故本迁移把 (STUDENT, clazz:read) 补进角色授权。
--
-- 变更内容：
--   1. sys_role_permission 增加 STUDENT → clazz:read 一行（角色授权从 38 行变为 39 行）
--   2. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：INSERT ... SELECT ... WHERE NOT EXISTS，可重复执行；
--         不含 DROP TABLE、不改动其它权限点与用户授权。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V18__clazz_read_for_student.sql
--
-- 回滚：
--   DELETE rp FROM sys_role_permission rp
--     JOIN sys_role r ON r.id = rp.role_id
--     JOIN sys_permission p ON p.id = rp.permission_id
--    WHERE r.role_code = 'STUDENT' AND p.perm_code = 'clazz:read';
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 补授：STUDENT 持有 clazz:read
--    按角色码 / 权限码而非固定 id 关联，兼容重建过程中 id 变动的库
-- ------------------------------------------------------------
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
  FROM sys_role r
  JOIN sys_permission p ON p.perm_code = 'clazz:read'
 WHERE r.role_code = 'STUDENT'
   AND NOT EXISTS (
       SELECT 1 FROM sys_role_permission rp
        WHERE rp.role_id = r.id AND rp.permission_id = p.id);

-- ------------------------------------------------------------
-- 2. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'STUDENT 缺少 clazz:read 授权' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM sys_role_permission rp
       JOIN sys_role r ON r.id = rp.role_id
       JOIN sys_permission p ON p.id = rp.permission_id
      WHERE r.role_code = 'STUDENT' AND p.perm_code = 'clazz:read')
UNION ALL
SELECT '角色授权总数与种子不一致（应为 39 行）', COUNT(*)
  FROM (SELECT COUNT(*) AS cnt FROM sys_role_permission
         HAVING cnt <> 39) t;
