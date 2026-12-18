-- ============================================================
-- docs/demo/seed-demo.sql —— 答辩演示种子数据（业务侧，可重复执行）
-- 目标库：ai_trial_platform（已执行 docs/init.sql 与 V19 / V20 迁移）
--
-- 用途：给演示环境准备「一条已评测试讲」的全链路数据，现场无需现录也能讲清楚：
--   1) 李老师带班「小学教育2024级1班」，王同学入班
--   2) 发布任务《分数的初步认识》试讲（演示任务），六维权重取自默认评分细则
--   3) 王同学已提交试讲（试讲稿含 [环节]/[板书] 标记）
--   4) 已生成评测报告：总分 75.0，板书 62 / 课堂互动 69 / 教学表达 71（薄弱项）
--      报告内已带 media_analysis_json（ASR 文本、音量、逐句建议），报告页可直接展示
--   5) 李老师已批阅：76.5 分 + 板书字迹 68 分 + 板书评语（需求 4.5）
--   6) 已推送 1 条未读薄弱项通知（需求 9.2），供顶栏「通知」角标演示
--
-- 前置条件：应用至少启动过一次（DataInitializer 会创建演示账号
--   admin/admin123、teacher/teacher123、student/student123）
--
-- 幂等性：全部使用 INSERT ... SELECT ... WHERE NOT EXISTS，按用户名 / 业务键判重，
--         可重复执行；不含 DROP TABLE / DELETE，不改动其它业务数据。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p ai_trial_platform
--         < docs/demo/seed-demo.sql
--
-- 清理（演示结束后按需执行）：
--   DELETE n FROM user_notification n JOIN sys_user u ON u.id = n.user_id
--     JOIN trial t ON n.biz_key = CONCAT('trial:', t.id, ':weakness')
--     JOIN task k ON k.id = t.task_id
--    WHERE u.username = 'student' AND k.title = '《分数的初步认识》试讲（演示任务）';
--   DELETE FROM evaluation_report WHERE trial_id IN (
--     SELECT t.id FROM trial t JOIN task k ON k.id = t.task_id
--      WHERE k.title = '《分数的初步认识》试讲（演示任务）');
--   DELETE FROM review WHERE trial_id IN (
--     SELECT t.id FROM trial t JOIN task k ON k.id = t.task_id
--      WHERE k.title = '《分数的初步认识》试讲（演示任务）');
--   DELETE FROM trial WHERE task_id IN (SELECT id FROM task
--      WHERE title = '《分数的初步认识》试讲（演示任务）');
--   DELETE FROM task WHERE title = '《分数的初步认识》试讲（演示任务）';
--   DELETE FROM clazz_student WHERE clazz_id IN (SELECT id FROM clazz
--      WHERE name = '小学教育2024级1班');
--   DELETE FROM clazz WHERE name = '小学教育2024级1班';
-- ============================================================

SET NAMES utf8mb4;

-- ------------------------------------------------------------
-- 0. 前置检查（返回行即说明缺少演示账号，请先启动一次应用再执行本脚本）
-- ------------------------------------------------------------
SELECT '缺少演示账号' AS problem, u.username AS missing_username
  FROM (SELECT 'teacher' AS username UNION ALL SELECT 'student') u
 WHERE NOT EXISTS (SELECT 1 FROM sys_user s WHERE s.username = u.username AND s.deleted = 0);

-- ------------------------------------------------------------
-- 1. 班级：李老师带班（course 取字典 subject 的学科码）
-- ------------------------------------------------------------
INSERT INTO clazz (name, course, teacher_id)
SELECT '小学教育2024级1班', 'MATH', u.id
  FROM sys_user u
 WHERE u.username = 'teacher'
   AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM clazz c WHERE c.name = '小学教育2024级1班' AND c.deleted = 0);

-- ------------------------------------------------------------
-- 2. 班级成员：王同学入班
-- ------------------------------------------------------------
INSERT INTO clazz_student (clazz_id, student_id)
SELECT c.id, u.id
  FROM clazz c, sys_user u
 WHERE c.name = '小学教育2024级1班'
   AND c.deleted = 0
   AND u.username = 'student'
   AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM clazz_student cs
                    WHERE cs.clazz_id = c.id AND cs.student_id = u.id);

