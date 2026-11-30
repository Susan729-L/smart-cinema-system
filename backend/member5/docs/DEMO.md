# 成员5 答辩演示脚本（约 3 分钟）

## 前置

- 已用 dev profile 启动检票服务（`http://localhost:8082`）。
- 浏览器打开 Grafana 面板并导入 `monitoring/grafana-checkin-dashboard.json`。

## 步骤

1. **权限边界**（30 秒）
   - 说明：主业务 API 用 Spring Security + JWT；检票管理端独立用 Shiro，不叠加。
   - 演示：未登录访问 `/ticket-admin/api/checkin` 被拦截；用 `checker01` 登录成功，响应含 `CHECKER` 与 `checkin:verify`。

2. **一次性核销**（60 秒）
   - 演示：`POST /ticket-admin/api/checkin` 提交 `TKT-DEMO-0001`。
   - 第一次：`status=SUCCESS`，展示 `checkinNo`。
   - 第二次：同一票券，`status=ALREADY_CHECKED_IN`。
   - 讲清三层防线：条件更新 + 唯一索引 + 事务 outbox。

3. **并发核销证据**（30 秒）
   - 展示 `CheckinConcurrencyTest` 通过：20 线程只有 1 次成功，流水只有 1 条。
   - 若已做端到端压测，展示响应汇总与 MySQL 核对 SQL；否则明确说"只做了单元测试级并发验证"。

4. **ES 检索**（30 秒）
   - 等 1~2 秒后调用 `GET /ticket-admin/api/search?keyword=TKT-DEMO-0001&checkedIn=true`。
   - 展示命中字段，并说明 ES 最终一致、核销资格仍回主库。

5. **监控**（30 秒）
   - Prometheus target `cinema-checkin` UP。
   - Grafana 面板展示 QPS、成功率、P95、在途请求、重复核销拦截随刚才请求变化。
   - 提醒：面板数字来自真实运行，不使用模拟数据。

## 老师可能追问

- 为什么 Shiro 和 Spring Security 不放在一条链？→ 成员2 FilterChain 对 `/ticket-admin/** denyAll`，且设计文档 4.2 要求独立。
- 为什么 ES 不能决定能不能检票？→ 索引最终一致；支付/核销资格必须主库强一致。
- 重复消息怎么办？→ ES 文档 id 用业务主键 upsert；outbox 有 event_id 主键。
- 为什么没看到压测截图？→ 本机未跑真实压测；只提供脚本与单元测试，不编造数据。
