# 当前接入基线与待处理差异

主业务安全公共模块版本1.2.0；认证Boot3.3.5，成员三Boot3.2.9/Cloud2023.0.3/Alibaba2023.0.3.4，分别运行。主业务Spring Security与独立检票Shiro不叠加。

容器端口为认证 `8081`、排期 `8083`、检票 `8082`、检票管理端口 `18082`、订单 `8084` 和协调器 `8085`。Nginx 托管 H5，主机使用统一入口 `8080`。`GET /api/showtimes/{id}/seats` 先匹配订单服务，其他场次查询和管理路由由排期处理。订单服务接管 `/api/orders` 和 `/api/orders/**`，独立检票继续使用 `/ticket-admin/api/**`。

认证、订单和检票共享 MySQL 的 `cinema` 库。支付事务写入 `orders`、`ticket` 和 `outbox_event`，核销用同一主库判定支付状态并写核销记录。排期使用 `cinema_schedule`。三个主业务服务共享 JWT 配置，订单与排期和 ZooKeeper 协调器使用各自的内部 Bearer 凭据。网关保留 `/internal/**` 和 `/actuator/**` 为容器内部路径。

详细二/三兼容步骤：backend/member2/docs/MEMBER3-ALIGNMENT.md。由于仓库目录调整，其中历史交付路径member3-compatible在本仓库对应backend/member3；成员二路径对应backend/member2。二/五共享CHECKER：backend/member2/docs/MEMBER5-ALIGNMENT.md。

成员三当前README包含原包历史说明，当前以已导入兼容代码和本页为准。不要将历史阻塞测试报告误读为本轮集成失败或全链路成功。

成员 3 的接管核对见[小组接入说明](../backend/member3/docs/member3/小组接入说明-20261130.md)。统一部署保留成员 2 公共组件 1.2.0 与排期的 `member2-compat` 桥接。

成员 2 的最新公共安全组件已允许 `GET /api/orders`，订单服务执行本人过滤。购票前端读个人订单时使用这条接口。检票搜索服务只向对应 Shiro 权限开放历史，涉及普通用户的全文搜索需要另行确认归属过滤后再接入。

订单服务统一发布共享 outbox 的事件。核销事件使用 `ticket.checked_in`，检票服务消费 RabbitMQ 中的订单和核销事件并写 Elasticsearch。浏览器查到的支付状态和票券仍以 MySQL 为准。

订单读写路由支持通过 `ORDER_REPLICA_JDBC_URL` 指向已配置的 MySQL 只读副本，默认 Compose 由同一实例提供两个数据源。运营看板仍使用演示数据，真实统计接口和口径待确认。Kubernetes 部署配置和双副本验收步骤见[订单双副本验收](../deploy/k8s/README.md)。

本轮统一联调结果见[成员 6 验证记录](verification-baseline/member6-unified-compose.json)。

## 2026-12-03 接口修复补充

以 [接口衔接修复交接](interface-linkup-20261203.md) 为本轮增量依据：公众座位校验、真实占用ID、操作路由、REFUNDED/VOIDED、主库互斥、上海时区与检票时间窗。旧说明中的物理删券及退款后仍PAID行为已修正；历史记录保留供追溯。
