# cinema-order-service 订单服务（成员4：订单与并发）

智慧影院高并发订票与检票系统 —— 订单服务。三项独立交付：

1. **原子抢座防超卖**（Redis Lua + MySQL 条件更新/唯一约束；200 并发/10 座压测）→ `docs/STRESS_REPORT.md`
2. **主从读写配置**（写主库/读副本/强一致读主库）→ `docs/MASTER_SLAVE.md`
3. **异步建单与超时释放**（outbox + RabbitMQ TTL/死信 + 消费幂等 + 堆积恢复）→ `docs/MESSAGE.md`

## 快速开始（local：H2 + 桩 + 本机 RabbitMQ）

```bash
# 依赖：JDK17 / Maven 3.9+ / 本机 RabbitMQ 4.4.1（5672，guest/guest）
mvn -DskipTests package
java -jar target/order-service.jar --spring.profiles.active=local
```

- 健康检查：`GET http://127.0.0.1:8080/actuator/health` → `UP`
- 座位图：`GET http://127.0.0.1:8080/api/showtimes/1/seats`
- 建单（local 桩身份：`X-Debug-User-Id`，默认 1）：

```bash
curl -X POST http://127.0.0.1:8080/api/orders \
  -H "Idempotency-Key: demo-0001" -H "Content-Type: application/json" \
  -d '{"showtimeId":1,"seatId":101}'
# → {"orderNo":"O...","status":"PENDING",...}   15s 未支付自动超时取消（local 演示配置）
```

- 支付：`POST /api/orders/{orderNo}/simulate-payment`；取消：`POST /api/orders/{orderNo}/cancel`
- 完整 API：`docs/API.md`；数据模型：`docs/ER.md`；消息：`docs/MESSAGE.md`

## Profile 说明

| profile | 数据/占座/身份/排期 | 用途 |
|---|---|---|
| `local`（默认演示） | H2 + 内存占座桩 + 调试头用户 + 排期桩；**MQ 用本机 RabbitMQ** | 独立开发/功能演示/压测 |
| `local,member2` | 同上，身份换成成员2 JWT（需 `-Pmember2` 构建） | 与 auth-service 联调（ExternalBusinessTest 已 3/3 通过） |
| `scheduledemo` | H2 + 内存占座桩 + 调试头用户 + **真实成员3排期服务**(38081) | 排期联调（initialize/freeze/下单全链路已验证） |
| `test` | 同上，MQ 关闭、超时 1h | JUnit 确定性测试 |
| `middleware` | MySQL 主从(3306/3307) + Redis(Lua) + 排期 HTTP + 用户桩 | 真实中间件（凭据走环境变量） |
| `middleware,member2` | 再叠加 cinema-security JWT | 生产形态 |

**当前集成状态（2026-12-01）**：
- ✅ 成员2：`cinema-security` JWT 链路（401/201/403/404/200 全符合契约），成员2 `ExternalBusinessTest` 3/3 通过（`evidence/member2-ExternalBusinessTest.txt`）。
- ✅ 成员3：排期 demo 服务联调（建场次→initialize FORMAL→open→下单→支付→freeze 门禁→unfreeze 全通，`evidence/member3-schedule-integration.txt`）。
- ✅ RabbitMQ 4.4.1：outbox/超时/死信/堆积恢复/重复消息幂等（真实 broker）。
- ✅ **MySQL 主从 + Redis Lua 真实环境复测通过（2026-12-01）**：200 并发/10 座 → 成功恰好 10、重复座位 0、Redis 锁 10 键（token+TTL）→ 超时自动取消/按 token 释放、主从 Seconds_Behind_Source=0（`evidence/real-stack-verification.txt`、`docs/STRESS_REPORT.md` v2.0）。
- ⏳ 成员5：ticket 写入契约已对齐，检票联调待 checkin-service 启动。
- ⚠️ 本机主库 `max_connections` 已从 20 改为 150（my.ini，备份 `my.ini.bak-20261201`），需管理员重启 MySQL 服务生效。

## 前端联调（成员1）

| 服务 | 地址（本机） | 说明 |
|---|---|---|
| 订单服务 | `http://127.0.0.1:8080` | 生产由 Nginx 路由 `/api/orders`、`/api/showtimes/*/seats` 到本服务 |
| 认证服务 | `http://127.0.0.1:8081` | 成员2 auth-service：`POST /api/auth/login` 取 JWT |

**JWT 鉴权默认未启用**（local profile 用调试头 X-Debug-User-Id）。启用成员2 JWT：

```bash
mvn -Pmember2 -DskipTests package   # 先 backend/member2 mvn clean install
java -jar target/order-service.jar --spring.profiles.active=local,member2
```

