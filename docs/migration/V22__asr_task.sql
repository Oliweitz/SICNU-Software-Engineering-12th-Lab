-- V22__asr_task.sql —— 试讲语音识别异步任务
-- 适用版本：V21 之后、未执行 V22 的库
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V22__asr_task.sql
-- 幂等性：CREATE TABLE IF NOT EXISTS，可重复执行；不修改已有业务表。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS asr_task (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    trial_id         BIGINT       NOT NULL COMMENT '试讲 id（trial.id）',
    user_id          BIGINT       NOT NULL COMMENT '任务发起人 id（sys_user.id）',
    audio_path       VARCHAR(255) NOT NULL COMMENT '发起时的原始音频路径；替换音频后旧任务不得写报告',
    status           VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 等待 / RUNNING 执行 / SUCCEEDED 成功 / FAILED 失败',
    transcript_text  MEDIUMTEXT   DEFAULT NULL COMMENT '语音识别文本；报告刷新失败时保留，重试无需重复转写',
    audio_seconds    DECIMAL(10, 2) DEFAULT NULL COMMENT '音频时长（秒）',
    inference_seconds DECIMAL(10, 2) DEFAULT NULL COMMENT 'ASR 推理耗时（秒）',
    language         VARCHAR(20)  DEFAULT NULL COMMENT '识别语言',
    error_message    VARCHAR(1000) DEFAULT NULL COMMENT '最后一次失败原因',
    report_refreshed TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已用本次识别结果刷新报告：0 否 / 1 是',
    attempts         INT          NOT NULL DEFAULT 0 COMMENT '实际执行次数（成功 claim 后递增）',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    started_at       DATETIME     DEFAULT NULL COMMENT '最近一次开始执行时间',
    finished_at      DATETIME     DEFAULT NULL COMMENT '最近一次结束时间',
    updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    -- 同一试讲、同一音频只保留一个任务，重复点击直接复用或从失败状态重试
    UNIQUE KEY uk_trial_audio (trial_id, audio_path),
    -- 报告上下文只读取当前音频的最新任务
    KEY idx_trial_id (trial_id, id),
    -- 应用重启后恢复未结束任务
    KEY idx_status_id (status, id)
) ENGINE = InnoDB COMMENT ='试讲语音识别异步任务表';

SELECT 'asr_task 表缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'asr_task');
