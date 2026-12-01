# 成员5 → 全组交接说明

## 1. 我交付什么

| 交付项 | 位置 | 说明 |
| --- | --- | --- |
| 检票服务源码 | `checkin-service/src/main/java/edu/cinema/**` | Shiro 权限、一次性核销、ES 检索、Prometheus 埋点 |
| 可执行 JAR | `bin/checkin-service-1.0.0.jar` | 打包脚本生成；本源码包不含未构建的二进制 |
| MySQL 建表 | `checkin-service/src/main/resources/db/schema.sql` | ticket / checkin_record / outbox_event |
| ES 索引模板 | `checkin-service/src/main/resources/es/*.json` | `cinema-checkin-v1`、`cinema-order-v1` |
| 监控配置 | `monitoring/` | Prometheus 抓取 + Grafana 面板 |
| 测试与证据规范 | `docs/TESTING.md`、`evidence/README.md` | 不提供伪造 PASS |

## 2. 全组必须遵守的边界

1. **鉴权不叠加**：主业务 API 用成员2的 Spring Security + JWT；检票管理端独立用 Shiro。不要把 `cinema-security` 依赖加进 `checkin-service`。
2. **路径不冲突**：成员2的 FilterChain 已声明 `/ticket-admin/** denyAll`；成员5服务只暴露 `/ticket-admin/api/**`，另提供 `/internal/search/orders` 供内部调用。`/api/search/orders` 仍由主业务 API 暴露给前端。
3. **用户表共用**： Shiro Realm 读成员2的 `cinema_user`，角色必须是 `CHECKER` 或 `ADMIN`；`USER` 不能检票。密码哈希用 `BCryptPasswordEncoder(12)`，与成员2一致。
4. **ES 最终一致**：检索结果只用于历史查询。检票资格、支付状态、座位状态必须回 MySQL 主库。
5. **核销唯一性**：三层防线 = MySQL 条件更新 `checked_in=0` + `checkin_record.ticket_id` 唯一索引 + 事务内 outbox。任何一层都不能省。

## 3. 检票端接入指南（登录路径 / 请求示例 / 会话使用）

> 以下内容全部来自真实 HTTP 探测（`evidence/session-probe.json`），不是臆测。默认业务端口 `8082`，管理端口 `18082`；
> 本地演示用 dev/H2 profile 时账号为 `checker01` / `CinemaDemo123!`（仅演示，真实环境由成员2在 `cinema_user` 建 CHECKER 账号）。

### 3.1 登录路径

| 项 | 值 |
| --- | --- |
| 方法 + 路径 | `POST /ticket-admin/api/login` |
| Content-Type | `application/x-www-form-urlencoded`（表单参数，不是 JSON） |
| 参数 | `username`、`password` |
| 权限 | anon（无需登录即可访问） |
| 成功响应 | HTTP 200 + JSON，并下发 `JSESSIONID` Cookie |

真实响应体（2026-12-01 探测）：

```json
{"authenticated":true,"username":"checker01","roles":["CHECKER"],"permissions":["checkin:verify","search:history"]}
```

失败时返回 4xx/5xx（如账号不存在为 500 + `UnknownAccountException`），前端按非 200 处理即可，不要把异常栈暴露给用户。

### 3.2 登录 + 核销请求示例（可直接复制）

```bash
BASE=http://localhost:8082

# 1) 登录：保存 Cookie 容器，后续请求带上
curl -c cookies.txt -X POST "$BASE/ticket-admin/api/login" \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  -d 'username=checker01&password=CinemaDemo123!'
# -> 200 {"authenticated":true,"username":"checker01","roles":["CHECKER"],
#         "permissions":["checkin:verify","search:history"]}

# 2) 核销（带会话 Cookie）
curl -b cookies.txt -X POST "$BASE/ticket-admin/api/checkin" \
  -H 'Content-Type: application/json' \
  -d '{"ticketCode":"TKT-DEMO-0001","showtimeId":9}'
# -> 200 {"status":"SUCCESS","message":"检票成功","ticketCode":"TKT-DEMO-0001",
#         "checkinNo":"CK...","checkedAt":"..."}

# 3) 重复核销同一张票（幂等，业务失败仍是 HTTP 200）
curl -b cookies.txt -X POST "$BASE/ticket-admin/api/checkin" \
  -H 'Content-Type: application/json' \
  -d '{"ticketCode":"TKT-DEMO-0001","showtimeId":9}'
# -> 200 {"status":"ALREADY_CHECKED_IN","message":"该票券已核销，请勿重复使用",...}

# 4) 历史检索（带会话 Cookie）
curl -b cookies.txt "$BASE/ticket-admin/api/search?keyword=TKT-DEMO-0001&checkedIn=true"
# -> 200 {"total":0,"hits":[],"tookMillis":0,"indexMayLag":true}
```