-- ------------------------------------------------------------
-- 3. 试讲任务：五环节 + 六维权重 + 知识点清单
-- ------------------------------------------------------------
INSERT INTO task (title, clazz_id, subject, stage, mode, duration_minutes, deadline,
                  rubric_json, status, created_by)
SELECT '《分数的初步认识》试讲（演示任务）', c.id, 'MATH', 'PRIMARY', 'FREE', 10,
       DATE_ADD(NOW(), INTERVAL 30 DAY),
       '{"dimensions":[{"key":"content","name":"教学内容","weight":25},{"key":"expression","name":"教学表达","weight":25},{"key":"posture","name":"教姿教态","weight":15},{"key":"interaction","name":"课堂互动","weight":15},{"key":"board","name":"板书呈现","weight":10},{"key":"time","name":"时间管理","weight":10}],"knowledgePoints":["平均分","几分之一","分数的读写","分数的意义"]}',
       'PUBLISHED', u.id
  FROM clazz c, sys_user u
 WHERE c.name = '小学教育2024级1班'
   AND c.deleted = 0
   AND u.username = 'teacher'
   AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM task k
                    WHERE k.title = '《分数的初步认识》试讲（演示任务）' AND k.deleted = 0);

-- ------------------------------------------------------------
-- 4. 试讲记录：含 [环节] / [板书] 标记的讲稿 + 环节时长 + 自评量表
-- ------------------------------------------------------------
INSERT INTO trial (task_id, student_id, script_text, duration_actual,
                   stage_times_json, self_assessment_json, status)
SELECT k.id, u.id,
       CONCAT('[导入] 同学们好，今天我们一起来学习分数的初步认识。\n',
              '[导入] 老师这里有一个月饼，要平均分给两位同学，每人分得多少呢？\n',
              '[新授] 把一个物体平均分成若干份，其中的一份就是它的几分之一。\n',
              '[板书] 分数：把一个整体平均分成若干份，表示这样一份或几份的数叫作分数。\n',
              '[新授] 同学们观察老师手上的这张纸，先对折，再对折，涂色部分就是这张纸的四分之一。\n',
              '[互动] 谁能说一说，生活中还有哪些地方用到了分数呢？\n',
              '[练习] 请同学们完成课本第九页的做一做，写完的同学举手示意。\n',
              '[小结] 这节课我们认识了分数，知道了平均分是分数的前提。\n',
              '[作业] 课后请完成练习册第一页，并寻找生活中的两个分数例子。'),
       9,
       '{"导入":120,"新授":240,"练习":120,"小结":60,"作业":60}',
       '{"volume":4,"posture":3,"interaction":3}',
       'EVALUATED'
  FROM task k, sys_user u
 WHERE k.title = '《分数的初步认识》试讲（演示任务）'
   AND k.deleted = 0
   AND u.username = 'student'
   AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM trial t
                    WHERE t.task_id = k.id AND t.student_id = u.id AND t.deleted = 0);

-- ------------------------------------------------------------
-- 5. 评测报告：总分 75.0（六维加权），带 ASR 文本 / 音量 / 逐句建议
-- ------------------------------------------------------------
INSERT INTO evaluation_report (trial_id, total_score, dimension_scores_json, issues_json,
                               suggestions_json, evaluator_type, media_analysis_json,
                               sentence_feedback_json)
