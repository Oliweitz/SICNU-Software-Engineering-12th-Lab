-- ============================================================
-- V6__mock_sso.sql —— 模拟统一身份认证（独立 IdP）增量迁移
-- 适用版本：V5 之后、未执行 V6 的库
-- 目标版本：与 docs/init.sql 的两张新表、identity_provider 字典一致
--
-- 背景：
--   原 mock 模式直接用本地 sys_user 的账号密码模拟学校 CAS，演示时与
--   「账号密码登录」完全一样，看不出统一身份认证的独立性。
--   本迁移引入：
--     1. mock_sso_account：独立的模拟学校账号（仅开发/演示，BCrypt 存储）；
--     2. sys_user_identity：外部身份与本地用户的绑定表，CAS 返回的学号/工号
--        经此表解析为本地账号，再加载本地 RBAC 权限。
--   统一步骤：模拟 IdP 页面登录 → 模拟 IdP 会话 Cookie → CAS ticket
--             → 本地一次性票据 → 本地 JWT。
--
-- 变更内容：
--   1. 新建 mock_sso_account（模拟 IdP 账号）
--   2. 新建 sys_user_identity（外部身份绑定）
--   3. 新增字典 identity_provider（CAS_MOCK / CAS_REAL / OIDC）
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：全部语句可重复执行（CREATE TABLE IF NOT EXISTS / INSERT IGNORE /
--         ON DUPLICATE KEY UPDATE）。不含 DROP DATABASE、不含 DROP TABLE。
-- 执行：mysql -u root -p ai_trial_platform < docs/migration/V6__mock_sso.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 模拟统一身份认证账号（仅开发/演示；生产使用真实 CAS/OIDC）
--    账号与本地 sys_user 完全独立，密码同为 BCrypt，但两套凭据互不相通。
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mock_sso_account (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    external_id  VARCHAR(100) NOT NULL COMMENT '模拟学校账号（学号/工号），对应 sys_user_identity.external_id',
    password     VARCHAR(100) NOT NULL COMMENT '模拟学校账号密码（BCrypt 加密，仅演示用）',
    display_name VARCHAR(50)  NOT NULL COMMENT '模拟学校身份显示名（如「王同学（学校账号）」）',
    enabled      TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用：0 停用 / 1 启用',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    -- 服务查询：模拟 IdP 按学校账号登录 / 防重复登记
    UNIQUE KEY uk_external_id (external_id)
) ENGINE = InnoDB COMMENT ='模拟统一身份认证账号表（仅开发/演示）';

-- ------------------------------------------------------------
-- 2. 用户-外部身份绑定（真实生产同样使用）
--    provider 取值来自字典 identity_provider；external_id 使用稳定的学校学号/工号
--    或 OIDC sub，不使用邮箱、姓名等可变字段。
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user_identity (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id     BIGINT       NOT NULL COMMENT '本地用户 id（sys_user.id）',
    provider    VARCHAR(20)  NOT NULL COMMENT '身份提供方（字典 identity_provider：CAS_MOCK / CAS_REAL / OIDC）',
    external_id VARCHAR(100) NOT NULL COMMENT '外部身份唯一标识（CAS 学号/工号、OIDC sub）',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    -- 服务查询：CAS/OIDC 回调按 provider + external_id 找本地用户 / 防重复绑定
    UNIQUE KEY uk_provider_external (provider, external_id),
    -- 服务查询：某用户绑定了哪些外部身份
    KEY idx_user_provider (user_id, provider)
) ENGINE = InnoDB COMMENT ='用户-外部身份绑定表';

-- ------------------------------------------------------------
-- 3. 字典：身份提供方
-- ------------------------------------------------------------
INSERT IGNORE INTO sys_dict_type (dict_type, dict_name, remark) VALUES
('identity_provider', '身份提供方', '服务的列：sys_user_identity.provider（CAS_MOCK 模拟 CAS / CAS_REAL 学校 CAS / OIDC）');

INSERT INTO sys_dict_item (dict_type, item_value, item_label, sort_no) VALUES
('identity_provider', 'CAS_MOCK', '模拟 CAS', 1),
('identity_provider', 'CAS_REAL', '学校 CAS', 2),
('identity_provider', 'OIDC',     'OIDC',     3)
ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_no = VALUES(sort_no);

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'mock_sso_account 表不存在' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'mock_sso_account')
UNION ALL
SELECT 'sys_user_identity 表不存在', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user_identity')
UNION ALL
SELECT 'sys_user_identity 引用不存在的用户', COUNT(*) FROM sys_user_identity i
  LEFT JOIN sys_user u ON u.id = i.user_id
 WHERE u.id IS NULL
UNION ALL
SELECT 'provider 存在字典外取值', COUNT(*) FROM sys_user_identity
 WHERE provider NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'identity_provider')
UNION ALL
SELECT 'mock_sso_account 外部账号重复', COUNT(*)
  FROM (SELECT external_id FROM mock_sso_account GROUP BY external_id HAVING COUNT(*) > 1) t
UNION ALL
SELECT 'identity_provider 字典项数量异常（应为 3）', COUNT(*)
  FROM (SELECT COUNT(*) AS cnt FROM sys_dict_item WHERE dict_type = 'identity_provider'
        HAVING cnt <> 3) t;
