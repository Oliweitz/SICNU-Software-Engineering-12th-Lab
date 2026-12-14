# Kafka + Flink 演示版（调用现有项目模块）

在**不破坏原项目默认行为**的前提下，用 `demo-kafka` profile 把现有「虚拟课堂」模块产生的学生行为事件接入 Kafka，由独立 Flink 作业做 10 秒事件时间窗口统计与连续走神告警，并在新增的 `/demo/realtime` 页面实时展示。

```
现有 ClassroomServiceImpl.recordEvent()
  ├─ 写 student_behavior_event（原逻辑不变）
  ├─ WebSocket 广播（原逻辑不变）
  └─ 发 Spring 事件 ClassroomEventRecordedEvent
            └─ [demo-kafka profile] ClassroomEventKafkaPublisher
                         └─► Kafka: classroom-behavior（3 分区，key=sessionId）
                                      │
                                      ▼
                       demo/flink-job（Java DataStream）
                         ├─ 10s TumblingEventTimeWindow → classroom-behavior-stats
                         ├─ KeyedState 连续 3 次 DISTRACT → classroom-alerts
                         └─ print() 输出到 TaskManager 日志
                                      │
                                      ▼
                       [demo-kafka profile] @KafkaListener 写入内存缓存
                                      │
                                      ▼
                       GET /api/v1/demo/realtime-stats → 前端 /demo/realtime
```

## 前置条件

- Windows 已启动 **Docker Desktop**（WSL2 模式，建议内存 ≥ 4GB）；
- 主项目原有的 MySQL80（3306）、Redis 6380 已按平时方式启动；
- 已安装 Maven 3.9+ 与 JDK 17+；
- Docker 端口不冲突：本演示使用 `29092`（Kafka）、`8081`（Flink UI）、`8088`（Kafka UI）。

## 一、构建与启动演示环境

```bash
# 1. 打包 Flink 作业（产物：demo/flink-job/target/classroom-behavior-flink-job-1.0.0.jar）
mvn -f demo/flink-job/pom.xml clean package

# 2. 启动 Kafka + Flink + Kafka UI（请确认 Docker Desktop 已运行）
docker compose -f demo/kafka-flink/docker-compose.yml up -d

# 3. 查看容器状态（kafka-init 正常退出即可）
docker compose -f demo/kafka-flink/docker-compose.yml ps

# 4. 启动主项目后端（在原启动参数基础上加 demo-kafka profile）
mvn spring-boot:run -Dspring-boot.run.profiles=dev,demo-kafka
# 或已打包 jar：
java -jar target/ai-trial-platform-0.1.0-SNAPSHOT.jar --spring.profiles.active=dev,demo-kafka

# 5. 启动前端（如尚未启动）
cd frontend && npm run dev
```

> 默认 profile（`--spring.profiles.active=dev`）不会创建任何 Kafka 发布器/监听器，也不会注册 `/api/v1/demo/**` 接口；主项目行为与之前完全一致。

## 二、提交 Flink 作业

PowerShell / CMD：

```powershell
docker compose -f demo/kafka-flink/docker-compose.yml exec flink-jobmanager `
  flink run -d -c com.example.demo.flink.ClassroomBehaviorJob /opt/flink/jobs/classroom-behavior-job.jar
```

Git Bash（Windows）注意：MSYS 会把 `/opt/flink/...` 改写成 Windows 路径，需加 `MSYS_NO_PATHCONV=1`：

```bash
MSYS_NO_PATHCONV=1 docker compose -f demo/kafka-flink/docker-compose.yml exec -T flink-jobmanager \
  flink run -d -c com.example.demo.flink.ClassroomBehaviorJob /opt/flink/jobs/classroom-behavior-job.jar
```

> 若重新执行了 `mvn -f demo/flink-job/pom.xml package` 更新了作业 jar，需要重建容器以重新挂载：
> `docker compose -f demo/kafka-flink/docker-compose.yml up -d --force-recreate flink-jobmanager flink-taskmanager`
> 并重新提交作业。

默认参数（可用环境变量或 `--bootstrap/--behavior-topic/--stats-topic/--alert-topic/--checkpoint-dir` 覆盖）：

| 参数 | 默认值 |
|---|---|
| `KAFKA_BOOTSTRAP_SERVERS` | `kafka:9092`（容器网络内） |
| `DEMO_KAFKA_BEHAVIOR_TOPIC` | `classroom-behavior` |
| `DEMO_KAFKA_STATS_TOPIC` | `classroom-behavior-stats` |
| `DEMO_KAFKA_ALERT_TOPIC` | `classroom-alerts` |
| `FLINK_CHECKPOINT_DIR` | `file:///opt/flink/checkpoints` |

## 三、现场演示步骤

1. **登录原项目前端**（`http://localhost:5173`，教师 `teacher/teacher123` 或学生 `student/student123`），进入「虚拟课堂」页面，选择一次试讲 → 点击「开始虚拟课堂」。
   - 原有座位/事件流照常工作；
   - 同时课堂模块发出的行为事件经 Spring 事件 → `ClassroomEventKafkaPublisher` 写入 Kafka `classroom-behavior`。
