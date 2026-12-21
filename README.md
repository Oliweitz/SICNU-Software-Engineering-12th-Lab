# 师范专业 AI 试讲台系统

> 软件工程课程设计 · 2024 级 · 选题：**师范专业 AI 试讲台系统**
> 当前工作区：迭代 0~3 核心业务闭环、迭代 4 达标证书/虚拟课堂/音视频上传回放、系统日志中心已落地 · 根工程单元测试 **307/307**（后端在线时另含 15 项接口契约，共 **322 项**）+ 独立评测服务 **4/4** + 网关 **7/7** 通过 · 日志可靠写入（Redis Streams）、本地 SenseVoice ASR 转写、**音视频上传/回放 + ASR 异步任务（V22）+ 报告轮询/自动重评测**与 **LlmEvaluator 可选语义评测**已落地 · 迭代 4 已全部完成 · 迭代 5 小组训练、教姿教态客观分析管线、薄弱项推荐、教师语音点评、认证状态 Redis 缓存、**Redis 业务热点缓存（防穿透/击穿/雪崩）与 Elasticsearch 全文检索（search_after 深分页）**、**Docker 全栈一键部署（Nginx 负载均衡双后端 + Redis + MySQL + ES）**、**配置 ENC 加密与 @DecryptField 参数解密校验**、**WebSocket 握手前置鉴权**、直播观摩、令牌版本、远程评测客户端、**独立评测服务 evaluation-service** 与 H5 响应式适配已落地 · 课堂讲解实时评测（实时语音 + MediaPipe 姿态）已落库并写回正式试讲报告，虚拟课堂行为汇总/薄弱项题库匹配/评分细则模板导入/资源附件上传下载已补齐 · **板书字迹整洁度分析、逐句建议与语音示范、薄弱项站内推送已补齐** · **直播观摩闭环（SRS 部署 + HMAC 推流鉴权 + 录制归档 + hls.js 播放）、视频姿态分析（浏览器 MediaPipe → 正式报告）与跟读训练（语音语调纠正）已补齐** · **2D 虚拟课堂场景（讲台视角/黑板/PPT/板书区）+ 语音实时互动、微服务阶段 3/4（Gateway + Nacos + TraceId + 扩容压测）已补齐，需求核对表 54/54 全部 ✅（3D 渲染不做）**

面向师范类专业学生的 AI 虚拟试讲训练与考核平台：用虚拟学生 + AI 多维度评测替代/辅助真实课堂试讲，
覆盖课前磨课、技能训练、教学评价、达标认证全流程。适用场景：微格教学、教师资格证面试训练、
教学技能大赛备赛、课堂实训。

## 技术栈

| 层次 | 选型 |
|---|---|
| 后端 | Spring Boot 4.2.1（Spring Framework 7 / Jackson 3）+ MyBatis-Plus 3.5.19 + Spring Security 7（JWT, jjwt 0.12.6） |
| 数据库 | MySQL 8.x（本工程在 8.0.45 上验证） |
| 缓存 / 消息队列 | Redis 6.2（项目专用 6380，AOF always；Redis Streams 消费组用于日志可靠写入；业务热点缓存 `HotDataCache` 支持 `CACHE_TYPE=redis`，含空值哨兵/互斥重建/TTL 抖动） |
| 全文检索 | Elasticsearch 9.5.7 + Spring Data Elasticsearch 6.2.1（`ai_trial_search` 索引；`cjk` 中文分词 / `multi_match` 相关性排序 / `search_after` 深分页；ES 不可用时自动降级数据库 LIKE） |
| 语音识别 | 本地 SenseVoiceSmall（int8）+ sherpa-onnx Node sidecar（127.0.0.1:8765，CPU 推理） |
| 文件存储 | 本地磁盘（默认）或 MinIO 对象存储（`common/storage/StorageService` 接口，`storage.type` 切换；上传后 FFmpeg 转码 MP4/WAV） |
| 实时通信 | Spring WebSocket（虚拟课堂文字事件流） |
| 前端 | Vue 3 + Vite + Element Plus + Pinia + Axios + ECharts（登录/注册/找回密码/工作台/用户权限管理已落地） |
| 构建 | Maven 3.9.x / JDK 17 编译目标（21、24 等更高版本同样兼容）/ JUnit 5 |
| 工程约束 | Spotless（Google Java Format AOSP，4 空格）+ EditorConfig + commit-msg 钩子 |

架构选型与延后项管理详见 [docs/技术方案.md](docs/技术方案.md) 第 3 节。

## 文档导航

本工程文档**各自承担不同的权威角色**，改代码前请先确认改哪一份：

| 文档 | 内容 | 权威性 |
|---|---|---|
| [技术方案.md](docs/技术方案.md) | 需求分析／架构／数据库摘要／评测引擎／接口／系统日志／迭代计划 | 需求与架构的**唯一权威源** |
| [数据库设计规范.md](docs/数据库设计规范.md) | 命名／类型／索引／约束／字符集／注释／逻辑删除 / 变更流程 / **数据字典** | 数据库设计的**唯一权威源** |
| [init.sql](docs/init.sql) | 建库建表 + 种子数据（含**数据字典**两表及其取值） | **表结构与枚举取值的唯一权威源** |
| [migration/](docs/migration/) | 已有数据环境的增量变更脚本（V2 已合并至 `init.sql`；V3 RBAC；V4 认证字段；V5 用户级权限覆盖；V6 模拟 IdP 与身份绑定；V7 系统日志与 `log:read`；V8 虚拟课堂；V9 日志分区/实例/导出权限；V10 日志事件幂等键 `event_id`；V11 评测引擎类型 `HYBRID`；V12 小组训练 `clazz_group` / `task.group_id`；V13 语音点评 `review.audio_path`；V14 令牌版本 `token_version`；V15 评测引擎列注释同步；V16 试讲/批阅/证书唯一约束；V17 课堂讲解实时评测记录 `live_eval_record`；V18 STUDENT 补授 `clazz:read`；V19 板书截图 `trial.board_path`、逐句建议 `evaluation_report.sentence_feedback_json`、站内通知 `user_notification`；V20 板书字迹教师评分 `review.board_score` / `board_comment`；V21 直播回放 `trial.live_recording_path`、视频姿态关键点 `trial.pose_frames_json`、跟读训练记录 `shadowing_record`） | 增量变更记录 |
| [数据模型与ER图.md](docs/数据模型与ER图.md) | 27 张表总览、Mermaid ER 图、核心表字段与建模规范速览 | 数据模型可视化说明 |
| [数据库性能与同步调研.md](docs/数据库性能与同步调研.md) | 核心查询真实 EXPLAIN、InnoDB/MyISAM、B+树/聚簇/覆盖索引、binlog/Canal/DataX 同步方案 | 数据库性能与演进调研 |
| [课堂讲解实时评测.md](docs/课堂讲解实时评测.md) | 浏览器实时语音分段识别 + MediaPipe 姿态关键点 → 复用 AsrClient/CER/PostureMetrics 的实时评测与汇总报告 | 课堂讲解实时评测说明 |
| [postman/](postman/README.md)、[jmeter/](jmeter/README.md)、[api-tests/](api-tests/README.md) | Postman 集合、JMeter 核心链路脚本、pytest 接口冒烟与运行说明；dev 环境另提供 Swagger UI `/swagger-ui/index.html` | 接口测试工具链 |
| [认证与授权设计.md](docs/认证与授权设计.md) | 登录流程、四种登录方式、验证码、注册/找回密码、统一提示、独立模拟 IdP、CAS 与 RBAC | 认证与授权的**实现与验收说明** |
| [代码规范.md](docs/代码规范.md) | Java 分层／命名／异常日志／SQL／前端／测试规范 | 编码规约 |
| [Git工作流与提交规范.md](docs/Git工作流与提交规范.md) | 分支模型／提交信息／评审流程／常见问题 | 协作规约 |
| [环境配置.md](docs/环境配置.md) | 环境准备、组件安装、常见问题排查 | 环境说明 |
| [demo/答辩演示脚本.md](docs/demo/答辩演示脚本.md) | 8 分钟演示主线（逐句建议 / 板书字迹评分 / 薄弱项推送）、兜底话术与常见提问 | 演示与答辩说明 |
| [demo/seed-demo.sql](docs/demo/seed-demo.sql) | 演示种子数据（一条已评测试讲 + 批阅 + 通知，幂等可重复执行） | 演示数据脚本 |
| [直播接入方案.md](docs/直播接入方案.md) | SRS 部署、推流/观看地址、降级口径与已知限制 | 直播接入说明 |
| [微服务拆分方案.md](docs/微服务拆分方案.md) | 模块化单体的拆分路线、evaluate-service 契约与阶段计划（含实施状态） | 微服务演进论证 |
| [本地ASR接入指南.md](docs/本地ASR接入指南.md) | SenseVoice sidecar、模型下载、接口与权限、验证步骤 | ASR 接入说明 |
| [日志与审计部署指南.md](docs/日志与审计部署指南.md) | Redis Streams 可靠写入、消费组重试、死信、分区与指标 | 日志运维说明 |
| [缓存与全文检索设计.md](docs/缓存与全文检索设计.md) | Redis 热点缓存（穿透/击穿/雪崩、事务后失效、版本号同步）与 Elasticsearch 全文检索（映射/分词/相关性/search_after/索引一致性/降级） | 缓存与全文检索**实现与答辩说明** |
| [系统部署与安全增强.md](docs/系统部署与安全增强.md) | Docker 全栈部署（MySQL/Redis/ES/双后端/Nginx 负载均衡/一键脚本）、ENC 配置加密、`@DecryptField` 参数解密校验、WebSocket 握手前置鉴权、验证结论 | 部署与安全增强**操作与答辩说明** |
| [binlog数据恢复手册.md](docs/binlog数据恢复手册.md) | MySQL binlog（ROW+FULL）行级精准恢复 + 整库时间点回放、`scripts/binlog-recover.ps1` 用法与演练步骤 | 数据恢复运维手册 |

