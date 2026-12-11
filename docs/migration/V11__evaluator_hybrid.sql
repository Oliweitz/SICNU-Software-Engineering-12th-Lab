-- ============================================================
-- V11__evaluator_hybrid.sql —— 评测引擎类型新增 HYBRID（混合评测）
-- 适用版本：V10 之后、未执行 V11 的库
-- 目标版本：与 docs/init.sql 的 sys_dict_item 一致
--
-- 背景：迭代 5 接入本地 SenseVoice ASR 与教姿教态评测后，一次评测可能由多个评测器
--       共同产出（RuleEvaluator 文本五维 + AsrEvaluator 普通话 + PostureEvaluator 姿态），
--       evaluation_report.evaluator_type 单值已不足以表达「混合评测」，故在字典
--       evaluator_type 中登记 HYBRID。
--
-- 变更内容：
--   1. sys_dict_item 新增 ('evaluator_type','HYBRID','混合评测',5)
--   2. 末尾附校验查询，预期均返回 0 行
--
-- 幂等性：INSERT ... ON DUPLICATE KEY UPDATE 可重复执行；
--         不含 DROP DATABASE / DROP TABLE，不改动已有数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/migration/V11__evaluator_hybrid.sql
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 1. 补充字典项（键匹配 sys_dict_item 的唯一键 dict_type + item_value）
-- ------------------------------------------------------------
INSERT INTO sys_dict_item (dict_type, item_value, item_label, sort_no)
VALUES ('evaluator_type', 'HYBRID', '混合评测', 5)
ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_no = VALUES(sort_no);

-- ------------------------------------------------------------
-- 2. 迁移校验（以下查询预期均返回 0 行）
-- ------------------------------------------------------------
SELECT 'evaluator_type 字典缺少 HYBRID' AS problem, 1 AS bad_count
 WHERE NOT EXISTS (
     SELECT 1 FROM sys_dict_item
      WHERE dict_type = 'evaluator_type' AND item_value = 'HYBRID')
UNION ALL
SELECT 'evaluation_report.evaluator_type 存在字典外取值', 1
 WHERE EXISTS (
     SELECT 1 FROM evaluation_report r
      WHERE r.evaluator_type NOT IN (
          SELECT item_value FROM sys_dict_item WHERE dict_type = 'evaluator_type'));
