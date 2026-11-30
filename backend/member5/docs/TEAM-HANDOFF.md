# 成员5 → 全组交接说明

## 1. 我交付什么

| 交付项 | 位置 | 说明 |
| --- | --- | --- |
| 检票服务源码 | `checkin-service/src/main/java/edu/cinema/**` | Shiro 权限、一次性核销、ES 检索、Prometheus 埋点 |
| 可执行 JAR | `bin/checkin-service-1.0.0.jar` | 打包脚本生成；本源码包不含未构建的二进制 |
| MySQL 建表 | `checkin-service/src/main/resources/db/schema.sql` | ticket / checkin_record / outbox_event |
| ES 索引模板 | `checkin-service/src/main/resources/es/*.json` | `cinema-checkin-v1`、`cinema-order-v1` |
| 监控配置 | `monitoring/` | Prometheus 抓取 + Grafana 面板 |
| 测试与证据规范 | `docs/TESTING.md`、`evidence/README.md` | 不提供伪造 PASS |

## 2. 全组必须遵守的边界

1. **鉴权不叠加**：主业务 API 用成员2的 Spring Security + JWT；检票管理端独立用 Shiro。不要把 `cinema-security` 依赖加进 `checkin-service`。
2. **路径不冲突**：成员2的 FilterChain 已声明 `/ticket-admin/** denyAll`；成员5服务只暴露 `/ticket-admin/api/**`，另提供 `/internal/search/orders` 供内部调用。`/api/search/orders` 仍由主业务 API 暴露给前端。
3. **用户表共用**： Shiro Realm 读成员2的 `cinema_user`，角色必须是 `CHECKER` 或 `ADMIN`；`USER` 不能检票。密码哈希用 `BCryptPasswordEncoder(12)`，与成员2一致。
4. **ES 最终一致**：检索结果只用于历史查询。检票资格、支付状态、座位状态必须回 MySQL 主库。
5. **核销唯一性**：三层防线 = MySQL 条件更新 `checked_in=0` + `checkin_record.ticket_id` 唯一索引 + 事务内 outbox。任何一层都不能省。

## 3. 需要别人配合的事

| 对象 | 请求 | 不做的后果 |
| --- | --- | --- |
| 成员2 | 在 `cinema_user` 建 `CHECKER` 账号；确认 BCrypt(12) | 检票端无法登录 |
| 成员4 | 确认 `outbox_event` 表结构；确认事件路由键 `ticket.checked_in`；支付成功时写 `ticket` 表 | 核销后 ES 索引不更新 |
| 成员1 | 前端管理页调用 `/ticket-admin/api/checkin`（带 Shiro 会话）；用户侧检索仍走主业务 `/api/search/orders` | 前后端路径错配 |
| 成员6 | K8s/Compose 暴露 `8082` 与 `18082`；`/internal/**` 仅集群内可达 | 指标无法抓取或内部端点误暴露 |

## 4. 已知限制

- 未在这里跑真实 MySQL/ES/RabbitMQ 集成测试；`ExternalBusinessTest` 默认 `@Disabled`，不会假通过。
- 没有提供构建好的 JAR 和测试报告；请按 `docs/TESTING.md` 在自己机器执行后填充 `evidence/`。
- `outbox_event` 若与成员4表结构不同，以成员4为准，调整 JPA 实体映射，不要重复建表。
