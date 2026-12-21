# gateway-service（API 网关）

> 对应微服务拆分阶段 3：Spring Cloud Gateway + Nacos（服务注册/发现 + 配置热更新）。
> 详细方案与阶段计划见 [docs/微服务拆分方案.md](../docs/微服务拆分方案.md)。

## 职责

- 前端只访问网关：`/api/v1/evaluations/**` → `evaluation-service`；`/api/**` 与 `/ws/**`（WebSocket）→ `monolith-service`；
- 通过 Nacos HTTP Open API 发现健康实例并轮询（`monolith-service` / `evaluation-service` 启动时以 `NACOS_ENABLED=true` 注册）；
  Nacos 无实例时回退到 `app.gateway.default-targets` 静态地址（保证演示不中断）；
- 链路 `X-Trace-Id` / `traceparent` 在网关生成或透传，带到上游与响应头（阶段 4 跨服务 TraceId）；
- 从 Nacos 配置中心读取 `gateway-service.properties`（dataId）并热更新：`rateLimit.evaluation.qps=N` 可对评测接口动态限流（0=不限），
  修改后最多 3 秒生效，无需重启；
- `GET /gateway/info`：查看 Nacos 实例列表、配置快照、TraceId（演示 / 排障）。

## 快速启动

```powershell
# 1) 启动 Nacos（单机，端口 8848）
powershell -ExecutionPolicy Bypass -File scripts/start-nacos.ps1

# 2) 启动单体并注册到 Nacos（默认 8080）
$env:NACOS_ENABLED = "true"; mvn spring-boot:run

# 3) 启动评测服务并注册到 Nacos（默认可启动多个实例 8081/8082 演示扩容）
#    注意：EVALUATION_SERVICE_TOKEN 由部署环境注入，仓库不提供任何默认值
$env:NACOS_ENABLED = "true"; $env:EVALUATION_SERVICE_TOKEN = "<your-token>"
java -jar evaluation-service/target/evaluation-service-0.1.0-SNAPSHOT.jar

# 4) 启动网关（默认 8089）
mvn -f gateway-service/pom.xml -DskipTests package
java -jar gateway-service/target/gateway-service-0.1.0-SNAPSHOT.jar
```

验证：

```bash
curl http://127.0.0.1:8089/gateway/info            # Nacos 实例 / 配置 / TraceId
curl http://127.0.0.1:8089/api/v1/dicts/major       # 经网关转发到单体
curl -X POST http://127.0.0.1:8089/api/v1/evaluations \
     -H "Content-Type: application/json" -H "X-Evaluation-Token: $EVALUATION_SERVICE_TOKEN" \
     -d '{"taskId":1,"scriptText":"[导入]同学们好，今天学习分数。[新授]认识分子分母。[练习]完成练习。[小结]总结。[作业]课后练习。"}'
```

> 说明：`X-Evaluation-Token` 必须取自部署环境变量 `EVALUATION_SERVICE_TOKEN`，
> 仓库内不提供任何可用的默认值（避免示例值被误用为生产凭据）。

配置热更新示例（Nacos Open API；也可在 http://127.0.0.1:8848/nacos 控制台编辑）：

```bash
curl -X POST http://127.0.0.1:8848/nacos/v1/cs/configs ^
  -d "dataId=gateway-service.properties" -d "group=DEFAULT_GROUP" -d "content=rateLimit.evaluation.qps=2"
# 3 秒内生效：评测接口每秒超过 2 次返回 HTTP 429（带 TraceId）；改回 0 即恢复不限流
```

## 测试

```powershell
mvn -f gateway-service/pom.xml verify
```

单元测试覆盖：TraceId 解析 / 路由服务映射、Nacos 实例与配置解析、固定窗口限流器、限流阈值解析。
