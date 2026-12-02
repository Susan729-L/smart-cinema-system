# backend/member4：订单与并发（成员4·代光金）

真实订单服务源码、SQL、配置模板、构建与测试说明。

## 模块

- `order-service/`：cinema-order-service（Boot 3.2.9 / Java 17，独立父 POM，不依赖根目录 Maven）
  - 订单创建/模拟支付/取消/超时取消、座位占用查询（替换成员3原501）
  - Redis Lua 原子占座（`seat_lock:{showtimeId}:{seatId}`，token+TTL，比较值相等才释放）
  - MySQL 主从读写分离（写/强一致读主库，座位图等展示查询走只读副本）
  - RabbitMQ outbox 可靠发布 + `OrderTimeoutCheck` TTL/死信超时链 + 消费幂等 + 有限重试/死信
  - 成员3 内部契约：`initialize/freeze/cancel/unfreeze` 四动作、阶段回执、`reconcile`

## 构建与测试

```bash
# 默认构建（不依赖成员2构件）
cd backend/member4/order-service
mvn clean verify                 # 11 项 JUnit（含 200 并发抢 10 座服务层）
mvn -Pmember2 clean package      # 叠加 JWT（需先 backend/member2 mvn clean install，构件 1.2.0）
```

HTTP 压测：`mvn -Dexec.mainClass=edu.cinema.order.stress.SeatRushMain -Dexec.args="http://127.0.0.1:8080 200 10 20 1 101" test-compile exec:java`

## 与成员二/三/五的约定对齐

- **成员2**：`CurrentUser.id()/requireOwner/requireOwnerOrAdmin`；错误体 `{code(String), message, traceId}`；`ExternalBusinessTest` 3 项已在本地 1.0.0 环境通过（仓库 1.2.0 联合复测见 PR 描述）；内部接口通过成员2 1.2.0 的 InternalServiceAccess 桥接接入（本模块 InternalTokenFilter 先校验服务凭据并打标，已验证：无 token 401、有效 token 200、用户 JWT 401）。
- **成员3**：物理 `seatId` 全局稳定（订单表 `seat_id` 存物理 ID，`showtime_seat_id` 为占用记录 ID）；四动作+回执+对账已按 `OrderContracts` 实现并通过 demo 联调（initialize 返回 FORMAL）；场次取消的“全额模拟退款+作废券”已实现但 `REFUNDING/REFUNDED/VOIDED` 状态扩展待全组确认。
- **成员5**：支付成功事务写 `ticket`（`ticket_code` 唯一、`checked_in=0`）；`outbox_event` 以本模块结构为准（`event_id/aggregate_id/event_type/payload JSON/status/sent_at`）；统一发布器读取发布，成员5 兜底发布器请关闭；锁序建议 `showtime→orders→ticket`。

详细接口/数据/消息约定：`order-service/docs/API.md`、`ER.md`、`MESSAGE.md`；部署：`deploy/DEPLOY.md`；证据：`evidence/`（已脱敏，无凭据）。
