-- ============================================================
-- V16__unique_constraints.sql —— 并发唯一约束（试讲 / 批阅 / 证书）
-- 适用版本：V15 之后、未执行 V16 的库
-- 目标版本：与 docs/init.sql 的 trial / review / certificate 一致
--
-- 背景：试讲重复提交、同教师重复批阅、证书重复颁发均为「先查后插」，
--       并发请求下会产生重复记录；由数据库唯一键兜底并在服务层捕获 DuplicateKeyException。
--
-- 幂等性：通过 information_schema 判断索引是否已存在，可重复执行；不改动业务数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V16__unique_constraints.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. trial：同一任务同一学生仅一次试讲（用唯一索引替换普通索引 idx_task_student）
-- ------------------------------------------------------------
SET @has_uk = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'trial'
       AND INDEX_NAME = 'uk_task_student');
SET @has_old = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'trial'
       AND INDEX_NAME = 'idx_task_student');
SET @ddl = IF(@has_uk = 0,
    IF(@has_old > 0,
        'ALTER TABLE trial DROP INDEX idx_task_student, ADD UNIQUE KEY uk_task_student (task_id, student_id)',
        'ALTER TABLE trial ADD UNIQUE KEY uk_task_student (task_id, student_id)'),
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. review：同一教师对同一试讲仅一条批阅（重复提交由服务层覆盖更新）
-- ------------------------------------------------------------
SET @has_uk = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review'
       AND INDEX_NAME = 'uk_trial_teacher');
SET @ddl = IF(@has_uk = 0,
    'ALTER TABLE review ADD UNIQUE KEY uk_trial_teacher (trial_id, teacher_id)',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. certificate：同一学生同一任务同一证书类型仅颁发一次
-- ------------------------------------------------------------
SET @has_uk = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'certificate'
       AND INDEX_NAME = 'uk_student_task_type');
SET @ddl = IF(@has_uk = 0,
    'ALTER TABLE certificate ADD UNIQUE KEY uk_student_task_type (student_id, task_id, type)',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'trial 唯一约束 uk_task_student 缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'trial'
        AND INDEX_NAME = 'uk_task_student' AND NON_UNIQUE = 0)
UNION ALL
SELECT 'review 唯一约束 uk_trial_teacher 缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'review'
        AND INDEX_NAME = 'uk_trial_teacher' AND NON_UNIQUE = 0)
UNION ALL
SELECT 'certificate 唯一约束 uk_student_task_type 缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'certificate'
        AND INDEX_NAME = 'uk_student_task_type' AND NON_UNIQUE = 0);
