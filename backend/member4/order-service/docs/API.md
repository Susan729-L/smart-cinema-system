# 订单服务 API 文档（P1 / P5）

> 成员4｜订单与并发｜v1.0 ｜ 基础路径 `http://<host>:8080` ｜ JSON camelCase ｜ 时间 ISO LocalDateTime（Asia/Shanghai）
> 错误体（成员2契约）：`{"code","message","traceId"}`；400 输入不合法 / 401 未登录 / 403 无权限 / 404 不存在或隐藏资源 / 409 重复或状态冲突 / 500 内部异常。响应头 `X-Trace-Id`。

## 对外订单 API（成员2 allowlist）

### POST /api/orders —— 创建订单（USER）

请求头：`Idempotency-Key`（必填，8–64 字符）；`Authorization: Bearer <JWT>`（member2 profile）。
请求体：`{"showtimeId":1,"seatId":101}`。

- `userId` 从登录凭证取，**不信任客户端传入**；
- 金额取主库场次票价快照（创建时价格），**不信任前端金额**；
- 流程：校验场次(SCHEDULED/OPEN/已初始化/未过停售) → Redis Lua 原子占座(`seat_lock:{showtimeId}:{seatId}`) → MySQL 主库事务（`showtime_seat` AVAILABLE→HELD 条件更新 + 插入 PENDING 订单 + outbox `OrderCreated`/`OrderTimeoutCheck`）→ 返回订单号。不以消息发送成功替代订单落库成功。

响应 `201`（所有订单响应统一含 `ticketCode` 字段：支付成功后为票券码，未支付为 null）：

```json
{"orderNo":"O20261201154426UGJGT0K2","userId":1,"showtimeId":1,"seatId":101,
 "seatCode":"1-1","status":"PENDING","amount":35.00,
 "createdAt":"2026-12-01T15:44:26","expireAt":"2026-12-01T15:59:26","ticketCode":null}
```

| 状态码 | 含义 |
|---|---|
| 201 | 创建成功 |
| 400 | 参数非法 / SEAT_NOT_FOUND / 缺少 Idempotency-Key（IDEMPOTENCY_KEY_REQUIRED） |
| 409 | SEAT_TAKEN（座位已被占用）/ IDEMPOTENCY_CONFLICT（同 key 不同输入）/ SHOWTIME_*（未开售、冻结、过停售） |
| 201(重放) | 同用户同 key 同输入 → 返回原订单（不重复建单） |

### GET /api/orders —— 当前登录用户订单列表（USER/ADMIN）

- USER 强制按本人过滤；ADMIN 可查全部（管理范围由全组策略限定，当前 ADMIN=全量）。
- 参数 `limit`（默认 50，最大 200）、`offset`（默认 0）；按创建时间倒序。
- 历史列表允许短暂延迟，走只读副本（P3-02）。
- 响应为订单响应数组（字段同详情，含 `ticketCode`）。
- **注意**：该路径需成员2扩展 allowlist（当前 `GET /api/orders` 不在成员2固定白名单）。

### GET /api/orders/{orderNo} —— 订单查询（USER/ADMIN）

先按 orderNo 从**主库**加载真实订单，再归属检查（本人或 ADMIN）；跨用户 403 或隐藏资源 404。
响应顶层 `status`：`PENDING/PAID/CANCELLED`；`ticketCode`：支付成功后返回票券码（前端票券展示用）。

### POST /api/orders/{orderNo}/simulate-payment —— 模拟支付（USER，仅本人）

同一主库事务：`orders` PENDING→PAID 条件更新 + `showtime_seat` HELD→SOLD + 写 `ticket`（`ticket_code` 唯一、`checked_in=0`）+ outbox `OrderPaid`；随后按 token 释放 Redis 占座。
成功 200，响应含 `ticketCode`（前端支付成功后直接拿票券码）；终态冲突 409（已支付/已取消）；跨用户 403。

### POST /api/orders/{orderNo}/cancel —— 取消（USER，仅本人）

