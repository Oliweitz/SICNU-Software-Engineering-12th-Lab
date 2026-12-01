-- ============================================================
-- V9__log_ops.sql —— 系统日志运维与合规增强（分区 / 实例标识 / 导出权限）
-- 适用版本：V8 之后、未执行 V9 的库
-- 目标版本：与 docs/init.sql 的 sys_log 表、log:export 权限一致
--
-- 背景（针对「日志全落 MySQL、多机分散、合规不足」的三点改造）：
--   1. 单表无限增长会拖垮业务库：sys_log 改为按 created_at 月度 RANGE 分区，
--      应用侧定时任务（SysLogPartitionManager）自动预建未来分区、清理过期分区；
--   2. 多实例部署时日志来源无法区分：新增 instance_id（hostname:port 或 INSTANCE_ID）；
--   3. 导出日志属于批量数据外带，与日常查询分开授权：新增 log:export 权限点。
--   另：日志读写接口自身会写一条 SYSTEM 审计记录（应用代码，无需改表）。
--
-- 变更内容：
--   1. sys_log 新增 instance_id 列（AFTER trace_id）
--   2. 主键改为 (id, created_at)（分区键必须包含在主键中），
--      并按 RANGE COLUMNS(created_at) 预建 p_history + 2026-12 ~ 2027-04 月度分区 + p_max
--   3. 新增 idx_instance_created (instance_id, created_at)，服务「按实例 + 时间」查询
--   4. 按《数据库设计规范》§7 将 log_type / log_level / module 的列 COMMENT
--      收敛为「字典编码，不罗列取值」
--   5. 新增权限点 log:export，并授予 ADMIN 角色
--   6. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：全部语句可重复执行；DDL 通过 information_schema 判断后再执行，
--         不含 DROP DATABASE、不含 DROP TABLE、不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V9__log_ops.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 实例标识：多实例部署时区分日志来源（hostname:port / INSTANCE_ID）
-- ------------------------------------------------------------
SET @has_instance_id = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND COLUMN_NAME = 'instance_id');
SET @ddl = IF(@has_instance_id = 0,
    'ALTER TABLE sys_log ADD COLUMN instance_id VARCHAR(100) DEFAULT NULL COMMENT ''实例标识（hostname:port 或 INSTANCE_ID，多实例部署时区分日志来源）'' AFTER trace_id',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. 分区改造
--    2.1 MySQL 要求分区键必须是每个唯一键的组成部分，先把主键改为 (id, created_at)
-- ------------------------------------------------------------
SET @pk_includes_created = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND INDEX_NAME = 'PRIMARY'
       AND COLUMN_NAME = 'created_at');
SET @ddl = IF(@pk_includes_created = 1,
    'SET @noop = 1',
    'ALTER TABLE sys_log DROP PRIMARY KEY, ADD PRIMARY KEY (id, created_at)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

--    2.2 按 created_at 做月度 RANGE 分区。
--        p_history 承接迁移前的存量记录；p_max 兜底，应用定时任务会把它
--        按需拆分出新的月度分区（REORGANIZE PARTITION p_max）。
--        预建区间固定写到 2027-04，之后由 SysLogPartitionManager 自动续建。
-- ------------------------------------------------------------
SET @partitioned = (
    SELECT COUNT(*) FROM information_schema.PARTITIONS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND PARTITION_NAME IS NOT NULL);
SET @ddl = IF(@partitioned > 0,
    'SET @noop = 1',
    'ALTER TABLE sys_log PARTITION BY RANGE COLUMNS (created_at) (
        PARTITION p_history VALUES LESS THAN (''2026-12-01''),
        PARTITION p202612  VALUES LESS THAN (''2027-01-01''),
        PARTITION p202701  VALUES LESS THAN (''2027-02-01''),
        PARTITION p202702  VALUES LESS THAN (''2027-03-01''),
        PARTITION p202703  VALUES LESS THAN (''2027-04-01''),
        PARTITION p202704  VALUES LESS THAN (''2027-05-01''),
        PARTITION p_max     VALUES LESS THAN (MAXVALUE))');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

--    2.3 同步表注释（幂等），与 docs/init.sql 保持一致
ALTER TABLE sys_log COMMENT = '系统日志表（操作 / 登录 / 异常，仅追加不修改；按 created_at 月度分区）';

--    2.4 规范三列 COMMENT：字典型列只写字典编码，不罗列取值（规范 §7）
ALTER TABLE sys_log
    MODIFY COLUMN log_type  VARCHAR(20) NOT NULL COMMENT '日志类型（字典 log_type，值为字典码）',
    MODIFY COLUMN log_level VARCHAR(20) NOT NULL DEFAULT 'INFO' COMMENT '日志级别（字典 log_level，值为字典码）',
    MODIFY COLUMN module    VARCHAR(20) DEFAULT NULL COMMENT '所属模块（字典 log_module，值为字典码）';

-- ------------------------------------------------------------
-- 3. 实例筛选索引：日志中心按实例定位节点日志并按时间排序
--    满足《数据库设计规范》§4.1「WHERE / ORDER BY 列必须有索引覆盖」。
-- ------------------------------------------------------------
SET @has_instance_index = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND INDEX_NAME = 'idx_instance_created');
SET @ddl = IF(@has_instance_index = 0,
    'ALTER TABLE sys_log ADD KEY idx_instance_created (instance_id, created_at)',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 4. 导出权限 log:export（日常查询 log:read，批量导出单独授权）
--    用 perm_code 定位而不是写死 id，避免与已有库的自增 id 冲突。
-- ------------------------------------------------------------
INSERT INTO sys_permission (perm_code, perm_name, module, perm_type, sort_no)
SELECT 'log:export', '导出系统日志', 'log', 'API', 21
 WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE perm_code = 'log:export');

INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
  FROM sys_role r
  JOIN sys_permission p ON p.perm_code = 'log:export'
 WHERE r.role_code = 'ADMIN';

-- ------------------------------------------------------------
-- 5. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'sys_log.instance_id 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND COLUMN_NAME = 'instance_id')
UNION ALL
SELECT 'sys_log 主键未包含 created_at', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND INDEX_NAME = 'PRIMARY'
        AND COLUMN_NAME = 'created_at')
UNION ALL
SELECT 'sys_log 未按 created_at 分区', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.PARTITIONS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND PARTITION_NAME IS NOT NULL)
UNION ALL
SELECT 'p_history 兜底分区缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.PARTITIONS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND PARTITION_NAME = 'p_history')
UNION ALL
SELECT 'p_max 兜底分区缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.PARTITIONS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND PARTITION_NAME = 'p_max')
UNION ALL
SELECT 'idx_instance_created 索引缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND INDEX_NAME = 'idx_instance_created')
UNION ALL
SELECT 'log:export 权限点不存在', 1
 WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE perm_code = 'log:export')
UNION ALL
SELECT 'ADMIN 未获得 log:export', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM sys_role r
       JOIN sys_role_permission rp ON rp.role_id = r.id
       JOIN sys_permission p ON p.id = rp.permission_id
      WHERE r.role_code = 'ADMIN' AND p.perm_code = 'log:export');
