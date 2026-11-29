-- ============================================================
-- V5__user_permission.sql —— 用户级权限覆盖增量迁移
-- 适用版本：V4 之后、未执行 V5 的库（已含 RBAC 四表与认证字段）
-- 目标版本：与 docs/init.sql 的 sys_user_permission 结构一致
--
-- 背景：
--   现有 RBAC 只能按角色授权，管理员无法只给某一个用户增加或减少权限。
--   本迁移新增「角色基线 + 用户级覆盖」模型：
--     有效权限 =（所属角色的权限并集 ∪ 用户 GRANT）− 用户 DENY
--   角色基线由 sys_role_permission 决定；GRANT / DENY 以用户 + 权限点为唯一键，
--   只影响该用户本人，不改变角色本身。参考禅道「用户-权限组-组权限」的授权思路，
--   但把「额外授予 / 单独收回」直接落到用户粒度，管理员无需为个例新建权限组。
--
-- 变更内容：
--   1. 新建 sys_user_permission 用户-权限覆盖表（GRANT / DENY）
--   2. 新增字典 user_perm_effect（GRANT 额外授予 / DENY 单独收回）
--   3. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：全部语句可重复执行（CREATE TABLE IF NOT EXISTS / INSERT IGNORE /
--         ON DUPLICATE KEY UPDATE）。不含 DROP DATABASE、不含 DROP TABLE。
-- 执行：mysql -u root -p ai_trial_platform < docs/migration/V5__user_permission.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 用户-权限覆盖表
--    与纯关系表的区别：effect 可修改，因此保留 updated_at；
--    覆盖解除即物理删除（恢复「继承角色」语义），故不设 deleted。
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user_permission (
    id            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id       BIGINT      NOT NULL COMMENT '用户 id（sys_user.id）',
    permission_id BIGINT      NOT NULL COMMENT '权限点 id（sys_permission.id）',
    effect        VARCHAR(20) NOT NULL COMMENT '覆盖效果（字典 user_perm_effect：GRANT 额外授予 / DENY 单独收回）',
    created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '授权时间',
    updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    -- 服务查询：某用户的全部覆盖 / 同一权限点只允许一条覆盖（最左前缀覆盖按 user_id 单列查询）
    UNIQUE KEY uk_user_permission (user_id, permission_id),
    -- 服务查询：某权限点被哪些用户单独授予或收回（运维排查越权）
    KEY idx_permission_id (permission_id)
) ENGINE = InnoDB COMMENT ='用户-权限覆盖表（在角色基线之上额外授予或单独收回）';

-- ------------------------------------------------------------
-- 2. 字典：覆盖效果
-- ------------------------------------------------------------
INSERT IGNORE INTO sys_dict_type (dict_type, dict_name, remark) VALUES
('user_perm_effect', '用户权限覆盖效果', '服务的列：sys_user_permission.effect（GRANT 额外授予 / DENY 单独收回）');

INSERT INTO sys_dict_item (dict_type, item_value, item_label, sort_no) VALUES
('user_perm_effect', 'GRANT', '额外授予', 1),
('user_perm_effect', 'DENY',  '单独收回', 2)
ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_no = VALUES(sort_no);

-- ------------------------------------------------------------
-- 3. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'sys_user_permission 表不存在' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user_permission')
UNION ALL
SELECT 'sys_user_permission 引用不存在的用户', COUNT(*) FROM sys_user_permission up
  LEFT JOIN sys_user u ON u.id = up.user_id
 WHERE u.id IS NULL
UNION ALL
SELECT 'sys_user_permission 引用不存在的权限点', COUNT(*) FROM sys_user_permission up
  LEFT JOIN sys_permission p ON p.id = up.permission_id
 WHERE p.id IS NULL
UNION ALL
SELECT 'effect 存在字典外取值', COUNT(*) FROM sys_user_permission
 WHERE effect NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'user_perm_effect')
UNION ALL
SELECT 'user_perm_effect 字典项数量异常（应为 2）', COUNT(*)
  FROM (SELECT COUNT(*) AS cnt FROM sys_dict_item WHERE dict_type = 'user_perm_effect'
        HAVING cnt <> 2) t;
