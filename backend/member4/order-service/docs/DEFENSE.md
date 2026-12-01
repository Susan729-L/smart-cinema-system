# 个人答辩材料骨架（P8-10，成员4：订单与并发）

> 代光金｜智慧影院高并发订票与检票系统｜订单与并发模块
> 三项独立交付：① 原子抢座防超卖（压测报告）② 主从读写配置 ③ 异步建单与超时释放（MQ 堆积消费截图）

## 1. 一句话定位

订单服务是“座位的临时占有者”与“订单事实来源”：
**Redis Lua 只做临时占座，MySQL 条件更新 + 唯一约束是防超卖最终防线，RabbitMQ 只做后续异步事件——不以消息发送成功替代订单落库成功。**

## 2. 三项技术讲解提纲

### 2.1 Redis 原子占座（交付1）

- 为什么不能只用 Redis：Redis 是缓存层，锁过期/实例重启 = 状态丢失 → 4.2 原文“不能仅依赖 Redis 锁宣称不会超卖”。
- Lua 脚本：键 `seat_lock:{showtimeId}:{seatId}`，单次脚本“EXISTS→SET token PX ttl”，EVAL 原子性保证 200 个并发里同一座位只放行一个。
- token 设计：UUID；释放是“比较值相等才 DEL”，绝不无条件 DEL（避免误删他人新锁）。
- 双保险：Redis 抢到锁后，MySQL 侧仍做 `UPDATE showtime_seat SET status='HELD' WHERE status='AVAILABLE'` 条件更新 + `(showtime_id, seat_id)` 唯一索引；Redis 失效时数据库仍拦截。
- 证据：200 并发/10 座 → 成功恰好 10、409 恰好 190、重复座位 0（`docs/STRESS_REPORT.md`）。

### 2.2 MySQL 主从读写分离（交付2）

- 路由原则：写与强一致读（支付/取消/座位可售性/超时复核/对账）走主库；允许短暂延迟的展示/历史查询走副本。
- 实现：`AbstractRoutingDataSource` + `DataSourceRoute`（ThreadLocal，默认主库；`replica(...)` 显式包裹只读查询）——“哪些查询允许读副本”在代码中可审计，不散落 if。
- 复制延迟防护：副本读到的旧状态绝不用于状态转换；支付/取消前一律主库加载。
- 证据：`docs/MASTER_SLAVE.md`（拓扑/复制账号/验证命令），路由日志 `read_route=replica`。

### 2.3 RabbitMQ 异步建单与超时释放（交付3）

- 口径：订单与 outbox_event **同一事务**提交（8.2），发布器异步扫描 + publisher confirm；nack/超时=结果未知，保留 PENDING 重试，不盲目回滚/释放锁。
- 拓扑：`cinema.topic`（order.#/ticket.# → 成员5搜索索引）；`order.timeout.check` → TTL 队列（订单超时+宽限）→ `cinema.dlx` → 超时消费者；失败重试队列（5s 回投，≤3 次）→ 死信队列。
- 超时消费者：重查主库，PAID 忽略、CANCELLED 幂等、PENDING 且到期才条件取消；重复消息（eventId 由订单号决定 + 条件更新）只产生一个业务效果。
- 堆积恢复证据：停服 → `cinema.order.timeout.dlx` 堆积 10 → 重启消费清空 0（`evidence/mq-queues-backlog.json` → `mq-queues-drained.json`）。

## 3. 关键代码/配置位置（答辩指引用）

| 主题 | 位置 |
|---|---|
| Lua 占座/释放 | `infra/lock/RedisSeatLockPort.java`（脚本内嵌） |
| 条件更新 + 受影响行数 | `repo/OrderRepository.java`、`repo/SeatRepository.java` |
| 读写路由 | `config/DataSourceConfig.java`、`config/DataSourceRoute.java` |
| outbox 发布器 | `service/OutboxRelay.java`、`infra/event/RabbitOrderEventPublisher.java` |
| 超时消费者/重试/死信 | `messaging/TimeoutCheckConsumer.java`、`config/RabbitConfig.java` |
| 幂等 | `OrderCreationService.replayExisting` + `orders.idempotency_key` UK |
| 状态机 | `domain/OrderStatus.java`（PENDING→PAID/CANCELLED） |

## 4. 风险与改进（9.2/9.3 追问预案）

| 追问 | 回答要点 |
|---|---|
| Redis 锁过期但订单未超时？ | 数据库条件更新兜底；锁与订单超时 TTL 同源配置；TTL > 建单事务最坏耗时。 |
| 发布确认超时怎么办？ | 结果未知：outbox 保留 PENDING 重试；重复投递由 eventId + 业务幂等吸收；不释放锁不宣告成功。 |
| 副本延迟导致读到旧座位状态？ | 展示查询允许短暂延迟（可接受）；一切状态转换读主库；检票资格由成员5按其服务同规则走主库。 |
| 消息重复消费？ | eventId 固定由订单号派生（outbox 主键冲突跳过）+ 业务条件更新（0 行即幂等结束）。 |
| 压测数据为什么平均延迟高？ | H2+单机桩环境，非容量结论；真实 MySQL/Redis 复测后更新报告（报告已声明限制）。 |
| 为什么不直接 Redis 建单？ | 1.3/4.2/5.2 口径：MySQL 是事实来源，消息发送成功不替代落库成功。 |

## 5. 答辩演示脚本（约 3 分钟）

1. `java -jar order-service.jar --spring.profiles.active=local`（本机 RabbitMQ 真实）。
2. `GET /api/showtimes/1/seats` → 10 座全 AVAILABLE。
3. 压测：`mvn … exec:java SeatRushMain` → 200 请求成功 10。
4. 座位图 → 10 HELD；等 20 秒 → 全部自动取消回 AVAILABLE（TTL+死信+消费者）。
5. RabbitMQ 管理页：交换机/队列/TTL 参数/死信队列 + 堆积前后快照。
6. 收尾：`docs/STRESS_REPORT.md` 数字与原始数据对账。

## 6. 待补（凭据/环境到位后）

- 真实 MySQL 主从搭建与复制状态截图；Redis `seat_lock:*` 键 TTL 截图；真实环境 200/10 复测数据替换。
