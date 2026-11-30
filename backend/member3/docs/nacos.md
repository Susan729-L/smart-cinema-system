> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# Nacos 注册发现演示

2026-11-29保留原发现实现与双实例模型，增加出站X-Trace-Id传播，不改负载均衡与3/5秒超时。本轮使用独立MySQL和项目复测，见[验收](member3/验收记录.md)。协调器订单对账仍用ORDER_RECONCILE_URL，未来按Nacos发现由4/6对接，未虚称已接正式订单。

排期服务名固定 `cinema-schedule-service`，消费者用 `@LoadBalanced RestTemplate` 请求 `http://cinema-schedule-service/api/showtimes`。服务地址由 Nacos Discovery 提供；消费者不写死实例 IP 或端口。注册元数据含模块名与 API 版本，健康端点为 `/actuator/health`。

先启动 Nacos 2.4.3（Compose：`docker compose up -d nacos`），再启动排期实例和消费者。第二个排期实例设置 `SCHEDULE_PORT=8084`、`SENTINEL_CLIENT_PORT=8720`；两个实例均设同一个 `NACOS_SERVER_ADDR`。检查：

```powershell
Invoke-RestMethod http://localhost:8082/demo/instances
Invoke-RestMethod http://localhost:8082/demo/showtimes
```

前者应显示两个端口，后者应返回场次 JSON 数组。停掉其中一个排期实例后，再查实例列表与调用结果。演示消费者关闭 Spring Cloud LoadBalancer 本地缓存，以及时反映 Nacos 实例摘除。连续请求超过 5 QPS 时可能收到 Sentinel 429，因此健康路由测试需保持低速率。

本机 2026-11-24 实测数据见 `test-record.md`。Nacos 2.4.3 服务端使用官方独立发行包和内嵌存储运行，Compose 场景尚待实测。

## 第二轮：共享 MySQL 双实例

使用 README 的 compose.dual.yml 命令启动 schedule-b（8085），与 schedule-a（8081）共用 MySQL 数据卷和 cinema-schedule-service 服务名。排期响应头 X-Schedule-Instance 显示 schedule-a/schedule-b，消费者转发该头以确认实际路由。

`python scripts/round2_acceptance.py nacos` 真实检查：两个实例注册、12次消费者调用、A新增电影B读取、B修改A读取、停止B后消费者仅命中A、恢复B后再次分流。记录见 docs/evidence/round2/nacos-*.json。本轮基于真实 MySQL，不使用 H2 数据解释一致性。

未来协调器通过 Nacos 发现订单服务的方案：与代光金确认 serviceId/group/namespace 后，为协调器增加与现有 BOM 同版本的 DiscoveryClient 与 LoadBalanced HTTP 客户端，目标 URI 使用订单服务名；保留 requestId、超时、有限重试和服务间认证。当前协调器仍按 ORDER_RECONCILE_URL 调用，未擅自固定正式订单服务名或声称已接入。

## 第三轮订单客户端

HttpOrderAdapter默认按 cinema-order-service 通过LoadBalanced RestTemplate发现订单，ORDER_SERVICE_URL仅用于明确的独立Mock直连覆盖。`round3_nacos_orders.py` 在隔离Nacos注册带心跳的临时Mock实例、清空直连覆盖并实际完成初始化/开售/取消，结束恢复配置并注销测试实例；若已有订单实例则拒绝混入测试。此结果证明真实Nacos发现链路，但订单实现仍是MOCK。

本机验证发现容器重建后旧hostname保存在Nacos Raft peer中，持久注册组无Leader。已先备份数据目录、核对仅单节点，通过官方维护接口恢复当前peer，未删除数据；Compose新增稳定hostname cinema-nacos。证据 nacos-peer-recovery.json，失败和成功记录均保留。该恢复不是通用多节点运维步骤，不可直接套用到生产集群。[官方2.4.3维护控制器](https://github.com/alibaba/nacos/blob/2.4.3/core/src/main/java/com/alibaba/nacos/core/controller/CoreOpsController.java)。
