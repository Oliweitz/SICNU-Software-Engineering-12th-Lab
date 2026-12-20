-- ============================================================
-- V21__live_pose_shadowing.sql —— 直播完善 / 视频姿态分析 / 跟读训练
-- 适用版本：V20（review_board_score）之后、未执行 V21 的库
-- 目标版本：与 docs/init.sql 的 trial / shadowing_record 一致
--
-- 背景：收口三项需求缺口：
--   1. 3.3 直播观摩：SRS DVR 录制归档回放 → trial.live_recording_path
--   2. 4.3 教姿教态：浏览器 MediaPipe 提取的视频关键点帧持久化 → trial.pose_frames_json，
--      PostureEvaluator 优先消费该帧序列（无需外部关键点推理服务）
--   3. 7.1 跟读训练 / 语音语调纠正：新增 shadowing_record 记录每次跟读训练的识别、
--      字错率、音量/语调/语速分与逐句反馈
--
-- 变更内容：
--   1. trial 新增 live_recording_path VARCHAR(255)
--   2. trial 新增 pose_frames_json JSON
--   3. 新建 shadowing_record 表
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：列变更通过 information_schema 判断后再执行，建表用 IF NOT EXISTS，可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V21__live_pose_shadowing.sql
--
-- 回滚：
--   ALTER TABLE trial DROP COLUMN pose_frames_json, DROP COLUMN live_recording_path;
--   DROP TABLE IF EXISTS shadowing_record;
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. trial.live_recording_path
-- ------------------------------------------------------------
SET @has_live_recording_path = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'trial'
       AND COLUMN_NAME = 'live_recording_path');
SET @ddl = IF(@has_live_recording_path = 0,
    'ALTER TABLE trial ADD COLUMN live_recording_path VARCHAR(255) DEFAULT NULL COMMENT ''直播回放文件路径（可选，SRS DVR 归档，直播观摩回放用）'' AFTER board_path',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. trial.pose_frames_json
-- ------------------------------------------------------------
SET @has_pose_frames_json = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'trial'
       AND COLUMN_NAME = 'pose_frames_json');
SET @ddl = IF(@has_pose_frames_json = 0,
    'ALTER TABLE trial ADD COLUMN pose_frames_json JSON DEFAULT NULL COMMENT ''浏览器端视频姿态关键点帧 JSON（教姿教态客观分析的输入，帧数组：timestampMs + points）'' AFTER live_recording_path',
    'SET @noop = 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 3. 跟读训练记录表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shadowing_record (
    id                  BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id             BIGINT        NOT NULL COMMENT '学生 id（sys_user.id）',
    reference_text      VARCHAR(1000) NOT NULL COMMENT '跟读原文',
    transcript          VARCHAR(2000) DEFAULT NULL COMMENT '语音识别文本',
    cer                 DECIMAL(6, 4) DEFAULT NULL COMMENT '字错率 CER（0~1；识别文本与原文比较）',
    pronunciation_score DECIMAL(5, 1) DEFAULT NULL COMMENT '普通话准确度得分（0~100，按 CER 档位）',
    volume_score        DECIMAL(5, 1) DEFAULT NULL COMMENT '音量得分（0~100；无有效人声为空）',
    intonation_score    DECIMAL(5, 1) DEFAULT NULL COMMENT '语调得分（0~100；按音高起伏与稳定性）',
    fluency_score       DECIMAL(5, 1) DEFAULT NULL COMMENT '语速/流利度得分（0~100）',
    total_score         DECIMAL(5, 1) NOT NULL DEFAULT 0 COMMENT '综合得分（0~100，按有效项权重归一化）',
    char_count          INT           NOT NULL DEFAULT 0 COMMENT '识别有效字数（不含标点空白）',
    chars_per_minute    DECIMAL(6, 1) NOT NULL DEFAULT 0 COMMENT '语速（字/分钟）',
    audio_seconds       DECIMAL(8, 2) NOT NULL DEFAULT 0 COMMENT '音频时长（秒）',
    feedback_json       JSON          DEFAULT NULL COMMENT '反馈明细 JSON（逐句对比 / 音量指标 / 语调指标 / 改进建议）',
    created_at          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '训练时间',
    updated_at          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    -- 服务查询：某学生的跟读训练历史
    KEY idx_user_created (user_id, created_at)
) ENGINE = InnoDB COMMENT ='跟读训练记录表（入门：跟读训练、语音语调纠正）';

-- ------------------------------------------------------------
-- 4. 同步 user_notification.biz_key 列注释（V19 落库时省略了「防重复推送」后缀，与 init.sql 对齐）
-- ------------------------------------------------------------
ALTER TABLE user_notification
    MODIFY COLUMN biz_key VARCHAR(100) NOT NULL COMMENT '业务幂等键（如 trial:12:weakness，防重复推送）';

-- ------------------------------------------------------------
-- 5. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'trial.live_recording_path 列缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'trial'
        AND COLUMN_NAME = 'live_recording_path')
UNION ALL
SELECT 'trial.pose_frames_json 列缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'trial'
        AND COLUMN_NAME = 'pose_frames_json')
UNION ALL
SELECT 'shadowing_record 表缺失', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'shadowing_record');
