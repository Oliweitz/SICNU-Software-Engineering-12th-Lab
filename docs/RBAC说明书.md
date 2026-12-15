# RBAC 说明书（基于当前代码）

> 本文以**当前工作区代码**（`main` @ `e3af2ec`，迭代 5 完成态）为准，不是设计构想。
> 事实来源优先级：① `src/main/java/**`（行为以代码为准）；② `docs/init.sql`（表结构与种子唯一权威源）；
> ③ `docs/认证与授权设计.md`、`docs/技术方案.md`（身份认证与总体设计背景）。
> 若文档与代码不一致，以代码为准，差异集中记录在第 11 节。

## 1. 设计要点

本工程采用 **Spring Security 6 + JWT + 权限码（permission code）** 的 RBAC，并在角色基线之上支持**用户级覆盖**：

```
有效权限 = （用户所属角色的权限并集 ∪ GRANT）− DENY
```

四条硬约束：

1. **令牌只放身份**（`sub`=userId、`username`、`realName`、`tv`=tokenVersion），**不放角色与权限码**；
2. 每个请求由 `JwtAuthenticationFilter` 调 `RbacService.loadAuthority` **现查数据库**，把 `ROLE_<roleCode>` 与裸权限码装进 `SecurityContext`；
3. 业务接口的判据只能是**权限码**：`@PreAuthorize("hasAuthority(...)")`，代码中不写 `if (role == TEACHER)`；
4. 授权变更（角色授权、用户覆盖、逻辑删号、改密）**下一次请求即生效**，无需重新登录、无需清缓存。

角色（STUDENT / TEACHER / ADMIN）只是"权限点的集合"，**不是**鉴权判据。

## 2. 数据模型

RBAC 直接涉及 6 张表（`docs/init.sql` 5.3）：

| 表 | 作用 | 关键列 | 唯一键 / 索引 |
|---|---|---|---|
| `sys_user` | 用户主体 | `id`、`username`、`password`(BCrypt)、`real_name`、`major`、`grade`、`phone`、`email`、`token_version`、审计列、`deleted` | `uk_username(username)` |
| `sys_role` | 角色字典 | `id`、`role_code`、`role_name`、`description` | `uk_role_code(role_code)` |
| `sys_permission` | 权限点字典 | `id`、`perm_code`、`perm_name`、`module`、`perm_type`、`sort_no` | `uk_perm_code(perm_code)`、`idx_module(module)` |
| `sys_user_role` | 用户—角色（N:N） | `user_id`、`role_id`、`created_at` | `uk_user_role(user_id, role_id)`、`idx_role_id(role_id)` |
| `sys_role_permission` | 角色—权限（N:N） | `role_id`、`permission_id`、`created_at` | `uk_role_permission(role_id, permission_id)`、`idx_permission_id(permission_id)` |
| `sys_user_permission` | **用户—权限覆盖**（N:N + 效果） | `user_id`、`permission_id`、`effect`(GRANT/DENY)、`created_at`、`updated_at` | `uk_user_permission(user_id, permission_id)`、`idx_permission_id(permission_id)` |

相关但职责不同的两张表：

- `sys_user_identity`：CAS / OIDC 外部身份 → 本地用户绑定（R-8：统一认证只确认身份，**不自动建号**，授权仍以本地 RBAC 为准）；
- `mock_sso_account`：仅演示用的模拟学校账号。

结构约定：

- 角色**不在** `sys_user` 表内（V3 已删 `sys_user.role` 列与 `user_role` 字典），一个用户可持有多个角色；
- 全部为**逻辑外键**（不建物理 FOREIGN KEY），父行存在性由应用层保证，外键列均有索引；
- `sys_user_permission` **没有 `deleted` 列**：解除覆盖即物理删除（恢复"继承角色"），`effect` 可在 GRANT/DENY 间修改，靠 `updated_at` 留痕；
- `sys_user.token_version`（V14 引入）：改密 / 重置密码后 +1，使**已签发的旧 JWT 立即失效**。

## 3. 角色与权限点

### 3.1 角色（`common/enums/Role.java`，与 `sys_role.role_code` 一一对应）

| role_code | 名称 | 定位 |
|---|---|---|
| `STUDENT` | 师范生 | 查看本班任务、提交试讲、查看报告与证书、浏览题库资源 |
| `TEACHER` | 教师 | 建班与学生管理、发布/关闭任务、批阅点评、班级统计与导出 |
| `ADMIN` | 管理员 | 用户与角色权限维护、字典维护、题库资源维护、全局统计、系统日志 |

