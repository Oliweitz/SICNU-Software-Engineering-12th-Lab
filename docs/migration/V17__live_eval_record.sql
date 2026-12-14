-- ============================================================
-- V17__live_eval_record.sql —— 课堂讲解实时评测记录表（实时语音 + 姿态）
-- 适用版本：V16 之后
-- 目标版本：与 docs/init.sql 的 live_eval_record 表一致
--
-- 背景：课堂讲解评测（/api/v1/live-eval/**）原先只保存在内存会话中，刷新/重启即丢失；
--       新增 live_eval_record 保存每次评测的转写、分数、问题建议与姿态指标，支持历史查询，
--       并在关联试讲（trial_id）时同步写回 evaluation_report。
--
-- 幂等性：CREATE TABLE IF NOT EXISTS，可重复执行；不改动已有表数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V17__live_eval_record.sql
-- ============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS live_eval_record (
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id           BIGINT       NOT NULL COMMENT '评测用户/师范生 id（sys_user.id）',
    trial_id          BIGINT       DEFAULT NULL COMMENT '关联试讲 id（可选，trial.id；虚拟课堂讲解评测时关联）',
    script_text       TEXT         DEFAULT NULL COMMENT '试讲稿/教案快照',
    transcript        MEDIUMTEXT   DEFAULT NULL COMMENT '完整转写文本',
    speech_score      INT          DEFAULT NULL COMMENT '语音表达分（0~100；无有效语音为空）',
    posture_score     DECIMAL(5,1) DEFAULT NULL COMMENT '教姿教态分（0~100；无姿态数据为空）',
    total_score       DECIMAL(5,1) DEFAULT NULL COMMENT '综合得分（语音 60% + 姿态 40%，只有一项时取该项）',
    cer               DECIMAL(6,4) DEFAULT NULL COMMENT '字错率 CER（0~1；未填试讲稿为空）',
    chars_per_minute  DECIMAL(6,1) NOT NULL DEFAULT 0 COMMENT '语速（字/分钟）',
    char_count        INT          NOT NULL DEFAULT 0 COMMENT '有效字数（不含标点空白）',
    audio_seconds     DECIMAL(8,2) NOT NULL DEFAULT 0 COMMENT '累计有效语音时长（秒）',
    filler_count      INT          NOT NULL DEFAULT 0 COMMENT '口头禅总次数',
    issues_json       JSON         DEFAULT NULL COMMENT '问题与改进建议 JSON（字符串数组）',
    posture_json      JSON         DEFAULT NULL COMMENT '姿态指标 JSON（直立度/走动/手势/朝向/帧数）',
    finished_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评测完成时间',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间（审计列）',
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_user_finished (user_id, finished_at),
    KEY idx_trial (trial_id)
) ENGINE = InnoDB COMMENT ='课堂讲解实时评测记录表（实时语音识别 + 姿态识别）';

-- 迁移校验（预期返回 0 行）
SELECT 'live_eval_record 表缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'live_eval_record');
