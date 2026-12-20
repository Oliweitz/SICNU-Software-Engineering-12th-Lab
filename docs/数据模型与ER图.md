# 数据模型与 ER 图

> 权威来源：`docs/init.sql`（全量建库脚本）与 `docs/migration/V*.sql`（增量迁移）。
> 本文档与实库结构一致（2026-12-20 核对：27 张表 / 254 列 / 80 个索引（105 个索引列）；V21 新增 `trial.live_recording_path`、`trial.pose_frames_json` 与 `shadowing_record` 跟读训练记录表，V20 的 `review.board_score` / `board_comment` 已纳入核对；临时库从 `init.sql` 全新建库与实库结构 diff 0 差异），ER 图使用 Mermaid `erDiagram`，GitHub / IDEA / Typora 均可直接渲染。

## 1. 统计口径

| 分类 | 表数 | 表清单 |
|---|---:|---|
| 字典与用户权限 | 7 | `sys_dict_type`、`sys_dict_item`、`sys_user`、`sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission` |
| 用户级覆盖与身份绑定 | 3 | `sys_user_permission`、`sys_user_identity`、`mock_sso_account` |
| 审计日志 | 1 | `sys_log`（按 `created_at` 月度分区） |
| 站内通知 | 1 | `user_notification`（薄弱项主动推送，V19） |
| 教学业务 | 15 | `clazz`、`clazz_student`、`clazz_group`、`clazz_group_student`、`task`、`trial`、`evaluation_report`、`question_bank`、`resource`、`review`、`certificate`、`classroom_session`、`student_behavior_event`、`live_eval_record`、`shadowing_record`（跟读训练，V21） |
| **合计** | **27** | 254 列 / 80 个索引（105 个索引列） |

## 2. 总体 ER 图

