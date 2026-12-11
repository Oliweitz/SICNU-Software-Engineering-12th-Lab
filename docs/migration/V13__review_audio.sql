-- ============================================================
-- V13__review_audio.sql —— 教师语音点评（题目需求 8.3）
-- 适用版本：V12 之后、未执行 V13 的库
-- 目标版本：与 docs/init.sql 的 review.audio_path 一致
--
-- 背景：需求 8.3「文字 / 语音点评」原先降级为「仅文字点评」。本次为 review 增加
--       audio_path：教师可上传一段语音点评，与文字点评并存；NULL 表示只做了文字点评。
--       音频文件存入本地存储（storage.local.base-dir 下的 media/review/{reviewId}/），
--       数据库只存相对路径，便于整体迁移存储目录。
--
-- 变更内容：
--   1. review 新增 audio_path VARCHAR(255)（AFTER comment）
--   2. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：DDL 通过 information_schema 判断后再执行，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V13__review_audio.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. review.audio_path
-- ------------------------------------------------------------
SET @has_audio_path = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'review'
       AND COLUMN_NAME = 'audio_path');
SET @ddl = IF(@has_audio_path = 0,
    'ALTER TABLE review ADD COLUMN audio_path VARCHAR(255) DEFAULT NULL COMMENT ''语音点评音频相对路径（迭代 5，可空；NULL 表示仅文字点评）'' AFTER comment',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'review.audio_path 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'review'
        AND COLUMN_NAME = 'audio_path');