### 3.2 权限点（21 个，`perm_code` = `模块:动作`）

| id | perm_code | 名称 | module |
|---|---|---|---|
| 1 | `user:read` | 查看用户 | user |
| 2 | `user:manage` | 管理用户 | user |
| 3 | `clazz:read` | 查看班级 | clazz |
| 4 | `clazz:manage` | 管理班级 | clazz |
| 5 | `task:read` | 查看任务 | task |
| 6 | `task:manage` | 发布/关闭任务 | task |
| 7 | `trial:submit` | 提交试讲 | trial |
| 8 | `trial:read` | 查看试讲 | trial |
| 9 | `report:read` | 查看评测报告 | report |
| 10 | `review:manage` | 批阅与点评 | review |
| 11 | `resource:read` | 查看题库与资源 | resource |
| 12 | `resource:manage` | 维护题库与资源 | resource |
| 13 | `dict:read` | 查看数据字典 | dict |
| 14 | `dict:manage` | 维护数据字典 | dict |
| 15 | `stats:self` | 查看个人统计 | stats |
| 16 | `stats:class` | 查看班级统计 | stats |
| 17 | `stats:global` | 查看全局统计 | stats |
| 18 | `cert:read` | 查看达标证书 | cert |
| 19 | `permission:manage` | 维护角色与权限 | user |
| 20 | `log:read` | 查看系统日志 | log |
| 21 | `log:export` | 导出系统日志 | log |

代码侧对应 `com.example.common.constants.PermissionCodes`：21 个 `public static final String` + `ALL` 集合。
**新增权限点必须先改 `init.sql` 再补常量**，两者不一致由 `RbacSeedConsistencyTest` 拦截。

### 3.3 角色—权限矩阵（默认种子）

| 权限点 | STUDENT | TEACHER | ADMIN |
|---|---|---|---|
| `user:read` / `user:manage` | — | — | ✅ |
| `clazz:read` / `clazz:manage` | ✅ | ✅ | ✅ |
| `task:read` | ✅ | ✅ | ✅ |
| `task:manage` | — | ✅ | ✅ |
| `trial:submit` | ✅ | — | ✅ |
| `trial:read` / `report:read` | ✅ | ✅ | ✅ |
| `review:manage` | — | ✅ | ✅ |
| `resource:read` | ✅ | ✅ | ✅ |
| `resource:manage` | — | — | ✅ |
| `dict:read` / `dict:manage` | — | — | ✅ |
| `stats:self` | ✅ | — | ✅ |
| `stats:class` | — | ✅ | ✅ |
| `stats:global` | — | — | ✅ |
| `cert:read` | ✅ | ✅ | ✅ |
| `permission:manage` | — | — | ✅ |
| `log:read` / `log:export` | — | — | ✅ |

授权数量：**STUDENT 8 / TEACHER 10 / ADMIN 21**（`init.sql` 种子：角色 3 行、权限点 21 行、授权 39 行），由 `RbacSeedConsistencyTest#rolePermissionCounts` 断言。学生侧的 `clazz:read` 于 V18 补齐——此前班级读接口只要求登录，权限点处于"空转"状态，现已由 `ClazzController` 的 `hasAnyAuthority(clazz:read, clazz:manage)` 真正落地。

## 4. 权限计算规则

`PermissionOverrideResolver`（纯函数，可单测）实现：

| 场景 | 角色基线有 | 用户覆盖 | 最终 |
|---|---|---|---|
| 正常继承 | 有 | 无 | ✅ 有 |
| 额外授予 | 无 | `GRANT` | ✅ 有 |
| 单独收回 | 有 | `DENY` | ❌ 无 |
| 空覆盖 | 无 | 无 | ❌ 无 |

规则细节：

- **DENY 优先级最高**：即使通过某个角色持有该权限，也会被单独收回；
- 覆盖只对**存在的权限点**生效：`RbacServiceImpl` 用 `activePermissionIds` 过滤历史脏数据，避免统计口径与权限点列表不一致；
- `effect` 取值受字典 `user_perm_effect`（GRANT / DENY）约束，非法值直接 400。

## 5. 代码地图

