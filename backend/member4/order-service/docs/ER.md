# 订单模块 ER 图与数据模型（P1）

> 成员4｜订单与并发｜v1.0 ｜ 库 `cinema`（与成员2 `cinema_user`、成员5 `ticket/checkin_record` 共享；成员3 `cinema_schedule` 独立库）

## ER 图（订单相关）

```text
cinema_schedule.showtime ──(外部, 只读)──┐
                                        │ showtime_id
                          ┌─────────────┴──────────────┐
                          │  showtime_seat (订单维护)   │
                          │  id PK                     │
                          │  (showtime_id, seat_id) UK │
                          │  status: AVAILABLE/HELD/SOLD
                          │  order_id ─────────┐       │
                          │  lock_token        │       │
                          └────────────────────┼───────┘
                                               │
                          ┌────────────────────▼──────────────┐
                          │  orders                           │
                          │  id PK  order_no UK  idem_key UK  │
                          │  user_id ── cinema_user.id (成员2) │
                          │  status: PENDING/PAID/CANCELLED   │
                          │  amount / expire_at / lock_token  │
                          └───────────────┬───────────────────┘
                                          │ 支付成功事务内写入
                          ┌───────────────▼───────────────────┐
                          │  ticket (成员5建表/核销)            │
                          │  ticket_code UK                   │
                          │  (showtime_id, showtime_seat_id) UK│
                          │  checked_in 由成员5维护            │
                          └───────────────────────────────────┘

outbox_event(event_id PK, aggregate_id, event_type, payload JSON, status PENDING/SENT)
refund_record(模拟退款留痕, 扩展行为)
showtime_sale_gate(showtime_id PK, frozen)     ── 成员3 freeze/unfreeze 销售门
internal_operation(operation_id PK, ...)       ── 成员3 动作幂等回执
reconcile_result(request_id PK, ...)           ── 成员3 对账幂等
```

## 表 DDL

MySQL 版：`sql/schema-mysql.sql`（可重复执行）；H2 版：`src/main/resources/schema-h2.sql`。

### orders

| 字段 | 类型 | 约束/说明 |
|---|---|---|
| id | BIGINT AI | PK |
| order_no | VARCHAR(64) | **UK**；O+时间戳+随机 |
| user_id | BIGINT | cinema_user.id；从 JWT 凭证取，不信任客户端 |
| showtime_id / seat_id | BIGINT | 场次 / 物理座位（成员3 seatId） |
| showtime_seat_id | BIGINT | showtime_seat.id |
| seat_code | VARCHAR(32) | 展示编码快照（如 2-3） |
| status | VARCHAR(16) | PENDING / PAID / CANCELLED + CHECK |
| amount | DECIMAL(10,2) | 创建时场次票价快照 |
| idempotency_key | VARCHAR(64) | **UK**；幂等仲裁 |
| expire_at | DATETIME(3) | 与占座 TTL / 超时消息延迟一致 |
| lock_token | VARCHAR(64) | 本次 Redis 占座 token |
| created_at / paid_at / cancelled_at | DATETIME(3) | — |

索引：`idx_orders_user_created(user_id, created_at)`、`idx_orders_showtime_status(showtime_id, status)`。

### showtime_seat（订单侧座位占用事实来源）

| 字段 | 说明 |
|---|---|
| (showtime_id, seat_id) | **UK**，防同一座位重复占用 |
| seat_code / seat_row / seat_number | initialize 时快照 |
| status | AVAILABLE / HELD / SOLD + CHECK |
| order_id | 占用订单（可空） |
| lock_token | 与 orders.lock_token 一致，释放校验用 |

### outbox_event（与成员5结构一致，成员4为统一发布者）

`event_id PK / aggregate_id / event_type / payload JSON / status(PENDING,SENT) / created_at / sent_at`；索引 `(status, created_at)`。

### 支撑表

- `showtime_sale_gate`：成员3 freeze 冻结门（独立数据库方案的本地销售门）。
- `internal_operation`：operationId 幂等回执（成员3 契约）。
- `reconcile_result`：对账 requestId 幂等结果。
- `refund_record`：模拟退款留痕（VOIDED 状态扩展待全组确认，见任务清单 1.4 口径）。

## 状态机（设计方案 6.1）

```text
订单:  PENDING ──支付──▶ PAID       (终态)
       PENDING ──取消/超时──▶ CANCELLED (终态)
座位:  AVAILABLE ──建单──▶ HELD ──支付──▶ SOLD
                     ▲            │
                     └──取消/超时──┘
```

- `PAID` 不能被超时任务/主动取消改变（条件更新 + 受影响行数校验）。
- `CANCELLED` 不能再支付或检票。
- 所有状态迁移使用 `UPDATE ... WHERE status='旧状态'` 并检查受影响行数（P3-07）。

## 并发核销配合（成员5 验收项：同一张票并发核销）

核销由成员5 检票服务完成；订单侧已为其准备完整约束（成员5 schema.sql 同源）：
- `ticket.ticket_code` 唯一、`(showtime_id, showtime_seat_id)` 唯一 —— 支付时订单侧已保证一单一券；
- 成员5 核销事务：`UPDATE ticket SET checked_in=1 WHERE id=? AND checked_in=0`（条件更新+受影响行数）
  + `checkin_record(ticket_id)` 唯一索引 —— 并发核销同一张票只会有一条成功流水；
- 订单侧不维护 `checked_in`，也不在退款/作废时修改已核销票券（已核销走 MANUAL_REVIEW）。

## 强一致读主库清单（P3-03）

| 读取 | 路由 | 理由 |
|---|---|---|
| 创建订单前座位可售性 | master | 座位状态 |
| 支付前订单加载、支付条件更新 | master | 终态/金额 |
| 取消前订单加载、取消条件更新 | master | 终态 |
| 超时消费者订单状态复核 | master | 终态 |
| 对账扫描 | master | 修复写前提 |
| 座位图展示（GET seats） | replica | 允许短暂延迟 |
| 历史/列表查询 | replica | 允许短暂延迟 |
