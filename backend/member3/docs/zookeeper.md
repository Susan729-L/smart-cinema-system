> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# ZooKeeper 对账选主与集成

2026-11-29补偿客户端优先SCHEDULE_COORDINATOR_BEARER_TOKEN，未设时兼容原共享token。任务建立独立TraceId/requestId，逐操作保留operationId并清理上下文；失去领导权后的新请求检查保留。取消操作未知404/非法400，已受理可跨原开场时间重试；实际MySQL+Mock并发幂等及断连接管见[验收](member3/验收记录.md)，已发出的请求仍需对端事务幂等。

两个 `cinema-coordinator` 实例连接相同 `ZK_CONNECT`，在 `/cinema/reconciliation/leader` 上用 Curator `LeaderLatch` 竞争领导权。`GET /internal/coordinator/status` 显示 `LEADER` 或 `FOLLOWER`。Follower 每轮仅记录 `scan=skipped`，Leader 才发起对账。

`RECONCILE_DRY_RUN=true` 为默认模式，Leader 记录批次并返回 `scanned=0,repaired=0,skipped=0`，完全不调用订单服务。真实模式设为 `false`，并提供 `ORDER_RECONCILE_URL`（未来订单服务的完整 `POST /internal/orders/reconcile` 地址）。请求体：

```json
{"batchSize":100,"requestId":"reconcile-1795504587"}
```

响应体：`{"scanned":100,"repaired":3,"skipped":97}`。`RECONCILE_BATCH_SIZE` 默认 100，`RECONCILE_INTERVAL_MS` 默认 30000。请求 ID 由时间窗口生成；每次最多重试 3 次且复用同一个 ID，重试前再次确认领导权。领导权可能在 HTTP 请求执行期间丢失，所以订单服务必须按 `requestId` 去重，并用数据库事务和条件更新确保重复执行安全。ZooKeeper 不修改订单库。

演示顺序：启动 ZooKeeper，再启动协调器 A（端口 8083）与 B（端口 8084）；查看状态和日志，确认只有 Leader 有 `requestId` 对账日志。停掉 Leader，等待重新选举，确认 Follower 接管并继续执行；恢复原实例，确认仍只有一个 Leader。`mvn test` 已用 Curator TestingServer 验证双参与者选主、关闭 Leader 后接管、单主扫描与 dry-run。官方 ZooKeeper 3.9.3 本地服务端上的两个独立应用 JVM，以及 Compose 中 ZooKeeper 3.9.7 与两个协调器容器，均已按此顺序实测；容器日志见 `docs/evidence/coordinator-compose-live.log`。

## 第二轮：HTTP Mock、幂等和故障恢复

默认仍 dry-run。compose.mock.yml 才让A/B设置 RECONCILE_DRY_RUN=false、调用8090 mock-orders。Mock JAR以mock-orders profile启动，禁用协调器、选主与扫描组件；内存里有超时HELD、已支付座位错误、已取消仍HELD、正常已支付四条数据。按订单状态计算目标座位状态和过期取消，结果实际计算为首次 scanned=4/repaired=3/skipped=1。

同步临界区保护Mock状态和requestId结果缓存，重复请求返回原响应、repairEffects不增加；新请求扫描已修复数据时 repaired=0。缓存最多10000条，满时拒绝新批次；Mock重启会丢状态，不具备正式持久幂等保障。真实订单必须在数据库事务中持久化去重、条件更新和修复结果。

LeaderCoordinator 同时检查 LeaderLatch、客户端实际连接及连接状态门控；SUSPENDED/LOST后不再发新请求，重试前再检查。HTTP已发送时无法撤销，真实订单服务仍必须幂等。ZooKeeper readiness断开返回503，不能把进程存活当成具备领导权。

`python scripts/round2_acceptance.py mock` 记录实际HTTP调用者、重复请求、修复效果；分别验证Leader正常stop、强制kill，随后停止ZooKeeper直到两个实例均Follower，等待7秒确认无新请求，再恢复并确认继续扫描。已有请求可能在断连通知前或途中完成，验收从连接丢失已被观察后开始统计。

ORDER_RECONCILE_BEARER_TOKEN 可选配置会注入Authorization Bearer，X-Coordinator-Instance 标明调用者；Mock在配置token时验证它。凭据不写日志或响应。最终认证发行方案待卢钰钰确认。通过Nacos调用订单的方案见 nacos.md，目前不擅自确定正式serviceId。

## 第三轮取消补偿

CancellationCompensator复用当前LeaderLatch和周期，仅Leader启用 CANCELLATION_COMPENSATION_ENABLED 后主动查询排期 `/internal/cancellations/pending`，获取根进度再以同ID调用retry；Follower或失去连接/领导权时不发下一个任务。它不更新任何订单/退款表。默认关闭、演示覆盖文件才打开，内部Bearer配置沿用 SCHEDULE_SERVICE_BEARER_TOKEN。

真实MySQL中退款失败保持CANCELLING/CLOSED，强制停止Leader后另一个实例继续补偿，累计模拟退款/作废效果仅一次。已经发送的HTTP可能继续完成，安全依靠对端持久幂等与事务，不能宣传ZooKeeper提供跨服务事务。见 round3-delivery.md 和 integration-contract.md。
