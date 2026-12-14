-- ============================================================
-- V15__evaluator_type_comment.sql —— 同步 evaluation_report.evaluator_type 列注释
-- 适用版本：V14 之后、列注释仍为旧口径的库
-- 目标版本：与 docs/init.sql 第 484 行一致
--
-- 背景：V11 只补了字典项，未同步列注释；实库仍写着「迭代 5 预留 ASR / POSTURE」，
--       而 init.sql 已改为「RULE / ASR / POSTURE / LLM，多引擎共同参与时记 HYBRID」。
--
-- 幂等性：MODIFY COLUMN 重复执行结果一致；不改动数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V15__evaluator_type_comment.sql
-- ============================================================

SET NAMES utf8mb4;

ALTER TABLE evaluation_report
    MODIFY COLUMN evaluator_type VARCHAR(20) NOT NULL DEFAULT 'RULE'
        COMMENT '评测引擎类型（字典 evaluator_type，值为字典码；RULE / ASR / POSTURE / LLM，多引擎共同参与时记 HYBRID，与 media_analysis_json 同步启用）';

-- 迁移校验（预期返回 0 行）
SELECT 'evaluation_report.evaluator_type 注释与 init.sql 不一致' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'evaluation_report'
        AND COLUMN_NAME = 'evaluator_type'
        AND COLUMN_COMMENT LIKE '%HYBRID%');
