# pytest 接口冒烟测试

依赖 `pytest` 与 `requests`，对运行中的后端做黑盒冒烟验证。

## 运行

```bash
pip install -r api-tests/requirements.txt
pytest -v api-tests/
```

默认连 `http://localhost:8080`、用 dev 种子账号 `admin / admin123` 登录（自动读取 `/api/v1/auth/captcha` 回显的 `debugCode` 填验证码，因此需 dev profile）。
写入型用例使用 `student / student123` 登录（提交试讲要求账号属于任务所在班级），并自动挑选一条尚未提交的任务；若该学生已提交全部可见任务会 skip。

## 用例

| 用例 | 说明 |
|---|---|
| `test_health` | `/actuator/health` 返回 `UP` |
| `test_tasks_page` | 登录后查询任务列表成功（`code=0`） |
| `test_trials_page` | 查询试讲列表成功 |
| `test_slow_stats` | 新增的慢接口统计接口返回 `p50/p95/p99/endpoints` |
| `test_unauthorized_rejected` | 未带令牌访问业务接口返回 401 |
| `test_submit_trial_and_report` | 提交试讲并查询报告（**默认跳过**，可能写入演示库，设 `SMOKE_WRITE=1` 启用） |

## 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `API_BASE_URL` | `http://localhost:8080` | 后端地址 |
| `SMOKE_USERNAME` | `admin` | 只读/日志用例登录账号（需 `task:read`/`trial:read`/`log:read`） |
| `SMOKE_PASSWORD` | `admin123` | 登录密码 |
| `SMOKE_STUDENT_USERNAME` | `student` | 写入型用例学生账号（需本班学生身份） |
| `SMOKE_STUDENT_PASSWORD` | `student123` | 学生账号密码 |
| `SMOKE_CAPTCHA_CODE` | — | 非 dev 环境验证码不自动回显时手工提供 |
| `SMOKE_WRITE` | — | 设为 `1` 时执行写入型用例 |

后端未启动时用例会自动 skip，不会产生连接失败的红叉。
