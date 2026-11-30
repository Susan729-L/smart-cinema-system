# 成员5 个人技术报告：检票与搜索模块

姓名：李佳颖　｜　分工：检票与搜索　｜　技术：Shiro、Elasticsearch、Prometheus

## 1. 任务与边界

负责独立检票管理端权限、票券一次性核销、海量检票记录检索、检票接口指标埋点。边界：不改订单/座位/支付逻辑，不实现前端页面，不把 Shiro 挂到主业务 API。

## 2. 关键设计

### 2.1 一次性核销

核销服务读取 MySQL 主库，先校验订单为 PAID、票券属于目标场次且未核销，再执行：

`UPDATE ticket SET checked_in=1, checked_at=?, operator_id=? WHERE id=? AND checked_in=0`

受影响行数为 1 才算成功；为 0 统一返回"已核销"。随后在同一事务写 `checkin_record`（`ticket_id` 唯一）与 `outbox_event`。三层防线保证同一票券只能成功一次。

### 2.2 Shiro 独立权限

Realm 直接读成员2的 `cinema_user` 表，只接受 `CHECKER`/`ADMIN` 角色，映射 `checkin:verify`、`search:history`。密码使用 BCrypt(12)，与成员2一致；principal 不携带密码。过滤器链显式声明 `/ticket-admin/api/checkin`、`/ticket-admin/api/search`，未知路径一律 `authc`。

### 2.3 Elasticsearch 检索

消费 RabbitMQ 的订单/检票事件，以业务主键作为 ES 文档 id 做 upsert，避免重复消息产生重复文档。检索接口支持关键字、场次、核销状态过滤与分页。因为索引最终一致，响应带 `indexMayLag=true` 提示，且不用于核销资格判断。

### 2.4 Prometheus 指标

Micrometer 暴露 `cinema_checkin_total{result=...}`（成功/重复/未支付/无效/场次不匹配/异常）、`cinema_checkin_duration_seconds`（含直方图）与 `cinema_checkin_inflight`。管理端口 18082 独立暴露 `/actuator/prometheus`，避免公网访问。Grafana 面板提供 QPS、成功率、P95、在途、重复拦截等视图。

## 3. 与成员的协作

- 成员2：共用 `cinema_user` 与 `X-Trace-Id` 规范；不依赖 `cinema-security`。
- 成员4：共用 outbox_event；事件路由键 `ticket.checked_in`。
- 成员1：主业务 `/api/search/orders` 由其负责；本服务提供 `/internal/search/orders`。
- 成员6：配置 8082/18082 端口与 `/internal/**` 网络隔离。

## 4. 测试与证据

单元测试覆盖成功、重复、未支付、场次不匹配、无效票券；并发单元测试用 20 线程验证只有一次成功。真实外部依赖测试默认禁用，不提供伪造截图或性能数据。证据采集步骤见 `docs/TESTING.md` 与 `evidence/README.md`。

## 5. 自我评估

完成了从权限、核销、检索到监控的闭环设计，重点处理了"一次性"与"最终一致性"两个容易出错的点。未完成部分：本机没有跑真实 MySQL/ES/RabbitMQ 全链路压测，因此不宣称系统级性能结论；需要集成环境补齐证据。