启用后：登录拿 `accessToken` → 请求带 `Authorization: Bearer <token>`；下单必带 `Idempotency-Key`（缺失 400，重试不换键）。
接口：`POST /api/orders`、`GET /api/orders`（列表，需成员2扩展 allowlist）、`GET /api/orders/{orderNo}`、
`POST /api/orders/{orderNo}/simulate-payment`（响应含 ticketCode）、`POST /api/orders/{orderNo}/cancel`、`GET /api/showtimes/{id}/seats`。

## 测试

```bash
mvn test                                      # 全部：单元/集成/并发（OrderFlowTest + ConcurrencyTest）
mvn test -Dtest=OrderFlowTest                 # 状态机/幂等/支付取消竞争/超时/对账/冻结门
mvn test -Dtest=ConcurrencyTest               # T01: 200 并发抢 10 座（服务层）
mvn -Dexec.mainClass=edu.cinema.order.stress.SeatRushMain \
    -Dexec.args="http://127.0.0.1:8080 200 10 20 1" test-compile exec:java   # HTTP 压测
```

## 关键设计（对应任务清单）

- **Redis Lua 原子占座**（`RedisSeatLockPort`）：键 `seat_lock:{showtimeId}:{seatId}`；单次脚本完成“检查不存在→SET token→PX ttl”；释放为“比较值相等才 DEL”，绝不无条件删除（P2）。
- **数据库最终防线**：`showtime_seat` 全部状态迁移为条件 UPDATE + 受影响行数检查；`(showtime_id,seat_id)`、`order_no`、`idempotency_key`、`ticket_code` 唯一约束（P3-07/08）。
- **读写路由**（`DataSourceRoute` + `AbstractRoutingDataSource`）：默认主库；`replica(...)` 仅包裹允许延迟的展示查询；支付/取消/座位可售性/超时复核一律主库（P3）。
- **outbox**：订单与事件同一事务提交；发布器 500ms 扫描、publisher confirm、失败保留重试（P4-03/04）。
- **超时**：`OrderTimeoutCheck` → TTL 队列（订单超时+宽限）→ `cinema.dlx` → 超时消费者：重查主库，PAID 忽略、CANCELLED 幂等、PENDING 且到期才条件取消；失败有限重试 → 死信队列（P4-06/07、P5-F）。
- **幂等**：创建按 `Idempotency-Key`（同 key 同输入返回原订单、不同输入 409）；消息按 eventId（outbox 主键）+ 业务条件更新双重幂等（P5-C、P4-05）。

## 目录结构

```text
order-service/
  pom.xml                      # Boot 3.2.9 / Java 17；member2、middleware profile
  sql/schema-mysql.sql         # MySQL DDL（可重复执行）
  docs/                        # ER / API / MESSAGE / MASTER_SLAVE / STRESS_REPORT
  evidence/                    # 压测原始数据、MQ 队列快照
  logs/order-service.log       # 运行日志（traceId/orderId MDC）
  src/main/java/edu/cinema/order/
    config/                    # 数据源路由/Redis/RabbitMQ/属性/过滤器
    domain/ port/              # 领域模型与端口（CurrentUser/Schedule/SeatLock/EventPublisher）
    service/                   # 建单/支付/取消/超时/对账/outbox/内部动作
    repo/                      # JdbcTemplate 仓储（条件更新）
    web/                       # 控制器 + 统一错误体 + 内部 token 过滤器
    messaging/                 # 超时消费者 / 无 MQ 兜底扫描
    infra/                     # Redis/内存占座、排期桩/HTTP、用户桩、事件发布适配器
  src/test/java/edu/cinema/order/
    OrderFlowTest.java         # P7-01 单元/集成（10 用例）
    ConcurrencyTest.java       # T01 200/10 并发
    stress/SeatRushMain.java   # HTTP 压测工具
```

## 常见问题

- **health DOWN**：local profile 已排除 Redis 自动装配；若 `RABBITMQ_HOST` 不通，rabbit 指标会 DOWN —— 确认本机 5672 可用（guest/guest）。
- **SEAT_TAKEN 但座位显示 AVAILABLE**：他人持有 Redis 锁但订单未落库（事务回滚前窗口）；按 token 校验后重试即可。
- **订单 15 秒被取消**：local profile 演示超时 `cinema.order.timeout=PT15S`，用 `ORDER_TIMEOUT=PT15M` 覆盖。
- **内部接口 401**：`cinema.internal.dev-allow-anonymous-internal` 仅 local 开；集成环境配置 `ORDER_SERVICE_BEARER_TOKEN` 等环境变量。
- **MySQL/Redis 联调**：见 `docs/MASTER_SLAVE.md` 与 `application-middleware.yml`；凭据到位后切换 profile 即可（适配器代码已就绪）。