```mermaid
erDiagram
    sys_user {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR real_name
        VARCHAR email
        INT token_version
        TINYINT deleted
    }
    clazz {
        BIGINT id PK
        VARCHAR name
        BIGINT teacher_id FK
        TINYINT deleted
    }
    clazz_student {
        BIGINT id PK
        BIGINT clazz_id FK
        BIGINT student_id FK
    }
    clazz_group {
        BIGINT id PK
        BIGINT clazz_id FK
        VARCHAR name
        TINYINT deleted
    }
    clazz_group_student {
        BIGINT id PK
        BIGINT group_id FK
        BIGINT student_id FK
    }
    task {
        BIGINT id PK
        VARCHAR title
        BIGINT clazz_id FK
        BIGINT group_id FK
        VARCHAR status
        BIGINT created_by FK
        TINYINT deleted
    }
    trial {
        BIGINT id PK
        BIGINT task_id FK
        BIGINT student_id FK
        MEDIUMTEXT script_text
        VARCHAR audio_path
        VARCHAR video_path
        VARCHAR board_path
        VARCHAR live_recording_path
        JSON pose_frames_json
        VARCHAR status
        TINYINT deleted
    }
    evaluation_report {
        BIGINT id PK
        BIGINT trial_id FK
        DECIMAL total_score
        JSON dimension_scores_json
        JSON issues_json
        JSON suggestions_json
        VARCHAR evaluator_type
        JSON media_analysis_json
        TINYINT deleted
    }
    review {
        BIGINT id PK
        BIGINT trial_id FK
        BIGINT teacher_id FK
        DECIMAL score
        TEXT comment
        VARCHAR audio_path
        TINYINT deleted
    }
    certificate {
        BIGINT id PK
        BIGINT student_id FK
        BIGINT task_id FK
        VARCHAR type
        VARCHAR file_path
    }
    question_bank {
        BIGINT id PK
        VARCHAR subject
        VARCHAR stage
        VARCHAR type
        TEXT content
    }
    resource {
        BIGINT id PK
        VARCHAR type
        VARCHAR subject
        VARCHAR title
        VARCHAR file_path
    }
    classroom_session {
        BIGINT id PK
        BIGINT trial_id FK
        INT student_count
        VARCHAR mode
        JSON script_json
    }
    student_behavior_event {
        BIGINT id PK
        BIGINT session_id FK
        INT student_no
        VARCHAR behavior
        JSON payload_json
    }
    live_eval_record {
        BIGINT id PK
        BIGINT user_id FK
        BIGINT trial_id FK
        TEXT script_text
        MEDIUMTEXT transcript
        INT speech_score
        DECIMAL posture_score
        DECIMAL total_score
        DECIMAL cer
        DATETIME finished_at
    }
    shadowing_record {
        BIGINT id PK
        BIGINT user_id FK
        VARCHAR reference_text
        VARCHAR transcript
        DECIMAL cer
        DECIMAL pronunciation_score
        DECIMAL volume_score
        DECIMAL intonation_score
        DECIMAL fluency_score
        DECIMAL total_score
        DECIMAL chars_per_minute
        DATETIME created_at
    }
    sys_role {
        BIGINT id PK
        VARCHAR role_code UK
        VARCHAR role_name
    }
    sys_permission {
        BIGINT id PK
        VARCHAR perm_code UK
        VARCHAR module
    }
    sys_user_role {
        BIGINT id PK
        BIGINT user_id FK
        BIGINT role_id FK
    }
    sys_role_permission {
        BIGINT id PK
        BIGINT role_id FK
        BIGINT permission_id FK
    }
    sys_user_permission {
        BIGINT id PK
        BIGINT user_id FK
        BIGINT permission_id FK
        VARCHAR effect
    }
    sys_user_identity {
        BIGINT id PK
        BIGINT user_id FK
        VARCHAR provider
        VARCHAR external_id
    }
    mock_sso_account {
        BIGINT id PK
        VARCHAR external_id UK
        VARCHAR display_name
        TINYINT enabled
    }
    sys_dict_type {
        BIGINT id PK
        VARCHAR dict_type UK
        VARCHAR dict_name
    }
    sys_dict_item {
        BIGINT id PK
        VARCHAR dict_type
        VARCHAR item_value
        VARCHAR item_label
    }
    sys_log {
        BIGINT id PK
        VARCHAR event_id
        VARCHAR log_type
        VARCHAR log_level
        VARCHAR module
        BIGINT user_id
        VARCHAR uri
        INT duration_ms
        DATETIME created_at
    }

    sys_user ||--o{ clazz : "teacher_id 授课"
    clazz ||--o{ clazz_student : "clazz_id 包含"
    sys_user ||--o{ clazz_student : "student_id 加入"
    clazz ||--o{ clazz_group : "clazz_id 分组"
    clazz_group ||--o{ clazz_group_student : "group_id 包含"
    sys_user ||--o{ clazz_group_student : "student_id 属于"
    clazz ||--o{ task : "clazz_id 发布到班"
    clazz_group |o--o{ task : "group_id 指定小组(可空)"
    sys_user ||--o{ task : "created_by 创建"
    task ||--o{ trial : "task_id 提交"
    sys_user ||--o{ trial : "student_id 试讲人"
    trial ||--o| evaluation_report : "trial_id 评测报告"
    trial ||--o{ review : "trial_id 批阅"
    sys_user ||--o{ review : "teacher_id 批阅教师"
    sys_user ||--o{ certificate : "student_id 获证"
    task ||--o{ certificate : "task_id 对应任务"
    trial ||--o{ classroom_session : "trial_id 演练"
    classroom_session ||--o{ student_behavior_event : "session_id 行为事件"
    sys_user ||--o{ live_eval_record : "user_id 实时评测"
    trial |o--o{ live_eval_record : "trial_id 关联试讲(可空)"
    sys_user ||--o{ shadowing_record : "user_id 跟读训练"
    sys_user ||--o{ sys_user_role : "user_id 授予"
    sys_role ||--o{ sys_user_role : "role_id 角色"
    sys_role ||--o{ sys_role_permission : "role_id 授权"
    sys_permission ||--o{ sys_role_permission : "permission_id 权限点"
    sys_user ||--o{ sys_user_permission : "user_id 用户级覆盖"
    sys_permission ||--o{ sys_user_permission : "permission_id 权限点"
    sys_user ||--o{ sys_user_identity : "user_id 绑定外部身份"
    mock_sso_account ||--o| sys_user_identity : "provider+external_id"
    sys_dict_type ||--o{ sys_dict_item : "dict_type 字典项"
    sys_user ||--o{ sys_log : "user_id 操作人(逻辑)"
```

> 说明：关系线表示**逻辑关联**（应用层按业务校验 + 索引保障），数据库未建物理外键，避免级联删除与分库分表迁移受阻。`sys_user` 引用 `sys_log` / `clazz_student` 等关系均为逻辑引用。

## 3. 核心表字段说明

### 3.1 用户与权限（RBAC + 用户级覆盖）

