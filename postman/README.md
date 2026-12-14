# Postman / Apifox 接口集合

`ai-trial-platform.postman_collection.json` 是 Postman Collection v2.1 格式，可直接导入 Postman 或 Apifox（Apifox 支持导入 Postman Collection）。

## 使用步骤

1. 启动后端（默认 `http://localhost:8080`，dev profile）并确保已执行 `docs/init.sql` 或已跑过全部迁移（集合默认账号 `student / student123`，属于演示班级；`admin / admin123` 用于第 7 步）。
2. Postman：`File → Import` 选择本目录的 JSON；Apifox：项目设置 → 导入数据 → Postman。
3. 按集合内编号 **从 1 到 7 顺序 Send**：
   - `1. 获取图形验证码`：dev 环境响应含 `debugCode`，测试脚本会自动写入 `captchaId` / `captchaCode` 集合变量；非 dev 环境需打开图片手工填写 `captchaCode`（集合变量）；
   - `2. 账号密码登录`：自动把 `data.token` 写入 `token` 变量；
   - `3. 任务列表`：自动选择第一条**尚未提交**的任务（`myTrialId` 为空）作为 `taskId`；若全部已提交请先发布新任务或清理演示试讲；
   - `4. 提交试讲`：自动保存 `trialId`（必须是本班学生账号，`admin` 不在班级中会返回 1003）；
   - `5–6` 查询列表与报告；
   - `7` 慢接口统计需要 `log:read`：把集合变量 `username/password` 改为 `admin/admin123` 后重新执行 1→2→7（或直接用 admin 登录取得 token 写入 `token` 变量）。
4. 也可在集合变量里改 `baseUrl`、`username`、`password`。

## 对应关系

| 集合请求 | 后端接口 | 说明 |
|---|---|---|
| 获取图形验证码 | `GET /api/v1/auth/captcha` | 无需登录 |
| 账号密码登录 | `POST /api/v1/auth/login` | 需 captchaId + captchaCode |
| 任务列表 | `GET /api/v1/tasks` | 需 `task:read` |
| 提交试讲 | `POST /api/v1/trials` | 需 `trial:submit`，同步返回报告 |
| 试讲列表 | `GET /api/v1/trials` | 需 `trial:read` |
| 查看评测报告 | `GET /api/v1/reports/{trialId}` | 需 `report:read` |
| 慢接口统计 | `GET /api/v1/logs/slow-stats` | 需 `log:read`（管理员） |

## 在线接口文档

dev 环境启动后访问 Swagger UI：`http://localhost:8080/swagger-ui/index.html`（OpenAPI JSON：`/v3/api-docs`）。生产环境默认关闭，且安全配置限制仅本机回环可访问。
