-- ============================================================
-- V19__board_sentence_notification.sql —— 板书截图 / 逐句建议 / 薄弱项通知
-- 适用版本：V18 之后、未执行 V19 的库
-- 目标版本：与 docs/init.sql 的 trial / evaluation_report / user_notification 一致
--
-- 背景：迭代 5 补全三项降级功能：
--   1. 4.5 板书字迹工整：新增 trial.board_path 保存板书截图，后端用 BoardImageAnalyzer
--      计算清晰度 / 墨迹占比 / 行整齐度，BoardEvaluator 与规则分加权合成板书维度。
--   2. 5.5 逐句建议 + 5.4 示范片段：新增 evaluation_report.sentence_feedback_json，
--      逐句给出问题、改进建议与示范话术（前端语音合成朗读）。
--   3. 9.2 薄弱项主动推送：新增 user_notification，试讲评测后低于 80 分的维度生成站内通知。
--
-- 变更内容：
--   1. trial 新增 board_path VARCHAR(255)
--   2. evaluation_report 新增 sentence_feedback_json JSON（AFTER suggestions_json）
--   3. 新建 user_notification 表（含 biz_key 幂等唯一键）
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：列变更通过 information_schema 判断后再执行，建表用 IF NOT EXISTS，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V19__board_sentence_notification.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. trial.board_path
-- ------------------------------------------------------------
SET @has_board_path = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'trial'
       AND COLUMN_NAME = 'board_path');
SET @ddl = IF(@has_board_path = 0,
    'ALTER TABLE trial ADD COLUMN board_path VARCHAR(255) DEFAULT NULL COMMENT ''板书截图路径（可选，板书字迹整洁度分析用）''',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. evaluation_report.sentence_feedback_json
-- ------------------------------------------------------------
SET @has_sentence_feedback = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'evaluation_report'
       AND COLUMN_NAME = 'sentence_feedback_json');
SET @ddl = IF(@has_sentence_feedback = 0,
    'ALTER TABLE evaluation_report ADD COLUMN sentence_feedback_json JSON DEFAULT NULL COMMENT ''逐句建议 JSON（句序号 / 环节 / 问题 / 建议 / 示范话术）'' AFTER suggestions_json',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 站内通知表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS user_notification (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id    BIGINT       NOT NULL COMMENT '接收人 id（sys_user.id）',
    type       VARCHAR(20)  NOT NULL DEFAULT 'WEAKNESS' COMMENT '通知类型（WEAKNESS 薄弱项训练提醒）',
    title      VARCHAR(100) NOT NULL COMMENT '标题',
    content    VARCHAR(500) NOT NULL COMMENT '正文',
    link       VARCHAR(255) DEFAULT NULL COMMENT '站内跳转地址（如 /stats）',
    biz_key    VARCHAR(100) NOT NULL COMMENT '业务幂等键（如 trial:12:weakness）',
    read_flag  TINYINT      NOT NULL DEFAULT 0 COMMENT '已读标记：0 未读 / 1 已读',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_biz (user_id, biz_key),
    KEY idx_user_read (user_id, read_flag, created_at)
) ENGINE = InnoDB COMMENT ='站内通知表';

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'trial.board_path 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'trial'
        AND COLUMN_NAME = 'board_path')
UNION ALL
SELECT 'evaluation_report.sentence_feedback_json 列缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'evaluation_report'
        AND COLUMN_NAME = 'sentence_feedback_json')
UNION ALL
SELECT 'user_notification 表缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'user_notification');
