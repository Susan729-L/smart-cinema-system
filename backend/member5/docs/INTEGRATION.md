# 成员5 集成说明

## 1. 与成员2（认证与测试）集成

成员2的主业务安全模块 `cinema-security` 声明：

- `POST /api/auth/login|register` 公开；`GET /api/movies`、`/api/showtimes/**`、`/actuator/health` 公开。
- `/ticket-admin/**`、`/actuator/**` 在主业务应用中 `denyAll`。
- `GET /api/search/orders` 允许 `USER/ADMIN`。
- JWT：`issuer=cinema-auth`、`audience=cinema-main-api`、HS256、角色 claim `roles`。

因此：

- 检票服务**独立部署**，不依赖 `cinema-security`，使用自己的 Shiro Realm。
- Shiro 账号来自同一张 `cinema_user` 表；`role_code IN ('CHECKER','ADMIN')` 才映射检票权限。
- 主业务登录后得到的 JWT **不能**直接用于检票端；检票端走 `/ticket-admin/api/login` 获取自己的会话。
- 链路追踪沿用 `X-Trace-Id` 头与 Logback `traceId` MDC 字段，格式与成员2一致。

## 2. 与成员4（订单与并发）集成

- 支付成功事务里写 `ticket`：`ticket_code` 唯一、`checked_in=0`。
- 本模块核销时在**同一事务**执行：
  1. `UPDATE ticket SET checked_in=1 ... WHERE id=? AND checked_in=0`；
  2. `INSERT checkin_record(ticket_id, ...)`；
  3. `INSERT outbox_event(event_type='TICKET_CHECKED_IN', ...)`。
- 成员4的统一 outbox publisher 读取 `outbox_event` 并发布；路由键约定 `ticket.checked_in`。
- 若成员4暂未提供发布器，可临时设置 `CHECKIN_OUTBOX_RELAY_ENABLED=true` 启用本模块兜底发布器；统一发布器就绪后关闭，避免重复。

## 3. 与成员1（前端）集成

| 前端页面 | 调用 | 鉴权 |
| --- | --- | --- |
| 用户历史订单检索 | 主业务 `GET /api/search/orders` | 成员2 JWT |
| 检票管理端登录 | `POST /ticket-admin/api/login` | Shiro 会话 |
| 检票核销 | `POST /ticket-admin/api/checkin` | Shiro `checkin:verify` |
| 管理端历史检索 | `GET /ticket-admin/api/search` | Shiro `search:history` |

注意：检票端请求不要带主业务 JWT 到 `/ticket-admin/**`，那在主业务应用会被 `denyAll`；直接请求检票服务端口。

## 4. 与成员3/6 集成

- RabbitMQ：交换 `cinema.topic`（topic），队列 `cinema.search.index` 绑定 `ticket.#` 与 `order.#`。
- Elasticsearch：`cinema-checkin-v1`、`cinema-order-v1` 单节点开发配置，索引创建模板在 `resources/es/`。
- 部署：业务端口 `8082`，管理端口 `18082`（Prometheus 抓取）。`/internal/**` 只能集群内访问。

## 5. 冲突时的处理原则

- 表结构冲突：以先落地且被多数成员使用的表为准，本模块改映射。
- 事件字段冲突：以成员4 outbox 的 `event_id / aggregate_id / event_type / payload` 为基准，本模块只读取 `payload` 内的业务字段。
- 鉴权冲突：绝不在同一请求链同时启用 Spring Security 与 Shiro；独立服务边界优先。