> `indexMayLag=true` 是固定返回，表示 ES 为最终一致性索引、数据可能短暂滞后；检索结果不参与检票资格判断。

### 3.3 会话使用方式（Shiro Session，不是 JWT）

1. **会话载体**：登录成功后服务端通过 `Set-Cookie: JSESSIONID=...; Path=/; HttpOnly` 下发会话；真实探测到的属性为 `Path=/` + `HttpOnly`。
2. **后续请求**：所有 `/ticket-admin/api/**`（除 login、denied）必须携带该 Cookie。curl 用 `-b cookies.txt`；浏览器 fetch 需设置 `credentials: 'include'`（同源）或 `credentials: 'omit'` 不适用；跨域时后端需允许 `Access-Control-Allow-Credentials: true` 且 `Allow-Origin` 不能为 `*`。
3. **未登录行为**：直接访问受保护接口（如 `/ticket-admin/api/search`）会返回 **HTTP 302**，Location 指向 `/ticket-admin/api/login;jsessionid=...`（真实探测结果）。前端若用 AJAX，应拦截 302 并跳转到登录页；不要用 200/401 的假设去判断。
4. **权限模型**：`CHECKER` 拥有 `checkin:verify`、`search:history`；`ADMIN` 额外有 `metrics:read`；`USER` 无检票权限。过滤器与 Controller 都做了二次校验。
5. **退出登录**：当前实现未暴露独立 logout 端点；前端清理会话请调用容器登出或关闭浏览器会话，服务端会话随容器超时失效。
6. **不要用主业务的 JWT**：检票端与主业务 API 是两套鉴权，不要把成员2的 Bearer Token 发到 `/ticket-admin/**`，也不要把 JSESSIONID 发到主业务 `/api/**`。

### 3.4 排障速查

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 登录返回 500 `UnknownAccountException` | `cinema_user` 无该账号或密码哈希不匹配 | 用成员2 schema 建 CHECKER 账号，BCrypt(12) 哈希 |
| 访问接口 302 到 login | 未带 JSESSIONID 或会话过期 | 重新登录并携带 Cookie |
| 检索 `indexMayLag=true` 且 hits 为空 | ES 未部署或索引未建 | 属预期降级，不影响核销；部署 ES 后按 `es/*.json` 建索引 |
| 核销返回 `ALREADY_CHECKED_IN` | 该票已核销（幂等生效） | 正常业务结果，不要重试放款 |

## 4. 需要别人配合的事

| 对象 | 请求 | 不做的后果 |
| --- | --- | --- |
| 成员2 | 在 `cinema_user` 建 `CHECKER` 账号；确认 BCrypt(12) | 检票端无法登录 |
| 成员4 | 确认 `outbox_event` 表结构；确认事件路由键 `ticket.checked_in`；支付成功时写 `ticket` 表 | 核销后 ES 索引不更新 |
| 成员1 | 前端管理页调用 `/ticket-admin/api/checkin`（带 Shiro 会话）；用户侧检索仍走主业务 `/api/search/orders` | 前后端路径错配 |
| 成员6 | K8s/Compose 暴露 `8082` 与 `18082`；`/internal/**` 仅集群内可达 | 指标无法抓取或内部端点误暴露 |

## 5. 已知限制

- 真实 HTTP 冒烟（6 项）与会话探测（`evidence/session-probe.json`）在 dev/H2 profile 下通过；未跑真实 MySQL/ES/RabbitMQ 集成测试，`ExternalBusinessTest` 默认 `@Disabled`，不会假通过。
- 构建好的 JAR、JUnit 报告、HTTP 冒烟证据已随交付包提供；本地复现请按 `docs/TESTING.md` 执行。
- `outbox_event` 若与成员4表结构不同，以成员4为准，调整 JPA 实体映射，不要重复建表。