SELECT t.id, 75.0,
       '[{"key":"content","name":"教学内容","score":84.0,"weight":25},{"key":"expression","name":"教学表达","score":71.0,"weight":25},{"key":"posture","name":"教姿教态","score":78.0,"weight":15},{"key":"interaction","name":"课堂互动","score":69.0,"weight":15},{"key":"board","name":"板书呈现","score":62.0,"weight":10},{"key":"time","name":"时间管理","score":80.0,"weight":10}]',
       '[{"dimension":"board","level":"WARN","title":"板书信息量偏少","detail":"讲稿仅 1 处 [板书] 标记，板书承载的知识框架不足以支撑复习。","suggestion":"提前设计主板书结构（课题 + 平均分 + 几分之一三层），副板书留给演算。"},{"dimension":"interaction","level":"WARN","title":"提问密度不足","detail":"10 分钟试讲仅 1 处提问，且缺少追问与鼓励语。","suggestion":"每 3~5 分钟安排一次提问，并在学生回答后给出具体表扬。"}]',
       '[{"dimension":"board","suggestion":"提前设计主板书结构（课题 + 平均分 + 几分之一三层），副板书留给演算。"},{"dimension":"interaction","suggestion":"每 3~5 分钟安排一次提问，并在学生回答后给出具体表扬。"}]',
       'HYBRID',
       '{"asrText":"同学们好今天我们一起来学望分数的初步认识老师这里有一个月饼要平均分给两位同学每人分得多少呢把一个物体平均分成若干份其中的一份就是它的几分之一同学们观察老师手上的这张纸先对折再对折涂色部分就是这张纸的四分之一谁能说一说生活中还有哪些地方用到了分数呢这节课我们认识了分数知道了平均分是分数的前提","cer":0.0621,"audioSeconds":32.5,"inferenceSeconds":1.8,"language":"zh","volume":{"averageDb":-21.4,"stabilityDb":4.8,"silenceRatio":0.23,"clippingRatio":0.0,"score":78},"sentenceFeedback":[{"index":1,"text":"[导入] 同学们好，今天我们一起来学习分数的初步认识","cer":0.0385,"level":"GOOD","suggestion":null},{"index":2,"text":"[导入] 老师这里有一个月饼，要平均分给两位同学，每人分得多少呢？","cer":0.0417,"level":"GOOD","suggestion":null},{"index":3,"text":"[新授] 把一个物体平均分成若干份，其中的一份就是它的几分之一","cer":0.0714,"level":"GOOD","suggestion":null},{"index":4,"text":"[板书] 分数：把一个整体平均分成若干份，表示这样一份或几份的数叫作分数","cer":0.1154,"level":"WARN","suggestion":"该句字音辨识度偏低（偏差 12%），建议放慢语速、加重关键字咬字，避免连读吞音。"},{"index":5,"text":"[新授] 同学们观察老师手上的这张纸，先对折，再对折，涂色部分就是这张纸的四分之一","cer":0.1429,"level":"WARN","suggestion":"该句字音辨识度偏低（偏差 14%），建议放慢语速、加重关键字咬字，避免连读吞音。"},{"index":6,"text":"[互动] 谁能说一说，生活中还有哪些地方用到了分数呢？","cer":0.0,"level":"GOOD","suggestion":null},{"index":7,"text":"[练习] 请同学们完成课本第九页的做一做，写完的同学举手示意","cer":1.0,"level":"BAD","suggestion":"录音中未检测到该句，可能漏讲或语速过快导致识别失败，建议对照讲稿补讲并放慢语速。"},{"index":8,"text":"[小结] 这节课我们认识了分数，知道了平均分是分数的前提","cer":0.05,"level":"GOOD","suggestion":null}]}',
       '[{"index":1,"stage":"导入","text":"同学们好，今天我们一起来学习分数的初步认识。","level":"INFO","issue":"","suggestion":"表达完整，可作为示范朗读。","demoText":"同学们好，今天我们一起来学习分数的初步认识。"},{"index":2,"stage":"导入","text":"老师这里有一个月饼，要平均分给两位同学，每人分得多少呢？","level":"INFO","issue":"","suggestion":"表达完整，可作为示范朗读。","demoText":"老师这里有一个月饼，要平均分给两位同学，每人分得多少呢？"},{"index":3,"stage":"新授","text":"把一个物体平均分成若干份，其中的一份就是它的几分之一。","level":"INFO","issue":"","suggestion":"表达完整，可作为示范朗读。","demoText":"把一个物体平均分成若干份，其中的一份就是它的几分之一。"},{"index":4,"stage":"新授","text":"同学们观察老师手上的这张纸，先对折，再对折，涂色部分就是这张纸的四分之一。","level":"WARN","issue":"该句语音转写偏差较大","suggestion":"可能是语速过快或吐字不清，建议放慢语速、逐字咬准，再对照识别文本复盘。","demoText":"同学们观察老师手上的这张纸，先对折，再对折，涂色部分就是这张纸的四分之一。"},{"index":5,"stage":"互动","text":"谁能说一说，生活中还有哪些地方用到了分数呢？","level":"INFO","issue":"","suggestion":"表达完整，可作为示范朗读。","demoText":"谁能说一说，生活中还有哪些地方用到了分数呢？"},{"index":6,"stage":"练习","text":"请同学们完成课本第九页的做一做，写完的同学举手示意。","level":"WARN","issue":"该句语音转写偏差较大","suggestion":"可能是语速过快或吐字不清，建议放慢语速、逐字咬准，再对照识别文本复盘。","demoText":"请同学们完成课本第九页的做一做，写完的同学举手示意。"},{"index":7,"stage":"小结","text":"这节课我们认识了分数，知道了平均分是分数的前提。","level":"INFO","issue":"","suggestion":"表达完整，可作为示范朗读。","demoText":"这节课我们认识了分数，知道了平均分是分数的前提。"}]'
  FROM trial t, task k
 WHERE t.task_id = k.id
   AND k.title = '《分数的初步认识》试讲（演示任务）'
   AND k.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM evaluation_report r WHERE r.trial_id = t.id AND r.deleted = 0);