同一主库事务：`orders` PENDING→CANCELLED 条件更新 + `showtime_seat` HELD→AVAILABLE + outbox `OrderCancelled`；随后按 token 释放 Redis。
成功 200；终态冲突 409（已支付/已取消）；跨用户 403。**PAID 不能被取消。**

### GET /api/showtimes/{showtimeId}/seats —— 场次座位状态（公开）

物理座位（成员3）+ 订单侧占用状态叠加；**展示查询允许短暂延迟，走只读副本**。

```json
[{"seatId":101,"seatCode":"1-1","row":1,"number":1,"status":"AVAILABLE"}, ...]
```

`status`: `AVAILABLE / HELD / SOLD`。前端状态仅用于展示，最终以服务端校验为准。

### GET /api/orders/ping —— 本地联调探针

`{"status":"ok","userId":1,"profile":"local","route":"master"}`（仅 local 桩身份；member2 profile 下同样可用）。

## 内部 API（成员3契约；Bearer 身份，与用户 JWT 无关）

鉴权：动作类 `ORDER_SERVICE_BEARER_TOKEN`；对账 `ORDER_RECONCILE_BEARER_TOKEN`。token 未配置且未开 dev 放行时一律 401（fail-closed）。

| 方法/路径 | 请求 | 成功响应 |
|---|---|---|
| POST `/internal/orders/showtimes/{id}/initialize` | `{operationId, version, reason, seats:[{seatId,seatCode,row,number}]}`（完整快照） | `OrderContracts.Result` |
| POST `/internal/orders/showtimes/{id}/freeze` | 同上（seats 空数组） | 冻结销售门，返回 pending/paid 数 |
| POST `/internal/orders/showtimes/{id}/cancel` | 同上 | 取消待支付；已支付未核销全额模拟退款+作废券；已核销 → `MANUAL_REVIEW + anomalies` |
| POST `/internal/orders/showtimes/{id}/unfreeze` | 同上 | 校验版本与座位初始化后恢复销售 |
| GET `/internal/orders/operations/{stageOperationId}` | — | 已知操作返回原回执；未执行 404（可用同 ID 幂等发起） |
| POST `/internal/orders/reconcile` | `{batchSize, requestId}` | `{scanned, repaired, skipped}`（requestId 幂等重放原结果） |

`Result` 示例：

```json
{"operationId":"op-cancel-0001-1-cancel","version":1,"mode":"FORMAL","status":"SUCCEEDED",
 "seatCount":10,"pendingOrders":0,"paidOrders":1,"cancelledOrders":1,
 "refundedOrders":1,"voidedTickets":1,"anomalies":[],"refundedAmount":35.00}
```

- `operationId`：根 8–64 位字母/数字/`_`/`-`；阶段 ID `根ID-场次ID-action` ≤128 位。同 ID 不同请求 409。
- `mode`：默认 `FORMAL`（真实实现）；独立实验 `cinema.order.allow-mock=true` 才返回 `MOCK`。
- 202 语义（下架受理）由成员3排期侧处理；订单侧动作成功即返回 `Result`。

## 本地桩说明（local profile）

- 身份：`X-Debug-User-Id`（默认 1）、`X-Debug-User-Role`（默认 USER）——**仅本地开发**；
- 排期：固定场次 1（2026-12-20 10:00，票价 35.00，OPEN）、10 个物理座位（101–110）；
- 占座：内存桩（等价 Lua 语义）；MQ：本机 RabbitMQ 4.4.1（guest/guest）。

## 2026-12-03集成增量

新增受内部身份保护的GET `/internal/orders/showtimes/{id}/seats`；公众座位先通过排期公众可售门，初始化缺失409。场次取消后已支付未核销订单状态为REFUNDED，票券保留且status=VOIDED。旧库先备份执行sql/migrations/V2__refund_ticket_history.sql。见[接口交接](../../../../docs/interface-linkup-20261203.md)。