| 层次 | 类 / 文件 | 职责 |
|---|---|---|
| 枚举 | `common/enums/Role.java` | STUDENT / TEACHER / ADMIN |
| 常量 | `common/constants/PermissionCodes.java` | 21 个权限码 + `ALL`，供 `@PreAuthorize` 与前端共用 |
| 实体 | `module/user/entity/`：`SysUser`、`SysRole`、`SysPermission`、`SysUserRole`、`SysRolePermission`、`SysUserPermission` | MyBatis-Plus 实体 |
| Mapper | `module/user/mapper/` 同名 6 个 | 授权读取与维护 |
| 计算 | `module/user/service/PermissionOverrideResolver` | GRANT/DENY 合并纯函数 |
| 服务 | `module/user/service/RbacService` + `impl/RbacServiceImpl` | 授权查询、角色授权、用户覆盖、分页摘要 |
| 接口 | `module/user/controller/RbacController` | `/api/v1/rbac/**` 七个端点 |
| 登录 | `module/user/controller/AuthController` + `service/impl/AuthServiceImpl` | 密码/验证码/注册/找回/CAS 登录，签发 JWT |
| 令牌 | `security/JwtUtil.java` | 签发/解析；`isTokenVersionStale` 判版本 |
| 过滤器 | `security/JwtAuthenticationFilter.java` | 每请求回查授权 + 版本校验 + 注入 authorities |
| 安全配置 | `config/SecurityConfig.java` | 白名单、CORS、安全响应头、401/403 统一响应 |
| 上下文 | `security/LoginUser.java`、`security/UserContext.java` | 当前请求用户（ThreadLocal，finally 清理） |

## 6. 鉴权链路

### 6.1 登录

1. `POST /api/v1/auth/login` → `AuthServiceImpl.login`；
2. 按 `username` 查 `sys_user`，`BCryptPasswordEncoder.matches` 校验密码；用户不存在与密码错误统一提示"用户名或密码错误"，避免账号枚举；失败次数由 `LoginAttemptService` 限制；
3. `RbacService.loadAuthority(user)` 现查角色与**有效**权限码（含用户覆盖），并带出 `tokenVersion`；
4. `JwtUtil.generateToken` 签发令牌：`sub`、`username`、`realName`、`tv`，有效期 `jwt.expire-hours`；
5. 返回 `LoginResponse`：`token`、`tokenType`、`expiresIn`、`userId`、`username`、`realName`、`phoneMasked`、`emailMasked`、`roles`、`permissions`（登录后即可渲染菜单，无需再调 `/rbac/me`）。

其它登录入口（验证码登录、注册后自动登录、CAS 单点）走同一条 `loadAuthority` + 签发流程；注册成功后由 `rbacService.assignRole(userId, Role.STUDENT)` 幂等授予默认角色。

### 6.2 每个请求

1. `JwtAuthenticationFilter` 读取 `Authorization: Bearer <token>`；
2. `JwtUtil.parseToken` 校验签名/过期，失败抛 `BizException(UNAUTHORIZED)`——**不直接写响应**，只清空上下文，交给 `SecurityConfig` 的 `authenticationEntryPoint` 统一 401；
3. `loadAuthority` **回查** `sys_user`（不存在或已逻辑删除 → 401）；
4. `JwtUtil.isTokenVersionStale(token.tv, db.token_version)` 不一致 → 判定"登录状态已失效"，401（改密/重置后旧令牌立即作废）；
5. authorities = `ROLE_<roleCode>`（每个角色一个）+ 裸权限码（如 `task:manage`）；
6. 注入 `SecurityContext` 与 `UserContext`；请求结束 `finally` 中 `UserContext.clear()`。

### 6.3 鉴权判定顺序

`SecurityConfig` 的规则按声明顺序匹配：

| 顺序 | 匹配 | 策略 |
|---|---|---|
| 1 | `OPTIONS /**` | 放行（CORS 预检） |
| 2 | `GET /api/v1/dicts/**` | 放行（前端字典渲染） |
| 3 | `/ws/**` | 放行（WebSocket 握手，连接内另行校验） |
| 4 | `/actuator/health`、`/actuator/health/**`、`/actuator/prometheus`、`/v3/api-docs/**`、`/swagger-ui/**`、`/swagger-ui.html` | **仅本机回环**（`127.0.0.1` / `::1`），避免暴露服务存在性、运行指标与接口文档 |
| 5 | `/api/v1/auth/captcha`、`/login`、`/login/code`、`/code/send`、`/register`、`/password/reset`、`/cas/**`、`/error` | 放行 |
| 6 | `/actuator/loggers/**`、`/actuator/metrics/**` | `permission:manage` |
| 7 | 其余 | `authenticated()` |

