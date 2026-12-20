# evaluation-service（独立评测服务）

> 对应微服务拆分阶段 1：把 `RuleEvaluator` / `AsrEvaluator` / `VolumeEvaluator` / `PostureEvaluator` /
> `LlmEvaluator` / `BoardEvaluator` 及其加权引擎 `EvaluationEngine` 单独部署。
> 详细契约、阶段计划和取舍见 [docs/微服务拆分方案.md](../docs/微服务拆分方案.md)。

## 特性

- `POST /api/v1/evaluations`：输入 `TrialContext` JSON，输出 `EvaluationResult` JSON（与单体同契约）；
- 不连接业务数据库，只依赖可选的 ASR、关键点服务、MinIO/本地共享存储；
- 服务间令牌校验（`X-Evaluation-Token`）与 `/actuator/health` 探活；
- 复用根工程源码中的 `com.example.module.evaluate`、`com.example.module.asr.client/config`、
  `com.example.common.storage`，评测算法只有一份实现。

## 本地启动

在仓库根目录执行（根工程 `pom.xml` 不需要改）：

```powershell
# 构建独立可执行 jar
mvn -f evaluation-service/pom.xml -DskipTests package

# 可选：两侧配置同一个服务间令牌
$env:EVALUATE_SERVICE_TOKEN = "local-demo-token"

# 默认监听 8081；本地存储沿用当前目录的 ./uploads
java -jar evaluation-service/target/evaluation-service-0.1.0-SNAPSHOT.jar
```

> 需要 JDK 17+；若本机 `java` 命令仍指向 JDK 8（Windows 上常见），请改用 `"$env:JAVA_HOME\bin\java.exe" -jar ...`
> 或 JDK 21 的完整路径启动。本工程在 JDK 21 上完成验证。

也可以开发模式启动（注意工作目录在 `evaluation-service` 时，`STORAGE_BASE_DIR` 要指向根工程的
`uploads` 目录）：

```powershell
$env:STORAGE_BASE_DIR = (Resolve-Path ./uploads).Path
mvn -f evaluation-service/pom.xml spring-boot:run
```

健康检查：

```powershell
curl.exe http://127.0.0.1:8081/actuator/health
```

## 联调单体

单体默认仍走进程内评测。要切换到远程评测，在单体侧设置：

```powershell
$env:EVALUATE_REMOTE_ENABLED = "true"
$env:EVALUATE_REMOTE_BASE_URL = "http://127.0.0.1:8081"
$env:EVALUATE_REMOTE_FALLBACK = "true"
$env:EVALUATE_SERVICE_TOKEN = "local-demo-token"
mvn spring-boot:run
```

`EVALUATE_SERVICE_TOKEN` 两侧必须一致；留空时评测服务会打印告警并放行请求，仅建议本机回环联调。
**音视频重评测**要让评测服务读到与单体相同的文件：本地存储使用同一个 `STORAGE_BASE_DIR`，或两侧配置
同一个 MinIO 的 `MINIO_*` 环境变量。试讲首次提交只包含文本与自评，不依赖媒体文件。

远程服务超时或不可用时，单体默认自动回退本地规则评测（`EVALUATE_REMOTE_FALLBACK=true`），
不影响试讲提交与报告生成；如需联调时暴露故障，可置为 `false`。

## 测试

```powershell
mvn -f evaluation-service/pom.xml verify
```

测试使用 Spring Boot 随机端口启动完整服务，覆盖令牌校验、HTTP 契约、小写维度权重、
与本地 `EvaluationEngine` 结果一致性、异常请求与健康检查。
