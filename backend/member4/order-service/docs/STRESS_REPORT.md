# 压测报告：200 并发请求竞争 10 座位防超卖（T01 / 交付1）

> 成员4｜订单与并发｜v2.0（真实中间件复测版）｜ 执行时间 2026-12-01 16:43（Asia/Shanghai）
> v1.0 为 H2+内存桩结果（见文末历史章节）；**v2.0 为真实 MySQL 主从 + 真实 Redis Lua + 真实 RabbitMQ + 真实成员3排期服务的复测结果**，是交付1的正式数据。

## 1. 测试目的与范围

验证“同一场次同一座位最多被一个有效订单占用”：200 个并发请求竞争同一场次 10 个座位（每座 20 个请求），
成功占座数 ≤ 10、无重复有效订单、错误类型分布合理、Redis 锁/数据库最终状态一致。

## 2. 环境与版本（真实中间件）

| 组件 | 版本/说明 |
|---|---|
| JDK | 17.0.21.1（Microsoft） |
| 框架 | Spring Boot 3.2.9（cinema-order-service，8080，`middleware` profile） |
| MySQL 主库 | 8.4.13 @ 127.0.0.1:3306（`cinema` 库；binlog ROW、server-id=1；max_connections=20） |
| MySQL 只读副本 | 8.4.13 @ 127.0.0.1:3307（server-id=2、read_only=ON；异步复制 Seconds_Behind_Source=0） |
| Redis | 8.10.3 @ 6379（requirepass 认证；**真实 Lua 脚本占座**） |
| RabbitMQ | 4.4.1 @ 5672（durable 拓扑、publisher confirm） |
| 排期 | 成员3 cinema-schedule-service（demo profile @ 38081，真实场次/物理座位） |
| 连接池 | master 最大 12 / replica 最大 8（HikariCP） |

## 3. 测试场景

- 场次 1（成员3真实数据：Real Stack Movie，2026-12-20 10:00，票价 35.00，OPEN，40 物理座位 seatId 1–40）。
- 200 个请求：`userId=1000..1199`（X-Debug-User-Id），每座 20 个不同用户，每请求独立 `Idempotency-Key`，目标座位 seatId 1–10。
- 创建流程：排期快照校验 → **Redis Lua 原子占座** → **MySQL 主库事务**（`showtime_seat` AVAILABLE→HELD 条件更新 + 插入 PENDING 订单 + outbox）→ 返回订单号。

## 4. 测试命令（可复现）

```bash
# 订单服务（真实中间件）
SPRING_PROFILES_ACTIVE=middleware DB_USERNAME=root DB_PASSWORD=*** REDIS_PASSWORD=*** \
  SCHEDULE_BASE_URL=http://127.0.0.1:38081 ORDER_TIMEOUT=PT60S ORDER_TIMEOUT_GRACE=PT10S \
  java -jar target/order-service.jar

# HTTP 压测（200 并发 / 10 座 / 每座 20 用户 / 起始座位 1）
mvn -Dexec.mainClass=edu.cinema.order.stress.SeatRushMain \
    -Dexec.args="http://127.0.0.1:8080 200 10 20 1 1" test-compile exec:java
```

原始数据：`evidence/stress-20261201-164331.txt`（每请求一行）。

## 5. 结果（真实中间件）

### 5.1 请求结果

| 指标 | 值 |
|---|---|
| 总请求 | 200 |
| 成功(201) | **10**（每座恰好 1 个 ✓） |
| 409 SEAT_TAKEN | 190 |
| 其他错误 | 0 |
| 墙钟时间 | 4652 ms |
| 平均延迟 | 4042 ms |
| 最大延迟 | 4580 ms |

### 5.2 Redis 锁核对（压测后即时）

| 核对项 | 结果 |
|---|---|
| `seat_lock:1:*` 键数 | **恰好 10**（对应 10 个胜者） |
| TTL | 50s（订单超时 60s 已过 10s，与订单 expire_at 同源） |
| token 值 | 32 位随机（如 `MYNQX81SDU1FKQYG2TK7228PD9804NXG`，释放需同 token） |
| 支付/超时后残留 | **0**（按 token 释放，无他人锁被误删） |

### 5.3 MySQL 主库终态核对（压测后即时）

| 核对项 | SQL | 结果 |
|---|---|---|
| 订单总数 | `SELECT COUNT(*) FROM orders` | 10（= 成功数，无“Redis 成功但无订单”） |
| 订单状态 | `GROUP BY status` | PENDING=10 |
| 座位状态 | `showtime_seat WHERE showtime_id=1 GROUP BY status` | HELD=10、AVAILABLE=30 |
| 重复座位 | `SELECT seat_id ... GROUP BY seat_id HAVING COUNT(*)>1` | **0** |

### 5.4 主从同步核对（压测后即时）

副本 3307：`showtime_seat` HELD=10/AVAILABLE=30、`orders`=10，与主库一致；
`SHOW REPLICA STATUS`：IO=Yes、SQL=Yes、Seconds_Behind_Source=0。

### 5.5 连锁验证（同一批数据，真实链路）

- 60s 超时 + 10s 宽限后：超时消息经真实 TTL 队列 → 死信 → 消费者 → **10 个 PENDING 全部 CANCELLED**，座位 HELD→AVAILABLE（39 AVAILABLE + 1 SOLD）。
- 同时另建的已支付订单（seat 11）不受超时影响：PAID、座位 SOLD、ticket `TGZD9XV6AQDV2GDWH`（checked_in=0）落主库。

## 6. 结论（真实中间件）

- ✅ 有效占用 ≤ 10：成功恰好 10，与座位数一致。
- ✅ 无重复有效订单：`dup_seats=0`；每座最多一个有效订单。
- ✅ Redis 锁数与有效订单数一致（10=10），支付/超时后锁全部按 token 释放。
- ✅ 失败请求全部为 409 SEAT_TAKEN，无 500；主从数据一致。
- ✅ 防超卖双防线在真实环境生效：Redis Lua 抢占 + MySQL 条件更新/唯一约束兜底。

## 7. 限制与改进

| 限制 | 说明 | 后续 |
|---|---|---|
| 主库 max_connections=20 | 压测前曾打满（Hikari 默认 30 池）；已将应用池收紧（master 12/replica 8），my.ini 已改 150 待管理员重启生效 | 重启后复测延迟可下降 |
| 平均延迟 4042ms | 连接池排队 + 单机 + 排期 HTTP 校验开销；非容量结论 | 提升 max_connections 后复测 |
| 单副本 | 无故障切换/多副本 | 成员6 部署阶段验证双 Pod |
| 未覆盖 | 发布确认超时、Redis 故障注入、复制延迟注入 | 后续专项测试 |

## 8. 附件

- `evidence/stress-20261201-164331.txt`：HTTP 压测原始数据（真实栈）。
- `evidence/real-stack-verification.txt`：真实栈证据汇总（Redis/MySQL/主从/超时/支付）。
- `evidence/master-binlog-status.txt`、`evidence/replica-status.txt`：主从复制状态原始输出。

---

## 附：v1.0 历史结果（H2 + 内存占座桩，2026-12-01 15:57–16:02）

服务层 200 线程：成功 10 / SEAT_TAKEN 190 / 其他 0；HTTP 层：成功 10 / 409=190 / 墙钟 3962ms；
数据库：HELD=10、重复座位 0。该版本用于逻辑验证，正式数据以 v2.0 为准。