方法级鉴权由 `@EnableMethodSecurity` 开启，全部使用常量引用写法：

```java
@PreAuthorize("hasAuthority(T(com.example.common.constants.PermissionCodes).TASK_MANAGE)")
```

已落地的模块级映射（共 60+ 处）：

| 模块 | 端点权限码 |
|---|---|
| `clazz` / `clazz_group` | `clazz:manage`；查询类为 `clazz:read` 或 `clazz:manage`（学生已持有 `clazz:read`，Service 层再按身份裁剪可见范围） |
| `task` | 查询 `task:read`；建/改/关/删 `task:manage` |
| `trial` | 提交/上传 `trial:submit`；查看/下载 `trial:read` |
| `review` | 提交点评 `review:manage`；查看 `trial:read` |
| `report` | `report:read` |
| `resource` / `question_bank` | 查询 `resource:read`；维护 `resource:manage` |
| `stats` | `stats:class`、`stats:global`（个人统计另有服务层数据范围校验） |
| `cert` | `cert:read` |
| `log` | 查看 `log:read`；导出 `log:export` |
| `classroom` / `live` | `trial:read` |
| `liveeval`（课堂讲解实时评测） | 类级 `hasAnyAuthority(trial:submit, trial:read)` |
| `demo`（Kafka+Flink 演示） | 无权限码，仅 `@Profile("demo-kafka")` 生效 + 已登录 |
| `asr` | `trial:submit` |
| `rbac` | `permission:manage`（`/me` 仅需已登录） |

拒绝结果：未认证 → **401** `Result{UNAUTHORIZED}`；已认证但无权限 → **403** `Result{FORBIDDEN}`。两者由 `SecurityConfig.writeError` 用 `ObjectMapper` 直写，不经过 `GlobalExceptionHandler`。

### 6.4 安全响应头与 CORS

- 响应头：HSTS（含子域，1 年）、`Content-Security-Policy: default-src 'self'; frame-ancestors 'none'`、`Referrer-Policy: strict-origin-when-cross-origin`、`Permissions-Policy: geolocation=(), microphone=(), camera=()`；
- CORS：`http://localhost:*` 与 `http://127.0.0.1:*`（Vite 用 `--host 127.0.0.1` 时 `Origin` 会是 127.0.0.1），允许凭证，`maxAge=3600`；
- 必须在安全层登记 CORS：过滤器链先于 `DispatcherServlet` 执行，否则预检会被认证拦截。

## 7. 接口清单（前缀 `/api/v1`）

| 方法 | 路径 | 权限要求 | 说明 |
|---|---|---|---|
| GET | `/rbac/me` | 已登录 | 当前用户 `userId/username/realName/roles/permissions`；前端菜单与按钮的数据源 |
| GET | `/rbac/permissions` | `permission:manage` | 全部权限点（授权界面勾选项），按 `sort_no` 升序 |
| GET | `/rbac/roles` | `permission:manage` | 各角色当前授权（`roleCode`、`roleName`、`permissionIds`） |
| PUT | `/rbac/roles/{roleCode}/permissions` | `permission:manage` | **覆盖式**替换某角色权限点集合 |
| GET | `/rbac/users` | `permission:manage` | 用户授权摘要分页（`keyword`、`pageNum`、`pageSize≤100`）：角色、基线权限数、有效权限数、GRANT/DENY 数 |
| GET | `/rbac/users/{userId}/permissions` | `permission:manage` | 逐权限点详情：`roleGranted` / `effect` / `effective` |
| PUT | `/rbac/users/{userId}/permissions` | `permission:manage` | **整体替换**某用户的覆盖；空列表 = 清空覆盖、恢复继承角色 |

与 RBAC 配套的管理端接口（同样只争权限码，不判角色）：

