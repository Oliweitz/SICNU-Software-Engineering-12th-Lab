-- ============================================================
-- V12__clazz_group.sql —— 小组训练（题目需求 1.3）
-- 适用版本：V11 之后、未执行 V12 的库
-- 目标版本：与 docs/init.sql 的 clazz_group / clazz_group_student / task.group_id 一致
--
-- 背景：需求 1.3「小组训练」原先降级为「小组维度并入班级」。本次落地为
--       班级内的小组：教师建组、维护成员；发布任务时可指定只发给某个小组。
--
-- 变更内容：
--   1. 新建 clazz_group（班级小组）
--   2. 新建 clazz_group_student（小组-学生关系，纯关系表）
--   3. task 新增 group_id（NULL 表示全班）与索引 idx_group
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：CREATE TABLE IF NOT EXISTS + information_schema 判断后再 ALTER，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V12__clazz_group.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 班级小组表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS clazz_group (
    id         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    clazz_id   BIGINT      NOT NULL COMMENT '所属班级（clazz.id）',
    name       VARCHAR(50) NOT NULL COMMENT '小组名称（同班内不重名，由服务层校验）',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted    TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常 / 1 已删除',
    PRIMARY KEY (id),
    KEY idx_clazz (clazz_id)
) ENGINE = InnoDB COMMENT ='班级小组表';

-- ------------------------------------------------------------
-- 2. 小组-学生关系表（纯关系表，移出即物理删除）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS clazz_group_student (
    id         BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    group_id   BIGINT   NOT NULL COMMENT '小组 id（clazz_group.id）',
    student_id BIGINT   NOT NULL COMMENT '学生 id（sys_user.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入小组时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_group_student (group_id, student_id),
    KEY idx_student (student_id)
) ENGINE = InnoDB COMMENT ='小组-学生关系表';

-- ------------------------------------------------------------
-- 3. task.group_id（NULL = 全班）
-- ------------------------------------------------------------
SET @has_group_id = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'task'
       AND COLUMN_NAME = 'group_id');
SET @ddl = IF(@has_group_id = 0,
    'ALTER TABLE task ADD COLUMN group_id BIGINT DEFAULT NULL COMMENT ''限定小组（clazz_group.id；NULL 表示发给全班，迭代 5 小组训练）'' AFTER clazz_id',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_idx_group = (
    SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'task'
       AND INDEX_NAME = 'idx_group');
SET @ddl = IF(@has_idx_group = 0,
    'ALTER TABLE task ADD KEY idx_group (group_id)',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'clazz_group 表缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'clazz_group')
UNION ALL
SELECT 'clazz_group_student 表缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'clazz_group_student')
UNION ALL
SELECT 'task.group_id 列缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'task' AND COLUMN_NAME = 'group_id')
UNION ALL
SELECT 'task.idx_group 索引缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'task' AND INDEX_NAME = 'idx_group')
UNION ALL
SELECT '小组成员不在本班（数据不一致）', COUNT(*)
  FROM clazz_group_student gs
  JOIN clazz_group g ON g.id = gs.group_id AND g.deleted = 0
  LEFT JOIN clazz_student cs
         ON cs.clazz_id = g.clazz_id AND cs.student_id = gs.student_id
 WHERE cs.id IS NULL;
