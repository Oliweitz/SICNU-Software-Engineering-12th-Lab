# MySQL binlog 数据恢复手册

> 对应答辩评分表「日志技术」第 (4) 点：**能否根据日志恢复数据库数据**。
>
> 本项目数据库日志体系包含两层：
> 1. 应用层：`sys_log`（操作日志/登录日志/异常日志，AOP 自动采集，Redis Streams 可靠写入，可查询/导出/审计）——用于**定位是谁、在什么时间、通过哪个接口改了什么**；
> 2. 数据库层：MySQL **binlog（ROW + FULL 行镜像）**——用于**真正把被误改/误删的数据恢复回来**。应用日志负责「溯源与定界」，binlog 负责「按时间点/按行恢复」。

## 1. 前置条件（本机已核对）

```sql
SHOW VARIABLES LIKE 'log_bin';            -- 期望 ON
SHOW VARIABLES LIKE 'binlog_format';      -- 期望 ROW
SHOW VARIABLES LIKE 'binlog_row_image';   -- 期望 FULL（记录完整前镜像/后镜像）
SHOW VARIABLES LIKE 'log_bin_basename';   -- 如 C:\ProgramData\MySQL\MySQL Server 8.0\Data\COOLINTERNET-bin
```

- 本机 MySQL 8.0.45 已满足：`log_bin=ON`、`binlog_row_image=FULL`（`binlog_format=ROW`）；
- `binlog_row_image=FULL` 是**行级精准恢复的关键**：UPDATE/DELETE 的 `### WHERE` 块带完整旧值（before-image），可据此还原被改字段；
- 生产/重要环境应同时配置定期全量备份（`mysqldump --single-transaction --source-data=2`）与 binlog 归档，恢复时先还原最近全量备份，再回放其后的 binlog（point-in-time recovery）。

## 2. 工具与脚本

- 分析（可读 before/after image）：`scripts/binlog-recover.ps1 -Mode Analyze`
- 回放（整库时间点恢复）：`scripts/binlog-recover.ps1 -Mode Replay`（默认 dry-run，加 `-Apply` 才执行）
- 依赖本机 MySQL 自带 `mysqlbinlog.exe` / `mysql.exe`（`C:\Program Files\MySQL\MySQL Server 8.0\bin`），默认读取 `C:\ProgramData\MySQL\MySQL Server 8.0\Data` 的 `*-bin.index` 自动找 binlog；可通过 `-Binlog` 指定文件/文件列表。
- 口令从环境变量 `DB_PASSWORD` 读取（`-Apply` 时），脚本不硬编码密码。

## 3. 场景一：行级精准恢复（误改/误删单条记录）

适合「演示数据被误改」「某条试讲报告/题库/任务被修改」这类场景，无需整库回滚。

### 3.1 先用应用日志定界

1. 管理员登录 → 系统日志中心（或 `GET /api/v1/logs?keyword=<业务关键字>&startTime=...&endTime=...`）查到误操作时间、操作人、接口与参数；
2. 或者直接看表数据（如 `SELECT * FROM evaluation_report WHERE trial_id=1`）确认被改坏的值。

### 3.2 用 binlog 找到「改坏前」的完整旧值

```powershell
# 查看最近 binlog 中 question_bank 表 id=6 的行事件（Analysis 不修改数据库）
powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 `
  -Mode Analyze -Table question_bank -Id 6
```

输出文件位于 `reports/binlog-analyze-<时间>.sql`，形如：

```sql
### UPDATE `ai_trial_platform`.`question_bank`
### WHERE
###   @1=6
###   @2='MATH'
###   ...
### SET
###   @1=6
###   @2='MATH'
###   ...
```

- `INSERT`：`### SET` 是插入后镜像 → 误插入时按主键 `DELETE`；
- `DELETE`：`### WHERE` 是删除前镜像 → 按旧值重新 `INSERT`；
- `UPDATE`：`### WHERE` = 改前旧值，`### SET` = 改后新值 → 构造补偿 `UPDATE ... SET 旧值 WHERE id=...`（注意只改目标列，避免覆盖其他并发修改）。

### 3.3 生成补偿 SQL 并先在事务中验证

```sql
START TRANSACTION;
UPDATE evaluation_report SET total_score = 80.9, evaluator_type = 'RULE' WHERE id = 1;
SELECT total_score, evaluator_type FROM evaluation_report WHERE id = 1;  -- 核对
-- 确认无误：COMMIT;  有问题：ROLLBACK;
```

> 本项目的 `trial` / `evaluation_report` / `task` 等表以逻辑删除为主，普通业务删除可通过 `deleted=0` 恢复；物理误删/误更新用上述 binlog 前镜像恢复。
> 历史实例：2026-12-20 联调远程评测时误将 trial 1 的报告从 80.9（RULE）改为 82.8（HYBRID），通过 `mysqlbinlog --base64-output=DECODE-ROWS -v` 读取 `WHERE` 前镜像恢复原值并清理关联证书/通知，验证了本手册流程。

## 4. 场景二：整库时间点回放（point-in-time recovery）

适合「批量误操作/脚本误刷」需要回退到某个时间点：

1. **停止写流量**（停应用或切只读），避免新写入与回放冲突；
2. 还原最近的全量备份（如 `mysql -u root -p ai_trial_platform < backup.sql`）；
3. 回放备份时间点到事故时间点之前的 binlog：

```powershell
# dry-run 先确认命令
powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 `
  -Mode Replay -StartTime "2026-12-21 18:00:00" -StopTime "2026-12-21 19:00:00"

# 确认无误后加 -Apply（从环境变量 DB_PASSWORD 读取口令）
powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 `
  -Mode Replay -StartTime "2026-12-21 18:00:00" -StopTime "2026-12-21 19:00:00" -Apply
```

- 多文件：`-Binlog COOLINTERNET-bin.000123,COOLINTERNET-bin.000124`；
- 脚本使用 `mysqlbinlog --skip-gtids --database=ai_trial_platform`，只回放目标库事件并跳过 GTID 冲突；`--stop-datetime` 必须落在误操作之前；
- 回放后立刻核对关键表（`trial` / `evaluation_report` / `sys_user` 等）并重新验证登录/核心接口；若有误，重复步骤 2-3。

## 5. 安全与注意事项

- binlog 包含业务明文数据（如手机号/邮箱），`Data` 目录与 `reports/binlog-*.sql` 属于敏感文件，仅限本机/运维访问，分析完成后按需清理；
- 恢复前优先在测试库（如 `ai_trial_platform_restore_test`）演练补偿 SQL，避免二次破坏；
- 开启 `log_bin=ON` 会有磁盘增长，生产需配置 `binlog_expire_logs_seconds`/归档策略；本机由 MySQL 默认保留策略管理；
- `sys_log` 是应用审计日志（只追加、不可改），记录「发生了什么」；binlog 是数据库物理日志（ROW+ FULL），记录「每一行怎么变」——二者配合完成**定位 → 定界 → 恢复 → 验证**闭环。
