-- ============================================================
-- V10__log_reliable.sql —— 系统日志可靠写入（事件幂等键）
-- 适用版本：V9 之后、未执行 V10 的库
-- 目标版本：与 docs/init.sql 的 sys_log 表一致
--
-- 背景：日志写入改为 Redis Streams + 消费组 ACK/重试后，消息是「至少一次」投递。
--       消费端崩溃、ACK 丢失或重投都可能产生重复消息，因此需要一个幂等键：
--       event_id 由生产端生成并在重试中保持不变；
--       唯一键 (event_id, created_at) 让重复消息在 DB 层被拒绝。
--       MySQL 分区表要求唯一键包含分区列，故唯一键带上 created_at。
--
-- 变更内容：
--   1. sys_log 新增 event_id VARCHAR(36)（AFTER id）
--   2. 新增唯一键 uk_event (event_id, created_at)
--   3. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：DDL 通过 information_schema 判断后再执行，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V10__log_reliable.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 事件唯一标识（生产端生成 UUID，重试保持不变）
-- ------------------------------------------------------------
SET @has_event_id = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND COLUMN_NAME = 'event_id');
SET @ddl = IF(@has_event_id = 0,
    'ALTER TABLE sys_log ADD COLUMN event_id VARCHAR(36) DEFAULT NULL COMMENT ''日志事件唯一标识（Redis Streams 消费重试的幂等键）'' AFTER id',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. 幂等唯一键（必须包含分区列 created_at）
-- ------------------------------------------------------------
SET @has_uk_event = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'sys_log'
       AND INDEX_NAME = 'uk_event');
SET @ddl = IF(@has_uk_event = 0,
    'ALTER TABLE sys_log ADD UNIQUE KEY uk_event (event_id, created_at)',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'sys_log.event_id 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND COLUMN_NAME = 'event_id')
UNION ALL
SELECT 'uk_event 唯一键缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND INDEX_NAME = 'uk_event')
UNION ALL
SELECT 'sys_log 分区丢失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.PARTITIONS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'sys_log'
        AND PARTITION_NAME IS NOT NULL);