| 表 | 关键字段 | 说明 |
|---|---|---|
| `sys_user` | `username`（唯一）、`password`（BCrypt）、`token_version`、`deleted` | `token_version` 改密/重置密码时 +1，旧 JWT 立即失效（V14） |
| `sys_role` | `role_code`（唯一） | 种子角色：`ADMIN` / `TEACHER` / `STUDENT` |
| `sys_permission` | `perm_code`（唯一）、`module` | 权限码如 `trial:submit`、`log:read` |
| `sys_user_role` | `(user_id, role_id)` 唯一 | 用户 N—N 角色 |
| `sys_role_permission` | `(role_id, permission_id)` 唯一 | 角色 N—N 权限点 |
| `sys_user_permission` | `effect` = `GRANT` / `DENY` | 在角色基线之上对单个用户额外授予或收回权限 |
| `sys_user_identity` | `(provider, external_id)` 唯一 | 绑定学校统一身份认证（CAS）外部账号 |
| `mock_sso_account` | `external_id`（唯一） | 仅开发/演示用模拟 IdP 账号 |

### 3.2 教学核心链路

| 表 | 关键字段 | 说明 |
|---|---|---|
| `clazz` / `clazz_student` | `teacher_id`、`(clazz_id, student_id)` 唯一 | 班级与班级学生关系 |
| `clazz_group` / `clazz_group_student` | `clazz_id`、`(group_id, student_id)` 唯一 | 迭代 5 小组训练（V12）：班内建组，成员移出即物理删除 |
| `task` | `clazz_id`、`group_id`（NULL=全班）、`rubric_json`、`status` | 任务发布；`group_id` 指定只发给某小组（V12） |
| `trial` | `task_id`、`student_id`、`script_text`、`audio_path`、`video_path`、`board_path`、`live_recording_path`、`pose_frames_json`、`status` | 一次试讲提交；音视频 / 板书截图 / 直播回放相对路径；`pose_frames_json` 为浏览器 MediaPipe 视频姿态关键点帧（V21） |
| `evaluation_report` | `trial_id`（唯一）、`total_score`、五维 JSON、`evaluator_type` | 评测报告；`evaluator_type` 取值 `RULE/ASR/POSTURE/LLM/HYBRID`（V11/V15） |
| `review` | `trial_id`、`teacher_id`、`score`、`comment`、`audio_path` | 教师文字/语音点评（V13） |
| `certificate` | `student_id`、`task_id`、`type`、`file_path` | 达标证书 |
| `question_bank` / `resource` | `subject`、`stage`、`type` | 题库与教学资源 |
| `classroom_session` | `trial_id`、`student_count`、`mode`、`script_json` | 虚拟课堂会话 |
| `student_behavior_event` | `session_id`、`student_no`、`behavior`、`payload_json` | 虚拟学生行为事件（仅追加） |
| `live_eval_record` | `user_id`、`trial_id`、`transcript`、`speech_score` / `posture_score` / `total_score`、`finished_at` | 课堂讲解实时评测历史（V17）；`trial_id` 非空时结果写回 `evaluation_report.media_analysis_json.liveEvaluation` |
| `shadowing_record` | `user_id`、`reference_text`、`transcript`、`cer`、`pronunciation_score` / `volume_score` / `intonation_score` / `fluency_score` / `total_score`、`chars_per_minute`、`feedback_json` | 跟读训练历史（V21）：逐句对比 / 音量 / 语调 / 语速评分与建议 |

### 3.3 字典与日志

| 表 | 关键字段 | 说明 |
|---|---|---|
| `sys_dict_type` / `sys_dict_item` | `dict_type`、`item_value` | 19 本字典；`evaluator_type` 含 `HYBRID`（V11） |
| `sys_log` | `event_id`、`log_type`、`log_level`、`module`、`duration_ms`、`instance_id`、`created_at` | 按 `created_at` 月度分区；`(event_id, created_at)` 唯一键保障 Redis Streams 至少一次投递幂等（V10） |
| `user_notification` | `user_id`、`type`、`title`、`content`、`link`、`biz_key`、`read_flag` | 站内通知（V19）；报告生成后推送薄弱项与训练建议，`biz_key` 保证同一试讲幂等不重复推送 |

## 4. 建模规范速览

详见 `docs/数据库设计规范.md`，要点：

1. 主键统一 `BIGINT AUTO_INCREMENT`，时间统一 `DATETIME`（`created_at` / `updated_at`），布尔用 `TINYINT(1)`；
2. 业务表带 `deleted TINYINT` 逻辑删除（关系表与只追加表除外）；
3. 结构化扩展字段用 MySQL 原生 `JSON`（如 `dimension_scores_json`、`rubric_json`）；
4. 枚举类取值统一放数据字典（`sys_dict_type` / `sys_dict_item`），不写数据库 `ENUM`；
5. 唯一约束与索引覆盖高频查询（如 `sys_log.idx_instance_created(instance_id, created_at)`、`sys_log.idx_type_level(log_type, log_level)`）；
6. 分区表 `sys_log` 的主键/唯一键必须包含分区键 `created_at`。
