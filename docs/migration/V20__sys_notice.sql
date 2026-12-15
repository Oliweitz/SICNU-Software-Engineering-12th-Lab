-- ============================================================
-- V20__sys_notice.sql —— 站内通知表（题目需求 9.2 薄弱项专项训练推送）
-- 适用版本：V19 之后
-- 目标版本：与 docs/init.sql 的 sys_notice 表一致
--
-- 背景：需求 9.2 原先只有「学生在统计页自己看薄弱维度」的被动降级（WeaknessAdvisor），
--       教师/系统无法在学生提交后主动提醒。本次新增 sys_notice 站内通知表：
--       每次评测报告生成后，把低于待提高线的维度与训练建议写一条通知给试讲本人，
--       前端顶栏铃铛展示未读数并可跳转到对应报告页。
--
-- 幂等性：CREATE TABLE IF NOT EXISTS，可重复执行；不改动已有表数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V20__sys_notice.sql
--
-- 回滚：DROP TABLE sys_notice;
-- ============================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS sys_notice (
    id         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id    BIGINT        NOT NULL COMMENT '接收人 id（sys_user.id）',
    title      VARCHAR(120)  NOT NULL COMMENT '通知标题',
    content    VARCHAR(1000) NOT NULL COMMENT '通知正文（薄弱项维度与训练建议）',
    ref_id     BIGINT        DEFAULT NULL COMMENT '关联业务 id（试讲 id，前端据此跳转评测报告）',
    read_flag  TINYINT       NOT NULL DEFAULT 0 COMMENT '已读标记：0 未读 / 1 已读',
    read_at    DATETIME      DEFAULT NULL COMMENT '阅读时间（NULL 表示未读）',
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted    TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 正常 / 1 已删除',
    PRIMARY KEY (id),
    KEY idx_user_read (user_id, read_flag, created_at),
    KEY idx_user_created (user_id, created_at)
) ENGINE = InnoDB COMMENT ='站内通知表（薄弱项推送等业务提醒）';

-- 迁移校验（预期返回 0 行）
SELECT 'sys_notice 表缺失' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_notice');
