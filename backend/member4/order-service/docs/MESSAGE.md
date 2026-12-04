# 订单消息结构说明（P1 / P4，设计方案 7.2）

> 成员4｜订单与并发｜v1.0 ｜ RabbitMQ 4.4.1（本机）｜ Spring AMQP（Boot 3.2.9 管理版本）

## 拓扑（与成员5对齐）

```text
cinema.topic (topic, durable, publisher confirm)
  ├─ order.# ──────────────▶ cinema.search.index            （成员5 ES/统计消费）
  ├─ ticket.# ─────────────▶ cinema.search.index            （成员5 ticket.checked_in）
  └─ order.timeout.check ──▶ cinema.order.timeout           （队列级 TTL=订单超时+宽限）
                                   │ 到期 dead-letter: cinema.dlx + order.timeout.dlx
                                   ▼
                          cinema.order.timeout.dlx          （成员4 超时消费者，manual ack）
                                   │ 失败重试(≤3次): 转发 cinema.dlx + order.timeout.retry
                                   ▼
                          cinema.order.timeout.retry        （5s TTL → 回 .dlx）
                                   │ 超过重试次数: 转发 cinema.dlx + order.timeout.dead
                                   ▼
                          cinema.order.timeout.dlq          （死信，人工/补偿检查，不无限重试）
```

交换 `cinema.topic`（topic）、`cinema.dlx`（direct），全部 durable；消息 `deliveryMode=2`（持久化）。

## 消息信封（7.2：eventId / eventType / aggregateId / occurredAt / payload / traceId）

JSON、UTF-8；`traceId` 同时放消息头与 payload（成员5 只需读 payload 内业务字段）。

```json
{
  "eventId": "OrderCreated-O20261201154426UGJGT0K2",
  "eventType": "OrderCreated",
  "aggregateId": "O20261201154426UGJGT0K2",
  "occurredAt": "2026-12-01T15:44:26.800Z",
  "payload": {
    "orderNo": "O20261201154426UGJGT0K2",
    "userId": 1,
    "showtimeId": 1,
    "seatId": 101,
    "amount": 35.00,
    "traceId": "c0b00b4c"
  }
}
```

## 消息清单与路由键

| 消息 | 路由键 | 生产者 | 消费者 | 处理要求 |
|---|---|---|---|---|
| OrderCreated | `order.created` | 订单服务(outbox) | 统计/搜索 | 按 eventId/orderId 幂等 |
| OrderPaid | `order.paid` | 订单服务(outbox) | 搜索/统计 | 支付状态以 MySQL 主库为准 |
| OrderTimeoutCheck | `order.timeout.check` | 订单服务(outbox) | **成员4 超时消费者** | 重查主库；PAID 忽略；PENDING 且到期才取消 |
| OrderCancelled | `order.cancelled` | 订单服务(outbox) | 搜索/统计 | 重复消费不重复释放座位 |
| TicketCheckedIn | `ticket.checked_in` | 成员5 检票服务 | ES 索引/统计 | 核销以 MySQL 为准，ES 最终一致 |

事件 ID 约定：`OrderCreated-{orderNo}`、`OrderTimeoutCheck-{orderNo}`、`OrderPaid-{orderNo}`、`OrderCancelled-{orderNo}`。
**由订单号决定** ⇒ 同一订单的事件 ID 固定：重复投递/重复生产时 `outbox_event` 主键冲突被忽略，
业务侧条件更新保证只产生一个业务效果（P4-05 消费幂等 + 生产者幂等双重保险）。

## 可靠性（8.2 口径）

1. **事务内写 outbox**：订单状态变更与 `outbox_event` 在同一 MySQL 事务提交；消息发送失败不回滚订单。
2. **outbox 发布器**：每 500ms 扫描 `PENDING` → 发布（publisher confirm 确认成功）→ 标记 `SENT`；
   nack/超时视为“结果未知”，保留 `PENDING` 下次重试，不盲目回滚业务、不盲目释放 Redis 锁。
3. **超时消息**：创建订单时与 OrderCreated 同事务写入 outbox；经 TTL 队列延迟投递；消费者重新查主库。
4. **消费幂等**：`eventId`（outbox 主键）+ 业务条件更新（`WHERE status='PENDING'`）双重保证。
5. **失败重试**：超时消费者失败 → 重试队列（5s 后回投），`retry-count` 超 `timeout-retry-max-attempts`(3) → 死信队列；
   “未到期”重试同样有封顶：重试超上限仍未见到期（延迟设施欠投递）时强制按到期处理，避免无限循环。
6. **运维注意**：`cinema.order.timeout` 队列的 `x-message-ttl` 在**首次声明时固定**，修改 `ORDER_TIMEOUT`
   不会改变已有队列参数——改超时需先删除该队列再重启应用（自动按新参数重建），否则消息会提前/延后到达
   （提前到达由“未到期重试”兜底，最终仍在到期时刻取消，不影响正确性）。
6. **堆积恢复**：消费端宕机不影响投递（broker 侧 TTL/死信路由），恢复后一次性清空（见 evidence/mq-queues-*.json）。

## traceId 传递（P4-09）

- 生产者：写 outbox 时把 MDC `traceId` 放入 payload；发布时同步到消息头 `traceId`。
- 消费者：读消息头 → MDC，`finally` 清理；异步线程不直接依赖 ThreadLocal。