| 方法 | 路径 | 权限要求 | 说明 |
|---|---|---|---|
| GET | `/users` | `user:read` | 用户分页（`keyword`、`pageNum`、`pageSize≤100`、`includeDeleted`），带角色码与 `deleted` 标记 |
| POST | `/users` | `user:manage` | 新建用户；`PasswordPolicy` 校验 + BCrypt，角色为空默认 `STUDENT` |
| PUT | `/users/{id}` | `user:manage` | 修改真实姓名 / 专业 / 年级 / 手机 / 邮箱 |
| PUT | `/users/{id}/password` | `user:manage` | 管理员重置密码，`token_version` +1 → 该用户旧令牌立即失效 |
| PUT | `/users/{id}/roles` | `user:manage` | 整体替换角色，**不能调整自己** |
| DELETE | `/users/{id}` | `user:manage` | 逻辑删除并清理 `sys_user_role` / `sys_user_permission`，**不能删除自己** |
| POST | `/users/{id}/restore` | `user:manage` | 恢复逻辑删除用户；角色关系已被清除，恢复后统一重置为 `STUDENT`，个性化覆盖不还原 |
| GET | `/dicts/{dictType}/items` | `dict:read` | 该字典全部项（含停用），供管理页回显 |
| POST/PUT/DELETE | `/dicts`、`/dicts/{dictType}`、`/dicts/{dictType}/items/**` | `dict:manage` | 字典类型与字典项的增删改（详见《技术方案》§7） |

请求体示例：

```json
// PUT /rbac/roles/TEACHER/permissions
{ "permissionIds": [3, 4, 5, 6, 8, 9, 10, 11, 16, 18] }

// PUT /rbac/users/12/permissions
{ "overrides": [ { "permissionId": 17, "effect": "GRANT" },
                 { "permissionId": 6,  "effect": "DENY"  } ] }
```

## 8. 管理操作与保护规则

### 8.1 角色授权（`replaceRolePermissions`）

1. `roleCode` → `Role` 枚举（`toUpperCase` 后严格匹配，非法值 400）；
2. 角色不存在 404；
3. `permissionIds` 去重（`LinkedHashSet`），逐个校验存在性，数量不符 400；
4. `@Transactional` 内**先删后插**（全量替换，不是增量）；
5. 记录 `log.info("角色权限已更新: role=..., permissions=...")`。

### 8.2 用户覆盖（`replaceUserPermissionOverrides`）

1. 目标用户不存在 404；操作者未登录 401；
2. **不能调整自己的权限**：`operatorId.equals(userId)` 直接 400（"请由其他管理员操作"），防止管理员把自己锁死；
3. 校验 effect ∈ {GRANT, DENY}、同一权限点不得重复（`putIfAbsent` 检测）；
4. 校验权限点 id 全部存在；
5. **差量更新**：未变化的覆盖保留 `created_at`，只删除取消项、插入新增项、更新效果变更项；
6. 记录 `log.info(...)` 含操作者、目标用户、GRANT/DENY 数量与完整覆盖表——可作为"越权排查"审计线索。

### 8.3 角色分配

`assignRole(userId, role)` 幂等：已持有该角色时直接返回，注册默认给 `STUDENT`。

## 9. 前端接入

1. 登录响应已带 `roles` 与 `permissions`，登录后可直接渲染菜单，无需再调 `/rbac/me`；
2. 刷新页面或权限可能已变时调 `/rbac/me` 取最新权限码；
3. 菜单/按钮显隐按权限码判断：`permissions.includes('task:manage')`，**不要**按角色判断；
4. 统一错误处理：**先判 HTTP 401/403，再判 `code != 0`**（业务错误恒为 HTTP 200）；
5. 401 → 清 token 跳登录页；403 → 提示"无权限访问"；
6. 管理端页面：先 `GET /rbac/users` 定位用户，再 `GET /rbac/users/{id}/permissions` 回显，保存时 `PUT` 提交**完整**覆盖列表（漏传即删除）。

## 10. 测试与验收

自动化测试：

| 测试类 | 覆盖点 |
|---|---|
| `RbacSeedConsistencyTest` | 权限码与 `init.sql` 种子一致；角色授权数 7/10/21；`sys_user` 无 `role` 列；`sys_user_permission` 表与 `user_perm_effect` 字典已登记 |
| `PermissionOverrideResolverTest` | GRANT/DENY 合并规则与非法 effect 异常 |
| `JwtUtilTest` | 签发/解析、篡改与过期、`isTokenVersionStale` |

手工验收 SQL：

