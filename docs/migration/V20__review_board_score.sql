-- ============================================================
-- V20__review_board_score.sql —— 板书字迹教师评分（题目需求 4.5）
-- 适用版本：V19（board_sentence_notification）之后、未执行 V20 的库
-- 目标版本：与 docs/init.sql 的 review.board_score / board_comment 一致
--
-- 背景：需求 4.5「板书 / PPT 呈现」中的**字迹工整**无法由规则引擎客观判定，
--       原方案（技术方案 §2.5 4.5）标注为「走教师评分」，但 review 表当时只有总评分
--       与文字点评，教师的板书评价只存在于自由文本里，无法统计也无法在报告页单独展示。
--       本次为 review 增加板书字迹分与板书评语两个可空字段：教师批阅时可按需单独打分。
--
-- 变更内容：
--   1. review 新增 board_score DECIMAL(5,1)（AFTER audio_path，可空）
--   2. review 新增 board_comment VARCHAR(500)（AFTER board_score，可空）
--   3. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：DDL 通过 information_schema 判断后再执行，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V20__review_board_score.sql
--
-- 回滚：
--   ALTER TABLE review DROP COLUMN board_comment, DROP COLUMN board_score;
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. review.board_score
-- ------------------------------------------------------------
SET @has_board_score = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'review'
       AND COLUMN_NAME = 'board_score');
SET @ddl = IF(@has_board_score = 0,
    'ALTER TABLE review ADD COLUMN board_score DECIMAL(5, 1) DEFAULT NULL COMMENT ''板书字迹评分（0.0~100.0，可空表示教师未单独评分；技术方案 §2.5 4.5）'' AFTER audio_path',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. review.board_comment
-- ------------------------------------------------------------
SET @has_board_comment = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'review'
       AND COLUMN_NAME = 'board_comment');
SET @ddl = IF(@has_board_comment = 0,
    'ALTER TABLE review ADD COLUMN board_comment VARCHAR(500) DEFAULT NULL COMMENT ''板书字迹评语（可空）'' AFTER board_score',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'review.board_score 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'review'
        AND COLUMN_NAME = 'board_score')
UNION ALL
SELECT 'review.board_comment 列缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'review'
        AND COLUMN_NAME = 'board_comment');
