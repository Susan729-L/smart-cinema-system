> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 架构与集成边界

2026-11-29成员3完善：默认三个模块独立构建；可选member2-compat才解析真实公共安全/日志组件，未改其固定安全链，阻塞如实交接。四条HTTP链传播TraceId，后台任务独立上下文并清理；本地修改锁序movie→hall→showtime及有限事务回滚重试。详见[最终技术文档](member3/成员3_完整技术与交接文档.md)，未接真实订单，不宣称跨服务一致性完成。

```mermaid
flowchart LR
  C[消费者演示模块] -->|查询服务实例| N[Nacos]
  C -->|GET 场次| S[排期服务]
  S --> M[(MySQL 排期库)]
  S -->|资源限流| T[Sentinel 客户端]
  T -.-> D[Sentinel Dashboard]
  A[协调器 A] --> Z[ZooKeeper]
  B[协调器 B] --> Z
  A & B -->|只有 Leader 调用| O[未来订单服务 POST /internal/orders/reconcile]
```

排期服务拥有电影、影院、影厅物理布局、场次。订单服务拥有订单、售票、每场座位状态和真实修复。Nacos 只做服务注册发现；ZooKeeper 只做对账任务选主。Sentinel 的 QPS 限流为每实例规则，不能替代库存事务控制。

排期冲突使用 MySQL `READ COMMITTED` 事务：创建/修改前锁住电影与目标 `hall` 行，再检查半开区间 `[startTime, endTime)` 是否与有效场次重叠。对影厅行加锁可串行化同厅写入；`READ COMMITTED` 使等待锁后的冲突查询读取最新已提交场次，避免 MySQL 默认 `REPEATABLE READ` 的旧快照。所有排期写入路径必须走此服务。MySQL 8.4 实库及 Compose 环境并发测试已通过，详见 `test-record.md`。

后期接入订单模块时，需由订单服务实现场次取消前的订单协调、`GET /api/showtimes/{id}/seats` 的占用状态查询，以及幂等的 `POST /internal/orders/reconcile`。真实修复必须由订单服务使用事务、条件更新与请求 ID 去重；协调器不访问订单数据库。

## 第二轮补充

整体三个 Java 模块和 JdbcTemplate 保持不变。可选 schedule-b 与 schedule-a 连接同一 MySQL，Nacos 注册相同服务名；8085 是 B 的宿主映射，两个实例容器内部均8081。消费者的 Sentinel 客户端以 `schedule-downstream` 资源保护真实下游调用，独立实验资源负责故障注入。Mock 对账复用协调器 JAR 的独立 profile，禁用 Leader/扫描组件，完全隔离于正式业务。

数据库 CHECK 与 API 参数验证共同限制数据边界；影厅读布局还检查存量行列范围。订单创建与场次修改需双方冻结/版本/幂等协议，排期行锁不能提供跨服务事务。下架只控制公众可见性和准入，不删除历史场次和订单。详见 round2-decisions.md。

readiness：排期包含数据库，协调器包含 ZooKeeper 连接；Compose 对 Java 应用、MySQL、Nacos、ZooKeeper 与 Dashboard 增加健康检查。失去 ZooKeeper 连接时不把进程仍活着解释成可调度。seat 草案独立存放且不自动加载。

## 第三轮业务协调

新增ShowtimeLifecycleService本地持久化流程，使用短READ_COMMITTED事务与场次行锁预留版本、关闭销售；HTTP订单调用在事务外，按根ID/阶段ID持久记录回执、失败与补偿进度。修改先冻结并检查订单，再重新排期与初始化；电影下架将尚未开始场次推进CANCELLING，只有可靠回执才完成CANCELLED。

HttpOrderAdapter默认使用已有DiscoveryClient体系的LoadBalanced RestTemplate按 cinema-order-service 发现；独立Mock显式URL覆盖。默认unconnected/不允许Mock，不虚构FORMAL结果。Coordinator新增Leader补偿客户端，只查询/重试排期操作，不写订单库。

物理seat与流程表见 database-design.md；真实跨服务并发控制方案见 integration-contract.md，尚未与组员正式订单事务联调验收。