```sql
-- 角色授权概况（预期 3 行：STUDENT 7 / TEACHER 10 / ADMIN 21）
SELECT r.role_code, COUNT(rp.permission_id) AS perm_cnt
FROM sys_role r LEFT JOIN sys_role_permission rp ON rp.role_id = r.id
GROUP BY r.role_code ORDER BY r.id;

-- 某用户的有效权限（基线 ∪ GRANT − DENY）
SELECT DISTINCT p.perm_code
FROM sys_permission p
WHERE p.id IN (
    SELECT rp.permission_id FROM sys_user_role ur
    JOIN sys_role_permission rp ON rp.role_id = ur.role_id
    WHERE ur.user_id = ?
    UNION
    SELECT up.permission_id FROM sys_user_permission up
    WHERE up.user_id = ? AND up.effect = 'GRANT'
)
AND p.id NOT IN (
    SELECT up.permission_id FROM sys_user_permission up
    WHERE up.user_id = ? AND up.effect = 'DENY'
)
ORDER BY p.perm_code;
```

接口自测顺序：

1. 登录拿 token → `GET /rbac/me` 核对 `permissions`；
2. 用 STUDENT 令牌调 `GET /rbac/permissions` → 期望 **403**；
3. 用 ADMIN 令牌调同一接口 → 期望 **21 条**；
4. 管理员给某学生 `GRANT` `stats:class` → 该学生下一次请求即可访问班级统计；
5. 管理员给某教师 `DENY` `task:manage` → 该教师下一次请求建任务即 403；
6. 改密后用旧 token 请求任意接口 → 期望 **401**（`token_version` 失效）。

## 11. 已知限制与常见坑

1. **授权覆盖面**：RBAC 管理端、用户管理（`user:read`/`user:manage`）、字典维护（`dict:read`/`dict:manage`）与全部业务控制器均已加 `@PreAuthorize`，21 个权限点全部有实际用途；但细粒度**数据范围**（如"只能看本班"）不属 RBAC 职责，由各 Service 校验（见 `StatsService` 注释）。
2. **令牌不含授权信息**：不要从 JWT 里读角色/权限，也不要把权限塞进令牌"省一次查询"——否则授权变更无法即时生效。
3. **PUT 是全量替换**：角色授权与用户覆盖都是"提交什么就是什么"，漏传即删除。前端必须提交完整集合。
4. **DENY 优先**：同时存在角色基线与 DENY 时以 DENY 为准，排查"权限消失"先查 `sys_user_permission`。
5. **不能调自己的权限**：`PUT /rbac/users/{自己}/permissions` 恒 400；需要改自己的权限只能由另一名 ADMIN 操作。
6. **角色码大小写**：接口入参 `toUpperCase` 后严格匹配枚举，库里 `role_code` 必须是 `STUDENT`/`TEACHER`/`ADMIN`。
7. **唯一键与逻辑删除**：`uk_user_role`、`uk_role_permission`、`uk_user_permission` 不感知 `deleted`；角色授权采用"先物理删再插"，用户覆盖采用差量更新，正常路径不会触发唯一键冲突。
8. **种子与常量双源**：`init.sql` 是权威源，`PermissionCodes` 是代码镜像，必须成对改动。
9. **健康检查、指标与接口文档只给本机**：`/actuator/health(/**)`、`/actuator/prometheus`、`/v3/api-docs/**`、`/swagger-ui/**` 仅回环地址可访问，容器/探活需从本机，或单独规划内网端口策略。
10. **`/ws/**` 在安全链放行**：WebSocket 握手不再走 `authenticated()`，连接内的身份与 Origin 校验在 WebSocket 层自行完成，新增 WS 通道时务必补齐该校验。
11. **统一认证不等于授权**：CAS/OIDC 只确认身份，未绑定 `sys_user_identity` 的用户不会自动建号，也不获得任何权限码。

## 12. 相关文档

- 表结构、索引、种子、校验查询：`docs/init.sql`（1.5 约束 R-7/R-8、5.3 表、5.4 种子、6.5 数据质量校验）；
- 增量迁移：`docs/migration/V3__rbac.sql`（角色模型）、`V5__user_permission.sql`（用户覆盖）、`V14__token_version.sql`（令牌版本）；
- 登录方式、验证码、CAS、令牌细节：`docs/认证与授权设计.md`；
- 总体架构与接口全量清单：`docs/技术方案.md`（§5 数据模型、§7 接口）。