> **摘要与权威源的关系**：技术方案 §5 是表结构的**摘要**——允许不完整，**不允许与 `init.sql` 矛盾**。
> 凡摘要中出现的字段，必须真实存在于 `init.sql`。
>
> **枚举取值只有一处权威源**：全项目字典型列（`subject` / `stage` / `major` / `grade` / `status` / `mode` / `type` …）
> 的取值登记在数据字典表 `sys_dict_type` / `sys_dict_item`（种子数据在 `init.sql`），
> 业务表的列 `COMMENT` **只写字典编码、不再罗列取值**。设计说明见 [数据库设计规范.md §12](docs/数据库设计规范.md)。

## 快速开始

> ⚠️ **`docs/init.sql` 开头是 `DROP DATABASE IF EXISTS ai_trial_platform`，重跑会清空同名库的全部数据。**
> 它只用于**全新环境初始化**；库已建好时不要重跑。动手前先确认库是否存在：
> `mysql -u root -p -e "SHOW DATABASES LIKE 'ai_trial_platform';"`

```bash
# 0. 启动 MySQL 8（停用抢占 3306 的禅道 mysqlzt、把 bind-address=127.0.0.1 持久化进 my.ini、
#    启动 MYSQL80 并复验仅监听回环；自动请求 UAC 提权。仅检查可加 -VerifyOnly）
powershell -ExecutionPolicy Bypass -File scripts/start-mysql.ps1

# 1. 初始化数据库（仅首次，需 MySQL 8.x）
mysql -u root -p < docs/init.sql
#    已有 V21 数据库只执行增量，切勿重跑 init.sql：
#    mysql -u root -p ai_trial_platform < docs/migration/V22__asr_task.sql

# 2. 配置数据库密码（必须设置，配置中已无弱口令默认值，详见 docs/环境配置.md 第 3.1 节）
#    Git Bash / Linux / macOS：
export DB_PASSWORD=你的密码
#    Windows 用户级环境变量（之后新开的终端自动生效）：
#    [Environment]::SetEnvironmentVariable("DB_PASSWORD","你的密码","User")

# 3. 启动项目专用 Redis（6380，AOF；另开一个终端，保持运行）
powershell -ExecutionPolicy Bypass -File scripts/start-redis.ps1
#    未启动 Redis 也能起服务，但日志会退化为「同步直写 DB」并在日志中告警

# 3.1 启动 Elasticsearch（全文检索，127.0.0.1:9200；未启动时 /api/v1/search 自动降级数据库 LIKE）
powershell -ExecutionPolicy Bypass -File scripts/start-es.ps1

# 4. 启动后端（8080；演示 Redis 共享缓存 / 热点缓存请先设置 CACHE_TYPE=redis）
#    PowerShell: $env:CACHE_TYPE="redis" 或 Git Bash: export CACHE_TYPE=redis
export CACHE_TYPE=redis
mvn spring-boot:run

# 5. 健康检查
curl.exe http://localhost:8080/actuator/health

# 6. （可选）本地 ASR：首次需安装依赖并下载 SenseVoice 模型（约 241MB）
cd asr-service
npm install
npm run download-models
powershell -ExecutionPolicy Bypass -File start-asr.ps1
#    另开终端，默认监听 127.0.0.1:8765

# 7. 启动前端（5173，另开一个终端）
cd frontend
npm install
npm run dev
# 浏览器访问 http://localhost:5173
```

### Docker 全栈一键部署（答辩推荐）

