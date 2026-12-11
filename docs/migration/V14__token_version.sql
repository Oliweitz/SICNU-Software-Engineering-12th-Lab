-- ============================================================
-- V14__token_version.sql —— 令牌版本（改密后旧 JWT 立即失效）
-- 适用版本：V13 之后、未执行 V14 的库
-- 目标版本：与 docs/init.sql 的 sys_user.token_version 一致
--
-- 背景：JWT 无状态，重置密码不会使已签发令牌立即失效（认证设计 §10.2 已知限制）。
--       增加 token_version：登录时把当前版本写入令牌（claim tv），过滤器每请求回查用户，
--       版本不一致即 401，提示「登录状态已失效，请重新登录」。
--
-- 变更内容：
--   1. sys_user 新增 token_version INT NOT NULL DEFAULT 0（AFTER email）
--   2. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：DDL 通过 information_schema 判断后再执行，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据（存量用户默认 0）。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V14__token_version.sql
-- ============================================================

SET NAMES utf8mb4;

SET @has_token_version = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_user'
       AND COLUMN_NAME = 'token_version');
SET @ddl = IF(@has_token_version = 0,
    'ALTER TABLE sys_user ADD COLUMN token_version INT NOT NULL DEFAULT 0 COMMENT ''令牌版本：改密/重置密码时 +1，旧 JWT 立即失效（认证设计 §10.2）'' AFTER email',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 迁移校验（预期返回 0 行）
-- ------------------------------------------------------------
SELECT 'sys_user.token_version 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_user'
        AND COLUMN_NAME = 'token_version');
