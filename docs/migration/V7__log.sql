-- ============================================================
-- V7__log.sql —— 系统日志（操作 / 登录 / 异常）增量迁移
-- 适用版本：V6 之后、未执行 V7 的库
-- 目标版本：与 docs/init.sql 的 sys_log 表、三本日志字典与 log:read 权限一致
--
-- 背景：
--   项目此前只有控制台 / 文件日志，管理员无法在界面上审计「谁在什么时间
--   做了什么操作、是否成功、耗时多少」。本迁移新增统一日志表，由后端
--   AOP 自动记录所有 Controller 请求，认证接口标记为登录日志，异常请求
--   标记为异常日志；管理员通过 /api/v1/logs 查询，权限码为 log:read。
--
-- 变更内容：
--   1. 新建 sys_log 系统日志表（仅追加，无 updated_at / deleted）
--   2. 新增字典 log_type / log_level / log_module
--   3. 新增权限点 log:read，并授予 ADMIN 角色
--   4. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：全部语句可重复执行（CREATE TABLE IF NOT EXISTS / INSERT IGNORE /
--         ON DUPLICATE KEY UPDATE）。不含 DROP DATABASE、不含 DROP TABLE。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V7__log.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 系统日志表
--    仅追加、不修改：豁免 updated_at / deleted（数据库设计规范 §3 白名单）。
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    log_type      VARCHAR(20)  NOT NULL COMMENT '日志类型（字典 log_type：OPERATION 操作 / LOGIN 登录 / EXCEPTION 异常 / SYSTEM 系统）',
    log_level     VARCHAR(20)  NOT NULL DEFAULT 'INFO' COMMENT '日志级别（字典 log_level：INFO / WARN / ERROR）',
    module        VARCHAR(20)  DEFAULT NULL COMMENT '所属模块（字典 log_module：user / clazz / task / trial 等）',
    action        VARCHAR(100) DEFAULT NULL COMMENT '操作描述（如「账号密码登录」「发布试讲任务」）',
    trace_id      VARCHAR(64)  DEFAULT NULL COMMENT '链路标识（响应头 X-Trace-Id，一次请求内可串联）',
    user_id       BIGINT       DEFAULT NULL COMMENT '操作人 id（sys_user.id；未登录或登录失败为 NULL）',
    username      VARCHAR(50)  DEFAULT NULL COMMENT '操作人登录名（登录失败时为尝试的账号，已脱敏）',
    ip            VARCHAR(64)  DEFAULT NULL COMMENT '客户端 IP（经代理时取 X-Forwarded-For 首段）',
    method        VARCHAR(10)  DEFAULT NULL COMMENT 'HTTP 方法（GET / POST / PUT / DELETE）',
    uri           VARCHAR(255) DEFAULT NULL COMMENT '请求路径（不含查询串）',
    params        TEXT         DEFAULT NULL COMMENT '请求参数（JSON，敏感字段已脱敏并截断）',
    http_status   INT          DEFAULT NULL COMMENT 'HTTP 状态码',
    result_code   INT          DEFAULT NULL COMMENT '业务响应码（0 成功，与 Result.code 一致）',
    success       TINYINT      NOT NULL DEFAULT 1 COMMENT '是否成功：1 成功 / 0 失败',
    duration_ms   INT          DEFAULT NULL COMMENT '处理耗时（毫秒）',
    error_message VARCHAR(1000) DEFAULT NULL COMMENT '异常摘要（异常类型 + 消息，不含堆栈）',
    user_agent    VARCHAR(500) DEFAULT NULL COMMENT '浏览器 / 客户端标识',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录时间',
    PRIMARY KEY (id),
    -- 服务查询：日志中心按时间倒序分页
    KEY idx_created (created_at),
    -- 服务查询：按日志类型 + 级别筛选（最左前缀覆盖按类型筛选）
    KEY idx_type_level (log_type, log_level),
    -- 服务查询：按操作人检索操作轨迹
    KEY idx_user (user_id),
    -- 服务查询：按业务模块筛选
    KEY idx_module (module)
) ENGINE = InnoDB COMMENT ='系统日志表（操作 / 登录 / 异常，仅追加不修改）';

