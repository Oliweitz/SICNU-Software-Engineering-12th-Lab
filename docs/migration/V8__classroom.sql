-- ============================================================
-- V8__classroom.sql —— 虚拟课堂（WebSocket 行为事件流）增量迁移
-- 适用版本：V7 之后、未执行 V8 的库
-- 目标版本：与 docs/init.sql 的 classroom_session / student_behavior_event
--           两表及 student_behavior 字典一致
--
-- 背景：
--   迭代 4 的虚拟课堂需要一个会话表和一个行为事件流表：
--     classroom_session      记录一次试讲的虚拟课堂会话与预设行为脚本；
--     student_behavior_event WebSocket 推送的专注 / 走神 / 举手 / 提问 / 小声说话事件，
--                             实时落库，供复盘与统计。
--   行为取值收口到数据字典 student_behavior，避免前后端各写一份中文。
--
-- 变更内容：
--   1. 新建 classroom_session（虚拟课堂会话）
--   2. 新建 student_behavior_event（行为事件流，仅追加）
--   3. 新增字典 student_behavior（FOCUS / DISTRACT / RAISE_HAND / ASK / WHISPER）
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：全部语句可重复执行（CREATE TABLE IF NOT EXISTS / INSERT IGNORE /
--         ON DUPLICATE KEY UPDATE）。不含 DROP DATABASE、不含 DROP TABLE。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V8__classroom.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 虚拟课堂会话
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS classroom_session (
    id            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    trial_id      BIGINT      NOT NULL COMMENT '试讲 id（trial.id）',
    student_count INT         NOT NULL DEFAULT 30 COMMENT '虚拟学生人数（1~100）',
    mode          VARCHAR(20) NOT NULL DEFAULT 'FREE' COMMENT '课堂模式（字典 teach_mode，值为字典码）',
    script_json   JSON        NOT NULL COMMENT '虚拟学生行为脚本（studentNo / behavior / delayMs / payload）',
    started_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    ended_at      DATETIME    DEFAULT NULL COMMENT '结束时间（NULL 表示进行中）',
    created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted       TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常 / 1 已删除',
    PRIMARY KEY (id),
    -- 服务查询：按试讲查课堂会话
    KEY idx_trial (trial_id),
    -- 服务查询：进行中的会话 / 按开始时间排序
    KEY idx_started (started_at)
) ENGINE = InnoDB COMMENT ='虚拟课堂会话表';

-- ------------------------------------------------------------
-- 2. 虚拟学生行为事件（仅追加，无 updated_at / deleted）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS student_behavior_event (
    id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    session_id   BIGINT      NOT NULL COMMENT '课堂会话 id（classroom_session.id）',
    student_no   INT         NOT NULL COMMENT '虚拟学生编号（1~student_count）',
    behavior     VARCHAR(20) NOT NULL COMMENT '行为（字典 student_behavior：FOCUS / DISTRACT / RAISE_HAND / ASK / WHISPER）',
    occurred_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    payload_json JSON        DEFAULT NULL COMMENT '行为附加数据（如提问内容）',
    created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录时间',
    PRIMARY KEY (id),
    -- 服务查询：按会话按时间回放事件流
    KEY idx_session_occurred (session_id, occurred_at),
    -- 服务查询：按行为统计
    KEY idx_behavior (behavior)
) ENGINE = InnoDB COMMENT ='虚拟学生行为事件表（仅追加）';

-- ------------------------------------------------------------
-- 3. 字典：虚拟学生行为
-- ------------------------------------------------------------
INSERT IGNORE INTO sys_dict_type (dict_type, dict_name, remark) VALUES
('student_behavior', '虚拟学生行为', '服务的列：student_behavior_event.behavior（专注 / 走神 / 举手 / 提问 / 小声说话）');

INSERT INTO sys_dict_item (dict_type, item_value, item_label, sort_no) VALUES
('student_behavior', 'FOCUS',      '专注',     1),
('student_behavior', 'DISTRACT',   '走神',     2),
('student_behavior', 'RAISE_HAND', '举手',     3),
('student_behavior', 'ASK',        '提问',     4),
('student_behavior', 'WHISPER',    '小声说话', 5)
ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_no = VALUES(sort_no);

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'classroom_session 表不存在' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'classroom_session')
UNION ALL
SELECT 'student_behavior_event 表不存在', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'student_behavior_event')
UNION ALL
SELECT 'classroom_session 引用不存在的试讲', COUNT(*) FROM classroom_session cs
  LEFT JOIN trial t ON t.id = cs.trial_id
 WHERE t.id IS NULL
UNION ALL
SELECT 'classroom_session.mode 存在字典外取值', COUNT(*) FROM classroom_session
 WHERE mode NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'teach_mode')
UNION ALL
SELECT 'student_behavior 字典项数量异常（应为 5）', COUNT(*)
  FROM (SELECT COUNT(*) AS cnt FROM sys_dict_item WHERE dict_type = 'student_behavior'
        HAVING cnt <> 5) t
UNION ALL
SELECT 'student_behavior_event 存在字典外行为', COUNT(*) FROM student_behavior_event
 WHERE behavior NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'student_behavior');