2. **展示 Kafka**：打开 Kafka UI `http://localhost:8088`：
   - Topics → `classroom-behavior`：消息持续写入、3 个分区、key 为 `sessionId`、offset 增长；
   - Topics → `classroom-behavior-stats` / `classroom-alerts`：Flink 输出结果；
   - Consumers：`ai-trial-demo-web`、`flink-classroom-behavior` 的 offset / lag。
3. **展示 Flink**：打开 Flink UI `http://localhost:8081`：
   - Running Jobs → `classroom-behavior-flink-job`：Job Graph（Kafka Source → parse/watermark → keyBy/window → Kafka Sink；告警分支 keyBy/process → Kafka Sink）；
   - TaskManager 日志（`docker compose -f demo/kafka-flink/docker-compose.yml logs -f flink-taskmanager`）可看到每 10 秒的 `WINDOW_STATS` 打印。
4. **展示实时学情页**：打开 `http://localhost:5173/demo/realtime`（或点虚拟课堂页右上角「实时学情演示」按钮）：
   - 每个课堂一张卡片：事件数、互动次数、走神次数、专注率进度条（等待约 10~13 秒第一个窗口收敛：10s 窗口 + 3s watermark）；
   - 下方实时告警列表。
5. **现场制造告警**：在任一课堂卡片点「模拟连续走神」（或命令行）：
   ```bash
   curl -X POST "http://localhost:8080/api/v1/demo/simulate-distract?sessionId=1&studentNo=1&count=3" \
     -H "Authorization: Bearer <登录令牌>"
   ```
   或直接在 Kafka UI / 命令行向 `classroom-behavior` 写入 3 条 `{"sessionId":1,"studentNo":1,"behavior":"DISTRACT","occurredAt":<毫秒时间戳>}`。
   数秒内 `classroom-alerts` 与演示页告警列表出现该学生「连续走神」告警。
6. **可选：故障/回放演示**：
   - 停掉后端再重启，Kafka 中的消息仍保留，可用 `kafka-console-consumer.sh --from-beginning` 回放；
   - Flink 作业每 10 秒 checkpoint，UI 可查看 checkpoint 记录。

## 四、停止与清理

```bash
# 停止演示容器（保留 volume，不删 Kafka 数据）
docker compose -f demo/kafka-flink/docker-compose.yml down

# 彻底清理（含 checkpoint volume）
docker compose -f demo/kafka-flink/docker-compose.yml down -v
```

## 五、常见问题

| 问题 | 处理 |
|---|---|
| 演示页一直显示「等待 demo-kafka 后端 / Flink 数据」 | 确认后端以 `dev,demo-kafka` 启动；确认 `docker compose ps` 中 Kafka/Flink 为 Up；确认 Flink 作业已 `flink run` 且 Running |
| 课堂开始后 Kafka UI 没有消息 | Kafka 启动后 `classroom-behavior` 需已创建（`kafka-init` 或 Spring KafkaAdmin 自动建 topic）；确认 `KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:29092`；查看后端日志是否有 `demo-kafka 发送失败` |
| Flink 作业报 ClassNotFound / connector 错误 | 确认已用 `mvn -f demo/flink-job/pom.xml clean package` 重新打包，`flink-connector-kafka` 已由 shade 打进作业 jar |
| 拉取镜像失败/找不到 `flink:1.20.1-scala_2.12-java17` | 若 Docker Hub 超时，可使用国内镜像拉取后重新 tag：`docker pull docker.1ms.run/apache/kafka:3.9.0 && docker tag docker.1ms.run/apache/kafka:3.9.0 apache/kafka:3.9.0`（Flink / kafka-ui 同理，镜像名分别为 `docker.1ms.run/library/flink:1.20.1-scala_2.12-java17`、`docker.1ms.run/provectuslabs/kafka-ui:v0.7.2`）；或改用本地可用的 Flink 1.20.x Java 17 镜像 tag |
| Git Bash 提交 Flink 作业时报 `JAR file does not exist: D:/git/.../opt/flink/...` | Git Bash 的路径转换导致，命令前加 `MSYS_NO_PATHCONV=1`（见第二节） |
| Flink 作业报 `Could not resolve ... / NoSuchMethodError BufferRecycler.releaseToPool` | 作业 jar 内 Jackson 版本不一致；本仓库 `demo/flink-job/pom.xml` 已用 `jackson-bom` 统一为 2.17.2，重新 `mvn -f demo/flink-job/pom.xml clean package` 并重建容器即可 |
| Flink 作业建立 checkpoint 失败（`Failed to create directory for shared state`） | Flink 容器内进程以 `flink` 用户运行；`docker-compose.yml` 已通过 `flink-init` 服务把共享卷权限放开为 777，若手动改了挂载请保持该初始化服务 |
| 第一个窗口很久才出现 | Flink 事件时间窗口需要 watermark 推进：10s 窗口 + 3s 乱序容忍，一般 13 秒左右出第一批统计；`withIdleness(10s)` 在无数据时不会推进 watermark |
| 端口被占用 | `29092`/`8081`/`8088` 可在 `docker-compose.yml` 中改宿主机映射；后端仍通过 `KAFKA_BOOTSTRAP_SERVERS` 指定 |
| 运行主项目默认启动报 Kafka 连接错误 | 默认 profile 不会启动 listener；确认没有误加 `--spring.profiles.active=dev,demo-kafka`；`application.yml` 中 `spring.kafka.listener.auto-startup: false` 为兜底开关 |