需要 Docker Desktop 已启动；一条命令构建并启动 MySQL + Redis + Elasticsearch + 双后端 + Nginx（含负载均衡/动静分离）：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/docker-up.ps1
# 访问 http://localhost:8080 （本地 8080 被占用可加 -Port 18080）
# 查看负载均衡：多次请求并观察 X-Upstream 响应头在 backend-1 / backend-2 间交替
# 停止：powershell -ExecutionPolicy Bypass -File scripts/docker-down.ps1
```

详见 [docs/系统部署与安全增强.md](docs/系统部署与安全增强.md)。

> **可选增强（不影响启动）**：
> ① 安装 FFmpeg 后，上传的音视频会异步转码——视频统一转 H.264/AAC MP4（Safari 也能回放），音频转 16kHz WAV（供 ASR 与音量评测）；未安装时自动跳过并保留原文件。
> ② 如需对象存储，启动 MinIO 后设置 `STORAGE_TYPE=minio`、`MINIO_ENDPOINT`、`MINIO_ACCESS_KEY`、`MINIO_SECRET_KEY`（可选 `MINIO_BUCKET`，默认 `ai-trial`，不存在会自动创建）；默认仍使用本地磁盘。
> ③ Redis 缓存策略见 [缓存与全文检索设计.md](docs/缓存与全文检索设计.md)：`CACHE_TYPE=redis` 时图形验证码/验证码冷却走 Redis 共享，字典（静态热点）与题库/资源分页（查询热点）走 `HotDataCache`（空值防穿透、互斥锁防击穿、TTL 抖动防雪崩、写后版本/键失效）；全文检索页面 `/search`（顶部「全文检索」入口）基于 Elasticsearch，索引随题库/资源写操作增量同步并定时对账，ES 不可用时自动降级数据库 LIKE。

**演示账号（仅 dev 自动创建，生产必须关闭 `auth.seed.enabled` 并修改密码）**：

| 账号 | 密码 | 角色 | 手机号 | 邮箱 |
|---|---|---|---|---|
| admin | admin123 | 管理员 | 13900000000 | admin@example.com |
| teacher | teacher123 | 教师 | 13900000001 | teacher@example.com |
| student | student123 | 师范生 | 13900000002 | student@example.com |

模拟统一身份认证使用**另一套独立学校账号**（与本地账号密码无关，仅 dev 种子）：

| 模拟学校账号 | 密码 | 绑定本地账号 | 本地角色 |
|---|---|---|---|
| 20240001 | school123 | student | 师范生 |
| T0001 | school123 | teacher | 教师 |
| admin001 | school123 | admin | 管理员 |

登录方式：账号密码（图形验证码）、手机短信验证码、邮箱验证码、统一身份认证（独立模拟 IdP）。
开发环境验证码会打印到后端日志，并随接口响应返回 `debugCode`，方便联调；生产必须关闭
`auth.code.expose-in-response` / `auth.captcha.expose-in-response`。

> **本机若安装了禅道**：其自带的 MariaDB 服务 `mysqlzt` 会占用 3306，导致项目 MySQL 8（`MYSQL80`）无法启动。
> 直接使用上面第 0 步的 `scripts/start-mysql.ps1`（会自动停 `mysqlzt`、启动 `MYSQL80` 并复验 `bind-address=127.0.0.1`，
> 避免监听地址被重置回 `0.0.0.0`）。详见 [docs/环境配置.md](docs/环境配置.md) 3.1 节。

> **PowerShell 用户注意两处语法差异**：① PowerShell 不支持 `<` 输入重定向
> （报「`<`运算符是为将来使用而保留的」），第 1 步改用 mysql 客户端内置的 `source`：
> `mysql -u root -p -e "source docs/init.sql"`；② PowerShell 里 `curl` 是 `Invoke-WebRequest`
> 的别名，第 4 步请用 `curl.exe`。

> **数据库密码不对的典型症状**：启动日志一切正常，但 `/actuator/health` 卡满 30 秒后返回
> `"db":{"status":"DOWN"}`——那是 HikariCP 的连接超时，真正的原因 `Access denied for user 'root'@'localhost'`
> 只藏在 health 端点里，启动日志看不到。改完密码要**完全重启终端/IDEA**才生效（环境变量在进程启动时读取一次）。

> **`init.sql` 无需额外字符集参数**——脚本开头已 `SET NAMES utf8mb4`，
> 这是为了修正 Windows 中文环境下 mysql 客户端默认 `character_set_client=gbk` 导致的中文乱码与 `ERROR 1366`。
> 手工执行其他含中文的 SQL 时，请显式加 `--default-character-set=utf8mb4`（查询同理，否则中文显示为乱码）。

> 未安装 MySQL 也能先启动服务（连接池懒初始化），访问数据库接口时才报错。
> 详细环境准备见 [docs/环境配置.md](docs/环境配置.md)。

## 常用命令

```bash
mvn test                # 运行单元测试（根工程当前 274/274；后端在线时另含 15 项接口契约共 289 项）
mvn -f evaluation-service/pom.xml verify   # 独立评测服务测试与打包
mvn -f evaluation-service/pom.xml spotless:check   # 评测服务格式检查（CI 使用）
cd frontend && npm run build   # 前端类型检查 + 生产构建
mvn package             # 打包可执行 jar
mvn spotless:apply      # 提交前格式化代码（必做）
mvn spotless:check      # 检查格式是否合规（CI 使用）
```

## 项目结构

```
软件工程项目/
├── pom.xml                        # Maven 工程（依赖版本统一声明）
├── README.md                      # 本文档
├── .editorconfig / .gitattributes / .gitignore
├── .gitmessage                    # 提交信息模板
├── .githooks/commit-msg           # 提交信息格式校验钩子
├── docs/                          # 全部设计文档（交付物）
│   ├── 技术方案.md                 # 需求/架构/数据库/接口/迭代计划
│   ├── 数据库设计规范.md            # 命名/类型/索引/注释/逻辑删除规约（权威）
│   ├── 环境配置.md                 # 环境准备与常见问题
│   ├── 代码规范.md                 # Java/前端/SQL 编码规范
│   ├── Git工作流与提交规范.md       # 分支模型/提交信息/评审流程
│   ├── 微服务拆分方案.md            # 模块化单体的微服务演进路线（论证）
│   ├── 认证与授权设计.md            # 四种登录方式/验证码/注册找回/独立模拟 IdP/RBAC
│   ├── migration/                 # 增量变更（V3 RBAC；V4 手机/邮箱；V5 用户级权限；V6 模拟 IdP；V7 系统日志；V8 虚拟课堂；V9 日志分区；V10 日志幂等键；V11 评测引擎类型；V12 小组训练；V13 语音点评；V14 令牌版本；V15 列注释同步；V16 唯一约束；V17 实时评测记录；V18 clazz:read；V19 板书/逐句/通知；V20 板书字迹评分；V21 直播回放/姿态帧/跟读记录）
│   └── init.sql                   # 建库建表脚本 + 种子数据（表结构与枚举取值权威源）
├── docs/screenshots/              # 迭代演示记录归档（命名规范与 25 项清单见目录内 README）
├── reports/weekly/                # 实施周报（按 git 提交记录生成，见目录内 README）
├── asr-service/                   # 本地 SenseVoice ASR sidecar（Node + sherpa-onnx，127.0.0.1:8765）
│   ├── server.js                  # /health 与 /transcribe（Bearer 鉴权）
│   ├── download-models.ps1        # 下载/校验 SenseVoice int8 + Silero VAD
│   └── start-asr.ps1              # 启动 sidecar
├── evaluation-service/            # 独立评测服务（微服务拆分阶段 1，Spring Boot 8081，无业务库）
│   ├── pom.xml                    # 独立 Maven 模块，复用根工程 evaluate/asr/storage 源码
│   ├── src/main/java/com/example/evaluationservice/  # 评测 HTTP 接口、令牌过滤器、TraceId 过滤器、Nacos 注册、独立启动类
│   └── README.md                  # 启动、令牌与共享存储联调说明
├── gateway-service/               # API 网关（微服务拆分阶段 3，Spring Cloud Gateway 8089）
│   ├── src/main/java/com/example/gatewayservice/  # 路由表、Nacos 发现/配置客户端、TraceId+路由过滤、动态限流、/gateway/info
│   └── README.md                  # 网关启动、路由、配置热更新与联调说明
├── deploy/redis/                  # 项目专用 Redis 6380 配置（AOF always）
├── deploy/srs/                    # SRS 6 直播流媒体部署（srs.conf + docker-compose.yml：RTMP 1935 / API 1985 / HLS 8088；www/ 为公网观看页）
├── deploy/nacos/                  # Nacos 2.3.2 单机部署（注册/发现 + 配置中心，8848）
├── perf/evaluation-scale-bench.mjs  # 评测服务扩容基准（经网关 1 实例 vs 2 实例 P95/吞吐）
├── scripts/                       # start-redis / start-srs / start-nacos / start-live-tunnel 及对应 stop 脚本
├── frontend/                      # Vue 3 前端（认证 + 班级/任务/试讲/报告/题库/批阅/统计 + 管理员日志）
│   ├── src/api/                   # axios 实例 + 认证/权限/班级/任务/试讲/题库/批阅/统计/字典/日志接口
│   ├── src/stores/auth.ts         # 登录态与权限（Pinia + localStorage）
│   ├── src/router/                # 路由与登录守卫
│   └── src/views/                 # Login / Register / ForgotPassword / SsoCallback / Home /
│                                  # Classes / Tasks / TrialSubmit / Trials / ReportDetail /
│                                  # Resources / Reviews / Stats / Certificates /
│                                  # Classroom / Profile / UserPermissions / SystemLogs /
│                                  # LiveLectureEval / Shadowing
├── src/main/java/com/example/
│   ├── Application.java           # 启动类
│   ├── common/                    # 统一响应 Result / 异常 / 分页 / 错误码 / 脱敏工具 / 角色枚举
│   │   └── storage/               # 文件存储抽象：StorageService + Local/MinIO 实现 + FFmpeg 转码
│   ├── config/                    # Security / AuthProperties / DataInitializer / MyBatis-Plus / CORS / Async / Jackson
│   ├── security/                  # JWT 工具 / 认证过滤器（加载 RBAC 权限）/ 登录用户上下文
│   └── module/                    # 业务域分包，19 个模块
│       ├── asr/                   # 本地语音转写接口（SenseVoice sidecar 客户端）
│       ├── dict/                  # 数据字典：全项目枚举取值的权威源（只读接口已实现）
│       ├── user/                  # 用户与认证：登录/注册/验证码/CAS/RBAC/个人资料
│       ├── clazz/                 # 班级、课程、成员关系（迭代 1，已实现）
│       ├── task/                  # 试讲任务发布与领取（迭代 2，已实现）
│       ├── trial/                 # 试讲提交 + 音视频上传/回放 + 重评测 + 视频姿态帧（迭代 2/5，已实现）
│       ├── evaluate/              # ⭐ AI 评测引擎：契约 + 加权聚合 + Rule/Asr/Volume/Posture/Llm 评测器 + PitchMetrics
│       ├── report/                # 评测报告查询（迭代 2，只读不计算）
│       ├── log/                   # 系统日志：AOP 采集 + 管理员查询 / 导出 + TraceId
│       ├── review/                # 教师批阅：评分、文字/语音点评、板书字迹评分（迭代 3/5，已实现）
│       ├── notification/          # 站内通知：薄弱项主动推送与已读状态（迭代 5，已实现）
│       ├── live/                  # 直播观摩：推流令牌鉴权、SRS hooks、直播状态、录制归档（迭代 5，已实现）
│       ├── liveeval/              # 课堂讲解实时评测：实时语音 + MediaPipe 姿态（迭代 5，已实现）
│       ├── shadowing/             # 跟读训练：ASR/CER/音量/语调/语速评分与历史（迭代 5，已实现）
│       ├── resource/              # 题库、教案/板书/评分细则模板（迭代 3，已实现）
│       ├── stats/                 # 班级看板、排行、进步曲线、成绩导出（迭代 3，已实现）
│       ├── cert/                  # 达标证书：自动判定、HTML 生成与下载（迭代 4，已实现）
│       ├── classroom/             # 虚拟课堂：会话/行为事件 + WebSocket 实时流（迭代 4，已实现）
│       └── demo/                  # Kafka + Flink 实时学情演示（可选 profile，迭代 5）
├── src/main/resources/
│   ├── application.yml            # 公共配置
│   ├── application-dev.yml        # 开发环境（默认）
│   ├── application-prod.yml       # 演示/生产环境模板
│   ├── logback-spring.xml         # 控制台 + 滚动文件（logs/app.log / logs/error.log）
│   └── mapper/                    # MyBatis XML（迭代 1 起）
└── src/test/java/com/example/     # 单元测试，与主结构同包镜像
    ├── ApplicationSmokeTest.java
    ├── common/                    # Result / PageResult / BizException / MaskUtil
    ├── module/user/               # 图形验证码 / 短信邮箱验证码 / 登录锁定 / 权限覆盖 / 密码强度
    ├── module/evaluate/           # Dimension / EvaluationEngine / RuleEvaluator
    ├── module/log/                # 日志脱敏 / Excel 导出冒烟 / 事件编解码
    └── security/                  # JWT / 前端原始 HTML 渲染守卫