-- ------------------------------------------------------------
-- 2. 字典：日志类型 / 级别 / 模块
-- ------------------------------------------------------------
INSERT IGNORE INTO sys_dict_type (dict_type, dict_name, remark) VALUES
('log_type',   '日志类型', '服务的列：sys_log.log_type（操作 / 登录 / 异常 / 系统）'),
('log_level',  '日志级别', '服务的列：sys_log.log_level（INFO / WARN / ERROR）'),
('log_module', '日志模块', '服务的列：sys_log.module（业务模块编码）');

INSERT INTO sys_dict_item (dict_type, item_value, item_label, sort_no) VALUES
('log_type',   'OPERATION', '操作日志', 1),
('log_type',   'LOGIN',     '登录日志', 2),
('log_type',   'EXCEPTION', '异常日志', 3),
('log_type',   'SYSTEM',    '系统日志', 4),
('log_level',  'INFO',      '信息',     1),
('log_level',  'WARN',      '警告',     2),
('log_level',  'ERROR',     '错误',     3),
('log_module', 'user',      '用户与认证', 1),
('log_module', 'clazz',     '班级管理', 2),
('log_module', 'task',      '任务管理', 3),
('log_module', 'trial',     '试讲提交', 4),
('log_module', 'evaluate',  'AI 评测',  5),
('log_module', 'report',    '评测报告', 6),
('log_module', 'review',    '教师批阅', 7),
('log_module', 'resource',  '题库与资源', 8),
('log_module', 'dict',      '数据字典', 9),
('log_module', 'stats',     '统计分析', 10),
('log_module', 'cert',      '达标证书', 11),
('log_module', 'classroom', '虚拟课堂', 12),
('log_module', 'log',       '日志中心', 13),
('log_module', 'system',    '系统',     14)
ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_no = VALUES(sort_no);

-- ------------------------------------------------------------
-- 3. 权限点 log:read，并授予 ADMIN
--    用 perm_code 定位而不是写死 id，避免与已有库的自增 id 冲突。
-- ------------------------------------------------------------
INSERT INTO sys_permission (perm_code, perm_name, module, perm_type, sort_no)
SELECT 'log:read', '查看系统日志', 'log', 'API', 20
 WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE perm_code = 'log:read');

INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
  FROM sys_role r
  JOIN sys_permission p ON p.perm_code = 'log:read'
 WHERE r.role_code = 'ADMIN';

-- ------------------------------------------------------------
-- 4. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'sys_log 表不存在' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM information_schema.TABLES
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_log')
UNION ALL
SELECT '日志字典缺失', COUNT(*)
  FROM (SELECT 'log_type' AS t UNION ALL SELECT 'log_level' UNION ALL SELECT 'log_module') d
 WHERE NOT EXISTS (
     SELECT 1 FROM sys_dict_type dt WHERE dt.dict_type = d.t)
UNION ALL
SELECT '日志字典项数量异常（应为 4/3/14）', COUNT(*)
  FROM (SELECT dict_type, COUNT(*) AS cnt FROM sys_dict_item
         WHERE dict_type IN ('log_type', 'log_level', 'log_module')
         GROUP BY dict_type
        HAVING (dict_type = 'log_type' AND cnt <> 4)
            OR (dict_type = 'log_level' AND cnt <> 3)
            OR (dict_type = 'log_module' AND cnt <> 14)) t
UNION ALL
SELECT 'log:read 权限点不存在', 1
 WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE perm_code = 'log:read')
UNION ALL
SELECT 'ADMIN 未获得 log:read', 1
 WHERE NOT EXISTS (
     SELECT 1 FROM sys_role r
       JOIN sys_role_permission rp ON rp.role_id = r.id
       JOIN sys_permission p ON p.id = rp.permission_id
      WHERE r.role_code = 'ADMIN' AND p.perm_code = 'log:read')
UNION ALL
SELECT 'sys_log 存在字典外日志类型', COUNT(*) FROM sys_log
 WHERE log_type NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'log_type')
UNION ALL
SELECT 'sys_log 存在字典外日志级别', COUNT(*) FROM sys_log
 WHERE log_level NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'log_level')
UNION ALL
SELECT 'sys_log 存在字典外模块', COUNT(*) FROM sys_log
 WHERE module IS NOT NULL
   AND module NOT IN (SELECT item_value FROM sys_dict_item WHERE dict_type = 'log_module');