-- ------------------------------------------------------------
-- 6. 教师批阅：76.5 分 + 板书字迹 68 分与评语（需求 4.5）
-- ------------------------------------------------------------
INSERT INTO review (trial_id, teacher_id, score, comment, board_score, board_comment)
SELECT t.id, u.id, 76.5,
       '整体节奏稳，五环节完整，导入的情境贴近生活。建议：① 提问后留 3 秒等待，再请学生回答；② 板书提前规划分区，避免边讲边找位置；③ 练习环节请一名学生上台板演，便于暴露问题。',
       68.0,
       '主板书分区清晰、"分数"二字笔顺正确；但副板书偏挤，平均分的图示可以再大一些。'
  FROM trial t, task k, sys_user u
 WHERE t.task_id = k.id
   AND k.title = '《分数的初步认识》试讲（演示任务）'
   AND k.deleted = 0
   AND u.username = 'teacher'
   AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM review r
                    WHERE r.trial_id = t.id AND r.teacher_id = u.id AND r.deleted = 0);

-- ------------------------------------------------------------
-- 7. 薄弱项推送通知（未读，顶栏角标 +1；需求 9.2）
-- ------------------------------------------------------------
INSERT INTO user_notification (user_id, type, title, content, link, biz_key, read_flag)
SELECT t.student_id,
       'WEAKNESS',
       '薄弱项训练提醒：《分数的初步认识》试讲（演示任务）',
       CONCAT('本次试讲发现 3 项待提高：',
              '「板书呈现」62.0 分（建议：提前设计板书结构，用 [板书] 标记关键结论，避免整堂只写标题）；',
              '「课堂互动」69.0 分（建议：增加提问与鼓励语，每 3~5 分钟安排一次师生互动）；',
              '「教学表达」71.0 分（建议：放慢语速、减少口头禅；有声环境可用「跟读训练」纠正普通话字音）。',
              '可前往统计分析查看推荐题库。'),
       '/stats',
       CONCAT('trial:', t.id, ':weakness'),
       0
  FROM trial t, task k
 WHERE t.task_id = k.id
   AND k.title = '《分数的初步认识》试讲（演示任务）'
   AND k.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM user_notification n
                    WHERE n.user_id = t.student_id
                      AND n.biz_key = CONCAT('trial:', t.id, ':weakness'));

-- ------------------------------------------------------------
-- 8. 核对（预期 1 / 1 / 1 / 1 / 1 / 1）
-- ------------------------------------------------------------
SELECT '班级' AS item, COUNT(*) AS cnt FROM clazz WHERE name = '小学教育2024级1班' AND deleted = 0
UNION ALL
SELECT '任务', COUNT(*) FROM task WHERE title = '《分数的初步认识》试讲（演示任务）' AND deleted = 0
UNION ALL
SELECT '试讲', COUNT(*) FROM trial t JOIN task k ON k.id = t.task_id
 WHERE k.title = '《分数的初步认识》试讲（演示任务）' AND t.deleted = 0
UNION ALL
SELECT '报告', COUNT(*) FROM evaluation_report r JOIN trial t ON t.id = r.trial_id
  JOIN task k ON k.id = t.task_id
 WHERE k.title = '《分数的初步认识》试讲（演示任务）' AND r.deleted = 0
UNION ALL
SELECT '批阅', COUNT(*) FROM review r JOIN trial t ON t.id = r.trial_id
  JOIN task k ON k.id = t.task_id
 WHERE k.title = '《分数的初步认识》试讲（演示任务）' AND r.deleted = 0
UNION ALL
SELECT '通知', COUNT(*) FROM user_notification n
  JOIN trial t ON n.biz_key = CONCAT('trial:', t.id, ':weakness')
  JOIN task k ON k.id = t.task_id
 WHERE k.title = '《分数的初步认识》试讲（演示任务）';