```

## 当前进度

| 内容 | 状态 |
|---|---|
| 工程骨架、统一响应/异常/分页 | ✅ 完成 |
| 三份规范（代码/数据库/Git）+ 环境文档 | ✅ 完成 |
| `init.sql` 建库建表 + 种子数据 | ✅ 完成（已在 MySQL 8.0.45 实跑并二次重跑验证） |
| **数据字典**（枚举取值收口到 `sys_dict_item`） | ✅ 完成并已落库（`init.sql` + 规范 §12；原 `V2__data_dict.sql` 已合并至 `init.sql`；实库 110 列逐项比对一致） |
| 业务模块骨架（13 个域） | ✅ 完成 |
| **登录与 RBAC 权限**（`sys_role` / `sys_permission` / `sys_user_role` / `sys_role_permission`） | ✅ 完成（JWT 登录、权限码鉴权、角色授权接口；表数 12 → 16） |
| **用户级权限覆盖**（`sys_user_permission` + 字典 `user_perm_effect`） | ✅ 完成（管理员按用户额外授予 GRANT / 单独收回 DENY；角色基线不受影响；表数 16 → 17） |
| **独立模拟 IdP**（`mock_sso_account` / `sys_user_identity` + 字典 `identity_provider`） | ✅ 完成（学校账号与本地账号分离、HttpOnly 登录态、免密继续/切换账号、外部身份绑定；表数 17 → 19） |
| **完整认证体系**（密码/短信/邮箱/统一认证、图形验证码、注册、找回密码） | ✅ 完成并已通过浏览器 E2E（2026-11-09、2026-11-17）；`sys_user` 新增 `phone` / `email`（V4） |
| **最小前端登录体系**（Vue 3） | ✅ 完成（登录/注册/找回密码/SSO 回调/工作台/用户权限管理 + 路由守卫 + 401 跳转） |
| **AI 评测引擎地基** | ✅ 完成（Dimension / Evaluator / EvaluationEngine） |
| **RuleEvaluator 规则评测** | ✅ 完成（内容 / 表达 / 互动 / 板书 / 时间五维规则，问题与建议可解释） |
| **班级/课程管理**（迭代 1） | ✅ 完成（clazz 模块 + `Classes.vue`；建班、成员维护、按角色裁剪可见范围） |
| **个人资料与字典接口**（迭代 1） | ✅ 完成（`UserController` / `DictController`；注册页专业/年级改为字典驱动） |
| **后台管理：用户管理与字典维护**（迭代 3 补全，2026-12-15） | ✅ 完成（`GET/POST/PUT/DELETE /api/v1/users` 用户分页·新建·编辑·重置密码·改角色·删除，`user:read`/`user:manage`；`/api/v1/dicts` 类型与字典项增删改 + 启停，`dict:read`/`dict:manage`；前端 `UserManage.vue` / `DictManage.vue` 与 `/admin/users`、`/admin/dicts` 路由） |
| **任务发布与领取**（迭代 2） | ✅ 完成（task 模块 + `Tasks.vue`；按班级发布、评分权重与知识点配置） |
| **试讲提交与报告**（迭代 2） | ✅ 完成（trial/evaluate/report + `ReportDetail.vue` 维度雷达图；规则引擎产出五维，教姿教态由姿态管线或自评回退补齐） |
| **系统日志中心**（横切） | ✅ 完成（`sys_log` + AOP + TraceId + `SystemLogs.vue`；`log:read` 查询 / `log:export` 导出；访问审计与实例标识） |
| **日志运维与合规**（横切） | ✅ 完成（V9 月度分区 + 180 天保留自动清理、`instance_id` 多机区分、PII 兜底脱敏、登录失败/ERROR 激增 webhook 告警、异步 MDC/优雅关闭/指标；见《日志与审计部署指南》） |
| **日志可靠写入**（2026-12-08） | ✅ 完成（Redis Streams 消费组 + AOF always + `event_id` 幂等 + pending 重试/死信 + Redis 故障直写 DB 熔断；V10 迁移；见《日志与审计部署指南》） |
| **本地 ASR 转写接口**（2026-12-08） | ✅ 完成（SenseVoice int8 sidecar，`POST /api/v1/asr/transcribe`；已接入试讲评测链路；见《本地ASR接入指南》） |
| **认证状态可切 Redis**（迭代 5，2026-12-08） | ✅ 完成（`common/cache/CacheStore`：`memory` 默认 / `redis` 多实例共享，已接管图形验证码、短信邮箱验证码、登录失败计数；`CACHE_TYPE=redis` 切换；5 项缓存单测） |
| **直播观摩闭环 + 虚拟课堂一键开播**（迭代 5 补全，2026-12-20） | ✅ 完成（`GET /api/v1/trials/{id}/live` 返回 HLS 观看地址、直播中状态（SRS API）、录制回放地址、`whipUrl` 与 `watchUrl`，推流地址仅本人且带 HMAC 临时令牌；**虚拟课堂新增「课堂直播（浏览器一键开播）」面板**：`Classroom.vue` 用 WebRTC WHIP 直推摄像头/麦克风到 SRS（`rtc_to_rtmp` 转封装为 HLS/DVR，UDP+TCP 8000），无需 OBS/ffmpeg，面板含预览、计时、观看页地址复制与停止归档；SRS `on_publish` 回调校验令牌放行/拒绝，`on_dvr` 把 MP4 录制归档进存储并写回 `trial.live_recording_path`（V21），`GET /trials/{id}/live-recording` 支持 Range 回放；`deploy/srs/`（srs.conf + docker-compose + www 观看页）与 `scripts/start-srs.ps1` / `start-live-tunnel.ps1` 一键部署/公网访问；前端 Safari 原生 HLS / Chrome·Edge·Firefox 用 hls.js 播放；`app.live.enabled=false` 时仍降级为回放 + 文字点评；见《直播接入方案》） |
| **虚拟课堂 2D 场景 + 语音实时互动**（迭代 5 补全，2026-12-20，需求 2.2/2.4/T11） | ✅ 完成（`Classroom.vue` 新增「2D 课堂场景 · 讲台视角」：黑板 + 可编辑板书区（本机持久化）、PPT 展示区（封面 / 知识点 / 课堂环节翻页）、教师讲台与当前环节；WebSocket 新增 `CALL_ON_STUDENT` / `DISCIPLINE` / `STUDENT_ANSWER`：举手快捷请答 / 点选座位请回答（规则模板生成虚拟学生回答，`ClassroomInteractionReplies`）+ 浏览器语音合成 TTS 播报 + 纪律提醒重置专注并落库 + 教师语音输入（Web Speech API）；不做 3D 渲染） |
| **微服务阶段 3/4：Gateway + Nacos + TraceId + 扩容**（2026-12-20，技术要求 T1） | ✅ 完成（`gateway-service` Spring Cloud Gateway 8089：`/api/v1/evaluations/**`→评测服务、`/api/**` 与 `/ws/**`→单体；Nacos 2.3.2 注册/发现（单体与评测服务 `NACOS_ENABLED=true` 注册临时实例+4s 心跳，网关 2s 刷新轮询，无实例回退静态兜底）；配置中心 `gateway-service.properties` 3s 热更新 + `rateLimit.evaluation.qps` 动态限流 429；`X-Trace-Id`/`traceparent` 网关→单体→评测服务全链路透传；单体 `evaluation.remote.*` 与评测服务 `evaluation.service.*` Prometheus 指标；评测服务零业务库连接；`perf/evaluation-scale-bench.mjs` 实测 1→2 实例 P95 下降约 12%~20%、吞吐提升约 13%~16%；见《微服务拆分方案》§3.6/§3.7） |
| **改密后旧令牌失效**（安全加固，2026-12-08） | ✅ 完成（`sys_user.token_version` + JWT claim `tv`，过滤器每请求比对，改密/重置密码即 401；V14 迁移） |
| **H5 响应式适配**（迭代 5，2026-12-08） | ✅ 完成（统一 sm≤640 / md≤900 / lg≤1200；18/18 页面 + 关键组件适配，13 处表格滚动容器，弹窗/抽屉宽度兜底，窄屏 320/375/900 无横向溢出） |
| **评测调用抽象 + 独立评测服务（微服务阶段 0/1/2）**（迭代 5，2026-12-20） | ✅ 完成（`EvaluationClient` 本地实现默认、`RemoteEvaluationClient` 远程调用 + 超时 + **失败自动回退本地规则评测**；`app.evaluate.remote.*` 开关；`evaluation-service` 独立模块暴露 `POST /api/v1/evaluations`，不连业务库、支持 `X-Evaluation-Token` 与 `/actuator/health`；修复 `app.evaluate.remote` YAML 前缀错位，新增真实 HTTP 令牌/小写维度契约测试） |
| **试讲音视频上传与回放**（迭代 5，2026-12-08） | ✅ 完成（`POST /api/v1/trials/{id}/media` 上传、`GET .../media/{kind}` 鉴权播放；扩展名白名单 + 音频 20MB / 视频 200MB + 路径穿越防护；`Trials.vue` 音视频抽屉） |
| **媒体下载与账号治理缺陷修复**（2026-12-16） | ✅ 完成（`MediaStreamWriter` + `HttpRangeSupport`：音视频/语音点评/资源附件统一下载出口，支持 200/206/416 与 `Accept-Ranges`，`Content-Disposition` 按 UTF-8 编码中文名并加 `nosniff`；新增 `POST /users/{id}/restore` 恢复逻辑删除用户、`includeDeleted` 分页；`clazz:read` 补授学生并由 `ClazzController` 真正校验（V18 增量脚本）；CORS 白名单抽为 `app.cors.allowed-origin-patterns` 可配） |
| **端内录制 + 画中画合成**（迭代 5 补全，2026-12-16） | ✅ 完成（`TrialRecorder.vue`：摄像头 + 麦克风采集，canvas 合成「人像小窗 / 左右分屏 / 仅人像 / 仅屏幕」四布局，支持屏幕共享与板书白板，MediaRecorder 输出 WebM、10 分钟上限、上传进度与失败重试；`TrialSubmit.vue` 提供「上传文件 / 在线录制」双路径；需 HTTPS 或 localhost，Safari 请走文件上传） |
| **板书字迹整洁度客观分析**（迭代 5 补全，2026-12-15） | ✅ 完成（`POST /api/v1/trials/{id}/media?kind=board` 上传板书截图；`BoardImageAnalyzer` 计算清晰度 / 墨迹占比 / 行整齐度，`BoardEvaluator` 与规则分按 40:60 合成板书维度；报告页可补传截图并一键重评测） |
| **逐句建议 + 语音示范片段**（迭代 5 补全，2026-12-15） | ✅ 完成（`SentenceFeedbackAnalyzer` 逐句检查口头禅 / 长句 / 转写偏差，落库 `evaluation_report.sentence_feedback_json`；报告页展示逐句建议与示范话术，并用浏览器语音合成朗读） |
| **薄弱项主动推送**（迭代 5 补全，2026-12-15） | ✅ 完成（`user_notification` + `WeaknessNotificationFactory`：评测后低于 80 分的维度生成站内通知，顶栏红点与通知面板，按 `biz_key` 幂等不重复推送；V19 迁移） |
| **普通话 ASR 评测链路**（迭代 5，2026-12-08；异步化 2026-12-20） | ✅ 完成（上传 → 持久化 ASR 任务（V22）→ SenseVoice 后台转写 → 自动重评测 → 字错率 CER → 教学表达维度权重 40 加权；`media_analysis_json` 留痕，`evaluator_type` 记 `ASR`/`HYBRID`；前端 2 秒轮询，支持失败重试和重启恢复） |
| **音量客观评测**（迭代 5，2026-12-16） | ✅ 完成（`VolumeMetrics` 按 50ms 分帧计算响度/稳定性/削波/停顿 → `VolumeEvaluator` 以权重 20 并入教学表达；指标落 `media_analysis_json.volume`，报告页展示平均响度、起伏与停顿占比；非 16bit PCM WAV 或无人声时回退自评量表） |
| **服务端转码 + MinIO 对象存储**（迭代 5，2026-12-16） | ✅ 完成（`MediaTranscodeService` 异步 FFmpeg：视频 → H.264/AAC MP4 + `+faststart` 解决 Safari 无法回放 WebM，音频 → 16kHz 单声道 WAV 供 ASR/音量分析；产物与原文件同目录同名，旁路探测无需加字段；`MinioStorageService` 支持 `storage.type=minio`，回放/转码按需缓存到本地；未安装 FFmpeg 时自动跳过，功能不阻断） |
| **板书字迹教师评分**（迭代 5，2026-12-16） | ✅ 完成（`review.board_score` / `board_comment`（V20 迁移）：字迹工整度由教师批阅时单独打分并可留空；`ReviewCreateRequest` 校验 0~100 与 500 字评语，`ReviewVO` 回传；批阅弹窗、学生点评列表与报告页三处展示） |
| **ASR 慢任务异步化**（2026-12-20，V22） | ✅ 完成（`POST/GET /api/v1/trials/{id}/asr-task` + 独立有界线程池；相同音频幂等复用、失败重试、已有文本复用、音频替换隔离、重启恢复；`re-evaluate` 保留给视频/板书/姿态，不再同步转写；见技术方案 §6.4） |
| **教师语音点评**（迭代 5，2026-12-08） | ✅ 完成（`review.audio_path` + `POST /reviews/{id}/audio` 上传、`GET /reviews/{id}/audio` 鉴权播放；文字与语音点评并存；`Reviews.vue` 上传与播放） |
| **课堂氛围音**（迭代 5，2026-12-08） | ✅ 完成（`useAmbientSound` 用 Web Audio 合成教室底噪：白噪声循环 + 低通 + 低频层，可开关/调音量，无外部素材；`Classroom.vue` 工具栏接入） |
| **大模型语义评测（可选）**（2026-12-08） | ✅ 完成（`LlmEvaluator` + `evaluate.llm.*` 开关；OpenAI 兼容接口，内容/表达/互动三维低权重加权，失败自动回退规则分） |
| **教姿教态评测管线 + 视频姿态分析**（迭代 5，2026-12-08 / 补全于 2026-12-20） | ✅ 完成（`PostureMetrics` 直立度/走动/手势/朝向 + `PostureEvaluator`；报告页新增「分析视频姿态」：浏览器用 MediaPipe Pose 对已上传试讲视频抽帧提取 7 个关键点，`POST /api/v1/trials/{id}/posture-frames` 持久化 `trial.pose_frames_json` 并重评测（V21），优先于自评；外部关键点服务 `PoseEstimationClient` 仍可插拔，均不可用时按 `selfAssessment.posture` 1~5 自评回退；无需部署外部关键点推理服务即可在正式报告中产出客观教姿教态分） |
| **跟读训练 / 语音语调纠正**（迭代 5 补全，2026-12-20） | ✅ 完成（`shadowing` 模块 + `Shadowing.vue`（`/shadowing`）：浏览器录音为 16kHz WAV 或上传 WAV → SenseVoice 转写 → 与跟读原文算 CER / 普通话分、`VolumeMetrics` 音量分、新增 `PitchMetrics` 自相关基频分析（平均音高 / 音高起伏半音 / 稳定性 / 有声占比 → 语调分与「语调平直 / 起伏过大」建议）、语速分与 `SentenceFeedbackAnalyzer` 逐句对比 / 示范话术；综合分按有效项权重归一化；`shadowing_record` 落库历史（V21）） |
| **薄弱项与推荐题库**（迭代 5，2026-12-08） | ✅ 完成（`WeaknessAdvisor` 挑出低于 80 分的薄弱维度；学生统计接口返回 `weakDimensions` + `recommendedQuestions`，`Stats.vue` 展示；2026-12-16 起同源话术另经 `user_notification` 主动推送，见「薄弱项主动推送」） |
| **小组训练**（迭代 5，2026-12-08） | ✅ 完成（`clazz_group` / `clazz_group_student` 建组与成员维护；`task.group_id` 指定小组；学生端只看到「全班任务 + 本组任务」，提交试讲也校验小组归属；`Classes.vue` 小组抽屉 + `Tasks.vue` 指定小组） |
| **CI 流水线**（横切，2026-12-08 / 更新于 2026-12-14） | ✅ 完成（`.github/workflows/ci.yml`：spotless + `mvn verify`（含 JaCoCo 覆盖率门禁）+ 前端 `npm run lint` + 构建 + Trivy 依赖扫描，HIGH 门禁、CRITICAL 报告；对应安全报告 §3.1 方案 C） |
| **教师批阅**（迭代 3） | ✅ 完成（review 模块 + `Reviews.vue`；教师评分 / 文字点评，报告页展示教师点评） |
| **题库与教学资源**（迭代 3） | ✅ 完成（question_bank / resource CRUD + `Resources.vue`；RUBRIC JSON 校验） |
| **统计分析与成绩导出**（迭代 3） | ✅ 完成（班级看板、维度均分、排行榜、学生进步曲线、全局统计、Excel 导出 + `Stats.vue`） |
| **达标证书**（迭代 4） | ✅ 完成（评测维度 ≥85 自动颁发；HTML 证书生成与下载；`Certificates.vue`） |
| **虚拟课堂**（迭代 4） | ✅ 完成（`classroom_session` / `student_behavior_event` + WebSocket 事件流 + `Classroom.vue` 座位网格） |
| 迭代 5 | ✅ 小组训练、音视频上传回放 + ASR 异步评测与报告轮询、教姿教态客观分析（含浏览器视频姿态分析）、薄弱项推荐、教师语音点评、**SRS 直播观摩闭环（推流鉴权 + 录制归档 + 虚拟课堂一键开播）**、**跟读训练**、**2D 虚拟课堂场景与语音实时互动**已完成；微服务拆分阶段 0~4（独立评测服务 + **Gateway/Nacos** + TraceId/指标/扩容验证）全部完成；需求核对表 54/54 完整实现（3D 渲染不做） |

> 日志切面覆盖 `com.example.module..controller..` 下的全部接口，新增模块无需单独埋点；
> 日志查询与导出共用同一套筛选条件，导出自动包含新模块产生的日志。
> 新模块只需按需补 `log_module` 字典项与中文动作描述，详见技术方案 §11.6。

> **数据库变更流程：一条龙，不留尾巴。** 改 `docs/init.sql` → 同步文档 → **立即在实库执行**
> → 比对确认实库与 `init.sql` 一致。**只改脚本不落库视为未完成**——脚本与实库两张皮，
> 下一个人 clone 下来跑出的结果和当前演示环境不一样，是比写错 SQL 更隐蔽的问题。
>
> - **已有数据的库**：执行 `docs/migration/` 下对应版本的增量脚本，**不要重跑 `init.sql`**（它开头是 `DROP DATABASE`）。
>   数据字典变更（原 `V2__data_dict.sql`）已合并至 `init.sql`；老库若从未执行过原 V2，
>   请从 Git 历史取回该版本脚本执行一次。
>   **RBAC 变更**（`sys_user.role` → `sys_user_role` 多对多）请对老库执行 **`docs/migration/V3__rbac.sql`**：
>   它建 4 张权限表、按业务码迁移存量角色、再删除 `sys_user.role` 列与 `user_role` 字典。
>   **认证字段变更**（手机号/邮箱）请再执行 **`docs/migration/V4__auth.sql`**：
>   给 `sys_user` 增加 `phone` / `email` 及唯一索引，支持短信/邮箱验证码登录与找回密码。
>   **用户级权限覆盖**请再执行 **`docs/migration/V5__user_permission.sql`**：
>   新建 `sys_user_permission`（GRANT / DENY）与 `user_perm_effect` 字典，支持管理员按用户增减权限。
>   **独立模拟 IdP 与身份绑定**请再执行 **`docs/migration/V6__mock_sso.sql`**：
>   新建 `mock_sso_account`、`sys_user_identity` 与 `identity_provider` 字典。
>   **系统日志中心**请再执行 **`docs/migration/V7__log.sql`**：
>   新建 `sys_log`、`log_type` / `log_level` / `log_module` 三本字典，并新增 `log:read` 权限（授予 ADMIN）。
>   **虚拟课堂**请再执行 **`docs/migration/V8__classroom.sql`**：
>   新建 `classroom_session`、`student_behavior_event` 两表与 `student_behavior` 字典。
>   **日志分区 / 实例 / 导出权限**请再执行 **`docs/migration/V9__log_ops.sql`**：
>   `sys_log` 增加 `instance_id`、主键改为 `(id, created_at)` 并月度分区，新增 `log:export` 权限。
>   **日志可靠写入**请再执行 **`docs/migration/V10__log_reliable.sql`**：
>   `sys_log` 增加 `event_id` 与唯一键 `uk_event(event_id, created_at)`，配合 Redis Streams 重试实现幂等落库。
>   **评测引擎类型 HYBRID**请再执行 **`docs/migration/V11__evaluator_hybrid.sql`**：
>   `evaluator_type` 字典新增 `HYBRID`，用于「规则 + 语音 + 姿态」多引擎共同评测的报告。
>   **小组训练**请再执行 **`docs/migration/V12__clazz_group.sql`**：
>   新建 `clazz_group`、`clazz_group_student` 两表，`task` 增加 `group_id` 与 `idx_group`（NULL 表示全班）。
>   **语音点评**请再执行 **`docs/migration/V13__review_audio.sql`**：
>   `review` 增加 `audio_path`（NULL 表示仅文字点评）。
>   **改密后旧令牌失效**请再执行 **`docs/migration/V14__token_version.sql`**：
>   `sys_user` 增加 `token_version`（默认 0，存量用户无需改密即可继续用旧令牌，直到下次改密）。
>   **评测引擎列注释同步**请再执行 **`docs/migration/V15__evaluator_type_comment.sql`**。
>   **并发唯一约束**请再执行 **`docs/migration/V16__unique_constraints.sql`**：
>   `trial(task_id, student_id)`、`review(trial_id, teacher_id)`、`certificate(student_id, task_id, type)` 增加唯一键。
>   增量脚本一律不含 `DROP DATABASE` / `DROP TABLE`、**可重复执行**，末尾带校验查询（**预期返回 0 行**；
>   有输出说明库里存在字典外的旧取值，人工确认后补一条 `UPDATE` 再重跑）。
> - **全新环境**：直接跑 `docs/init.sql`（已含 RBAC 五表、模拟 IdP 两表、日志表、虚拟课堂两表、认证字段、日志幂等键、`HYBRID` 字典、唯一约束与授权种子，**无需**再跑 V3~V21）。
>
> 2026-09-22 的数据字典变更已按此流程落库：`ai_trial_platform` 由原 `V2__data_dict.sql`（现合并至 `init.sql`）收敛，
> **12 张表 / 110 列的类型、可空、注释与全部索引均与 `init.sql` 逐项比对通过**，
> 13 本字典 55 个取值、种子数据中文无乱码。
> 2026-10-24 的 RBAC 改造后，`init.sql` 为 **16 张表**（系统类 7 + 业务类 9），
> 权限点 19 个，角色授权数 `STUDENT` 7 / `TEACHER` 10 / `ADMIN` 19。
> 2026-11-09 的认证增强通过 **`V4__auth.sql`** 给 `sys_user` 增加 `phone` / `email` 与唯一索引，
> 已在实库执行并逐列比对；dev 环境由 `DataInitializer` 幂等创建 admin/teacher/student 三个演示账号。
> 当日用临时库从 `init.sql` 全新建库后与实库做 `mysqldump --no-data` 结构比对:**16 张表 / 135 列无差异**。
> 2026-11-17 的用户级权限覆盖（`V5__user_permission.sql`）新增 `sys_user_permission`，实库为
> **17 张表 / 141 列**（系统类 8 + 业务类 9）；角色授权数不变，用户覆盖只影响个体有效权限。
> 当日用临时库从 `init.sql` 全新建库并与实库做整库结构 diff：**0 差异**；`init.sql` 数据质量校验 0 行。
> 接口与浏览器 E2E 已验证：admin 为 student `GRANT clazz:manage` / `DENY task:read` 后，
> student 旧 JWT 的下一次请求即时生效；自锁保护、学生访问管理员接口 403、清空覆盖恢复原状均通过。
> 2026-11-17 的模拟统一身份认证（`V6__mock_sso.sql`）新增 `mock_sso_account`、`sys_user_identity`
> 与 `identity_provider` 字典，实库为 **19 张表 / 154 列**（系统类 10 + 业务类 9）。
> 当日用临时库从 `init.sql` 全新建库并与实库做整库结构 diff：**0 差异**；数据质量校验 0 行。
> 浏览器 E2E 已验证：`20240001/school123` 在模拟 IdP 登录 → 工作台（本地 student）；
> 本地密码 `student123` 被模拟 IdP 拒绝；退出业务系统后模拟 IdP 登录态保留，可免密继续/切换账号；
> 未绑定账号被拒绝，不自动建号。
> 2026-11-29 的系统日志（`V7__log.sql`）新增 `sys_log` 与三本日志字典，实库为
> **20 张表 / 173 列**（系统类 11 + 业务类 9），权限点 20 个，`ADMIN` 持有全部 20 个。
> 当日接口 E2E 已验证：教师建班→加学生→发布任务，学生提交试讲→生成五维报告（总分 80.9），
> 管理员日志中心能检索到登录/建班/发布任务/提交试讲/重复提交失败等记录，登录参数中的
> `password` / `captchaCode` 均已打码；浏览器 E2E 已验证工作台、班级、任务、试讲记录、
> 个人资料、日志中心、权限管理、评测报告（雷达图）全部正常渲染。
> 2026-11-29 的虚拟课堂（`V8__classroom.sql`）新增 `classroom_session` /
> `student_behavior_event` 两表与 `student_behavior` 字典，实库为 **22 张表 / 190 列**
> （系统类 11 + 业务类 11），19 本字典、20 个权限点；两表及字典已落库并校验通过。
> 接口 E2E：学生提交新试讲后自动颁发「时间管理」证书（HTML 可直接下载）；
> 创建虚拟课堂（24 人）后通过 WebSocket 收到专注/走神/举手/提问事件并逐条落库；
> 浏览器 E2E 已验证证书列表/下载、虚拟课堂座位网格与实时事件流（Chrome headless）。
> 2026-12-01 的日志运维与合规（`V9__log_ops.sql`）为 `sys_log` 增加 `instance_id`、
> 主键改为 `(id, created_at)` 并按 `created_at` 月度分区（`p_history` + 2026-12 ~ 2027-04 +
> `p_max`），新增 `log:export` 导出权限；应用侧新增分区自动预建/过期清理、日志中心访问审计、
> PII 兜底脱敏、登录失败 / ERROR 激增 webhook 告警、异步 MDC 传播与优雅关闭、`sys.log.*` 指标。
> 实库为 **22 张表 / 191 列**、21 个权限点（ADMIN 持有全部 21 个）；存量 344 条日志完整保留在
> `p_history` 分区；临时库从 `init.sql` 全新建库并与实库整库结构 diff：**0 差异**；`mvn test` 88/88。
> 多机部署与合规检查清单见 [日志与审计部署指南.md](docs/日志与审计部署指南.md)。
> 2026-12-08 的日志可靠写入（`V10__log_reliable.sql`）为 `sys_log` 增加 `event_id` 与
> `uk_event(event_id, created_at)`；写入链路改为 Redis Streams 消费组（AOF always）、幂等落库、
> pending 重试与死信流，Redis 故障时熔断并直写 MySQL。本地新增 SenseVoice ASR sidecar 与
> `POST /api/v1/asr/transcribe`（转写文本已接入试讲评测）。实库为 **22 表 / 192 列**
> （V10 已落库）；`mvn test` 88/88；接入说明见 [本地ASR接入指南.md](docs/本地ASR接入指南.md)。
> 2026-12-20 的 **V21（`V21__live_pose_shadowing.sql`）** 为直播回放（`trial.live_recording_path`）、
> 视频姿态关键点（`trial.pose_frames_json`）与跟读训练（新建 `shadowing_record`）落库，
> 并在实库幂等执行两遍验证；实库为 **27 表 / 254 列 / 80 个索引（105 个索引列）**；
> 用临时库从 `init.sql` 全新建库与实库做列 / 索引 / 注释逐项 diff：**0 差异**。
> 2026-12-21 已把 **V22（`V22__asr_task.sql`）** 落到本地实库（幂等执行两遍，新增 `asr_task` 表）：
> 实库 **28 表**；`POST/GET /api/v1/trials/{id}/asr-task` 实测可用。后端已升级 **Spring Boot 4.2.1**，
> 重启后 `/actuator/health` 返回 UP、登录与核心接口正常；Playwright 8/8、pytest 接口冒烟 5 通过 / 1 跳过。
> 同轮接口 E2E 已验证：SRS 推流令牌鉴权（合法放行 / 伪造拒绝）、ffmpeg 推流 → 直播中状态 →
> HLS 播放列表 → 下播 DVR 自动归档 MP4 并可 Range 回放；浏览器视频姿态帧上报后教姿教态维度
> 由自评 62.5 更新为客观 100（`HYBRID`）；跟读训练对 SenseVoice 样例音频返回 CER 0、
> 语调 100（音高 205.1Hz / 起伏 9.4 半音）、音量 84、综合 95.1 并落库历史。
> 当前开发库保留可演示数据：班级「2024级数学1班」、两套试讲任务、80.9 分报告、
> 教师 89.0 分批阅、时间管理证书，以及虚拟课堂会话与行为事件；日志中心已有审计记录，
> 可直接演示筛选、详情与 Excel 导出。迭代 3 的接口 E2E 额外验证了题库/资源 CRUD、
> 教师批阅覆盖更新、班级看板（平均分 80.9 / 及格率 100%）、学生进步曲线、成绩导出与日志导出。

**评测引擎地基**是本工程目前完成度最高的部分，包含：

- `Dimension` 枚举——六维标识的**唯一权威定义**，消灭魔法字符串
- `Evaluator` 贡献契约——`Map<Dimension,Integer> contributions()` 声明负责的维度及**维度内贡献权重**，
  支持多个评测器共同贡献同一维度（如「教学表达」= 文本规则 60 + 普通话 ASR 40 + 音量分析 20，归一化为 50% / 33% / 17%）
- `EvaluationEngine` 加权聚合——评测器缺失时**按剩余权重自动归一化**，
  这正是「ASR 不可用时回退纯文本分」的实现机制，引擎无需为此写特判
- 评测相关单元测试：引擎 19 项（加权合并、权重归一化、契约校验、未评测判定）
  + `RuleEvaluator` 3 项（五维产出、无时长不产出时间维度、空稿问题定位）
  + `CerCalculator` 7 项（归一化、替换/插入/删除、空参考、标点差异不计错）
  + `AsrEvaluator` 7 项（无音频/未启用降级、后台状态与失败提示、持久化文本消费、CER 档位、贡献权重契约）
  + ASR 异步任务 10 项（状态机、转写复用、音频替换隔离、队列拒绝、幂等与权限、上下文绑定）
  + `VolumeMetrics` 8 项（正常/偏低/削波/起伏/停顿/立体声/短音频与非 WAV 降级）
  + `VolumeEvaluator` 6 项（客观分优先、自评兜底、读取失败兜底、贡献权重契约）
  + `RubricValidator` 5 项（合法 dimensions、空数组、未知维度、非正权重、重复维度）
  + `LlmEvaluator` 8 项、`PostureEvaluator` 13 项、`PostureMetrics` 与 `WeaknessAdvisor` 11 项、
  `WeaknessQuestionMatcher` 3 项（薄弱维度题型映射、单维度限额与补足、空输入）；
  另加证书规则 3 项、虚拟课堂脚本 3 项、日志 13 项（分区/脱敏/编解码/导出冒烟等）、
  存储 9 项（白名单/体积上限/路径穿越/资源附件白名单）、存储转码 9 项（产物路径/降级/跳过条件/本地写入）、媒体存储 2 项（扩展名/Content-Type）、小组任务可见性 2 项、令牌版本校验 2 项、缓存 7 项 + 业务热点缓存策略 9 项（Cache-Aside/空值哨兵/互斥重建/TTL 抖动/缓存故障降级等）、全文检索 4 项（ES 降级检索/过滤/参数校验/分页上限）、配置/参数加密 8 项（AES-GCM ENC 配置透明解密、RSA-OAEP 加解密/明文兼容、@DecryptField 解密后校验）、WebSocket 握手前置鉴权 4 项（缺参/非法令牌 401、无权限 403、合法握手 attributes）、直播 17 项（地址拼装 3 + WHIP/观看页地址 3 + 推流令牌 5 + SRS 状态解析 3 + Hook 鉴权/录制归档 3）、远程评测客户端 6 项（含真实 HTTP 令牌/TraceId/小写维度契约与指标断言）、维度 JSON 契约 2 项、远程评测配置前缀 1 项、语音点评媒体存储 1 项、日志异步管道 4 项、课堂讲解实时评测 5 项（含持久化幂等）、板书图像分析 3 项、板书评测器 4 项、逐句建议 5 项、薄弱项通知 2 项、音高/语调指标 6 项、跟读评分辅助 3 项、课堂实时互动回复 5 项（虚拟学生回答与纪律提醒模板）等；根工程 **307 项**（另有 15 项需在线后端的契约测试，共 322 项）+ 独立 `evaluation-service` **4 项** + 网关 `gateway-service` **7 项**（TraceId/路由映射/限流器/Nacos 解析）测试全部通过；`mvn -Psecurity-scan compile spotbugs:check` 静态安全扫描 0 告警

> `RuleEvaluator`、`AsrEvaluator`、`VolumeEvaluator`、`LlmEvaluator` 已落地；`PostureEvaluator`
> 已实现关键点客观分析管线：报告页可用浏览器 MediaPipe 分析试讲视频并上报关键点帧（`/posture-frames`），
> 也支持外部关键点服务（`app.posture.endpoint`）；均不可用时按自评量表回退。
> 教学表达四要素（普通话 / 语速 / 口头禅 / 音量）均已具备客观或规则来源，自评量表只作兜底。

## 开发约定（摘要）

**必须遵守**——完整内容见 `docs/` 下对应文档：

1. **提交规范**：`<type>(<scope>): <subject>`，如 `feat(user): 实现登录注册接口`，
   格式由 `.githooks/commit-msg` 自动校验。
   **首次 clone 后必须执行一次**：
   ```bash
   git config core.hooksPath .githooks
   git config commit.template .gitmessage
   ```
2. **代码规范**：统一响应体 `Result<T>`、业务异常 `BizException`、Controller 禁止裸返回；
   提交前执行 `mvn spotless:apply` 格式化。
3. **数据库变更**：**先改 `docs/init.sql`**，再同步技术方案 §5 摘要，最后改本地库；
   已有数据的环境走增量脚本，禁止直接清库重来。
4. **分支模型**：`main`（可演示的稳定版本，**只经 PR 从 develop 合并**）← `develop`（集成）← `feature/xxx`；
   每个迭代结束在 `main` 上打 tag（如 `v0.1.0-iter1`）。`develop` 不接受直接提交。
5. **测试要求**：新增公共组件/核心业务逻辑必须带 JUnit 5 单元测试，提交前 `mvn test` 必须全绿。
   > JDK 23+ 环境下 `@SpringBootTest` 会因 Mockito 无法动态 attach agent 而失败，
   > 建议改用**手写桩**（参见 `EvaluationEngineTest`）；详见 [docs/环境配置.md](docs/环境配置.md) 第 6 节。
6. **周报**：每周按课程要求提交 `组号+项目名称+实施周报-yyyymmdd.xlsx`，内容与 Git 提交记录对应。

## 迭代计划

| 迭代 | 内容 | 状态 |
|---|---|---|
| 迭代 0：脚手架 | 工程骨架、统一响应/异常/分页、数据库脚本、代码规范、Git 规范 | ✅ 已完成（tag `v0.1.0-iter0`） |
| 迭代 1：身份与课程 | 登录注册（JWT）、班级/课程管理 | ✅ 已完成（认证 2026-11-09；班级/课程/个人资料/字典 2026-11-29） |
| 迭代 2：核心闭环 | 任务发布、试讲提交、RuleEvaluator、评测报告 + 雷达图 | ✅ 已完成（2026-11-29；规则评测五维 + 报告雷达图） |
| 迭代 3：支撑功能 | 题库资源、教师批阅、班级看板、Excel 导出、排行榜、进步曲线 | ✅ 已完成（2026-11-29；含日志导出） |
| 迭代 4：增强（可选） | 虚拟课堂简版（WebSocket 事件流）、音视频上传、达标证书、LlmEvaluator 接入 | ✅ 已完成（达标证书 + 虚拟课堂 2026-11-29；音视频上传/回放 + ASR 评测、LlmEvaluator 2026-12-08） |
| 迭代 5：AI 音视频评测与延后项（尽力） | 小组训练、音视频上传/回放 + ASR 评测、姿态分析、直播（SRS/HLS）、微服务最小拆分 | ✅ **小组训练、音视频上传回放 + ASR 异步任务与自动重评测已完成（2026-12-20，V22）**；教姿教态客观分析（含浏览器视频姿态分析）、薄弱项推荐、**SRS 直播观摩闭环（推流鉴权 + 录制归档 + 虚拟课堂一键开播）**、**跟读训练**、**2D 虚拟课堂场景与语音实时互动**已完成（2026-12-20）；微服务拆分阶段 0~4（独立 evaluation-service + **Gateway/Nacos** + TraceId/指标/扩容验证）全部完成（2026-12-20） |

每个迭代执行：设计 → 编码 → JUnit 单测 → 演示记录（截图） → 合并 `develop` + 打 tag。

**需求覆盖情况**：题目原文共 54 项要求（功能 41 + 技术要求 13），其中 ✅ 完整实现 40 项、🔶 降级实现 14 项，
**无未声明的遗漏**——逐条核对表见 [docs/技术方案.md](docs/技术方案.md) 第 2.5 节。

详细设计见 [docs/技术方案.md](docs/技术方案.md) 第 9 节。
