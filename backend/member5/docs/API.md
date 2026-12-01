# 成员5 API 清单

2026-12-01更新：新增POST `/ticket-admin/api/logout`退出Shiro会话，返回`{"authenticated":false}`。每次POST login会验证所提交密码并替换旧会话；错误凭据/无检票角色401 JSON，缺参400。仅CHECKER/ADMIN登录，普通USER不能作为检票员登录。保护接口匿名访问仍302，检票业务状态仍HTTP200+status，未改变。

## 检票管理端（Shiro 会话，端口 8082）

| 方法 | 路径 | 权限 | 请求 | 成功响应 |
| --- | --- | --- | --- | --- |
| POST | `/ticket-admin/api/login` | anon | `username`,`password` 表单参数 | `authenticated`,`username`,`roles`,`permissions` |
| POST | `/ticket-admin/api/checkin` | `checkin:verify` | JSON：`ticketCode`,`showtimeId?`,`idempotencyKey?` | `status`,`message`,`ticketCode`,`checkinNo`,`checkedAt` |
| GET | `/ticket-admin/api/search` | `search:history` | `keyword`,`showtimeId?`,`checkedIn?`,`from?`,`size?` | `total`,`hits`,`tookMillis`,`indexMayLag` |
| GET | `/ticket-admin/api/denied` | anon | 无 | `FORBIDDEN` 提示 |

业务失败仍返回 HTTP 200，通过 `status` 区分：

| status | 含义 |
| --- | --- |
| `SUCCESS` | 核销成功 |
| `ALREADY_CHECKED_IN` | 重复核销 |
| `ORDER_NOT_PAID` | 订单未支付 |
| `WRONG_SHOWTIME` | 场次不匹配 |
| `INVALID_TICKET` | 票券不存在 |

系统异常返回 5xx；参数校验失败返回 400。

### 登录 / 核销请求示例（真实探测，2026-12-01）

```bash
BASE=http://localhost:8082

# 1) 登录：表单参数，保存会话 Cookie
curl -c cookies.txt -X POST "$BASE/ticket-admin/api/login" \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  -d 'username=checker01&password=CinemaDemo123!'
# -> HTTP 200，响应体：
# {"authenticated":true,"username":"checker01","roles":["CHECKER"],
#  "permissions":["checkin:verify","search:history"]}
# 并下发 Set-Cookie: JSESSIONID=...; Path=/; HttpOnly

# 2) 核销（带 JSESSIONID）
curl -b cookies.txt -X POST "$BASE/ticket-admin/api/checkin" \
  -H 'Content-Type: application/json' \
  -d '{"ticketCode":"TKT-DEMO-0001","showtimeId":9}'
# -> HTTP 200 {"status":"SUCCESS","message":"检票成功","ticketCode":"TKT-DEMO-0001",
#             "checkinNo":"CK...","checkedAt":"..."}

# 3) 重复核销：HTTP 200 + status=ALREADY_CHECKED_IN（幂等，不是错误码）
curl -b cookies.txt -X POST "$BASE/ticket-admin/api/checkin" \
  -H 'Content-Type: application/json' \
  -d '{"ticketCode":"TKT-DEMO-0001","showtimeId":9}'

# 4) 历史检索
curl -b cookies.txt "$BASE/ticket-admin/api/search?keyword=TKT-DEMO-0001&checkedIn=true"
# -> HTTP 200 {"total":0,"hits":[],"tookMillis":0,"indexMayLag":true}
```

### 会话使用方式（Shiro Session，非 JWT）

- **Cookie**：登录成功后服务端下发 `JSESSIONID`（`Path=/`、`HttpOnly`）；后续所有 `/ticket-admin/api/**`（除 login/denied）必须携带它。curl 用 `-b cookies.txt`；浏览器 fetch 用 `credentials: 'include'`（同源），跨域需后端允许 `Access-Control-Allow-Credentials: true` 且 `Allow-Origin` 不为 `*`。
- **未登录访问**：受保护接口返回 **HTTP 302**，Location = `/ticket-admin/api/login;jsessionid=...`（真实探测）。AJAX 需拦截 302 跳登录页，不要按 401 处理。
- **权限**：`CHECKER` = `checkin:verify` + `search:history`；`ADMIN` 再加 `metrics:read`；`USER` 无检票权限。过滤器与 Controller 双重校验。
- **退出**：当前无独立 logout 端点；前端清理会话即可，服务端随容器会话超时失效。
- **不要混用**：主业务 JWT 不要发到 `/ticket-admin/**`，JSESSIONID 不要发到主业务 `/api/**`。

## 集群内部端点（端口 8082，仅内网）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/internal/search/orders` | 供主业务服务内部调用；与 `/ticket-admin/api/search` 同实现；**禁止公网暴露** |

## 运维端点（端口 18082）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/actuator/health` | 健康检查 |
| GET | `/actuator/prometheus` | Prometheus 指标：`cinema_checkin_total{result}`、`cinema_checkin_duration_seconds`、`cinema_checkin_inflight` |

> 注意：`/api/search/orders` 是成员1/成员2主业务 API 的路径，不属于本服务；不要在检票服务里重复暴露。
