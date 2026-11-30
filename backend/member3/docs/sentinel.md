> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# Sentinel 流控演示

2026-11-29保持5QPS、消费者DegradeRule及启动恢复规则，错误响应增加traceId。本轮独立环境实测正常/异常/熔断/探测、Dashboard调整与重启，证据见[验收](member3/验收记录.md)。后台和HTTP追踪不改变限流/熔断判断，ticket-entry仍预留。

排期查询资源名 `showtimes-query`，默认每实例 5 QPS。预留订单抢票入口资源名 `ticket-entry`，默认每实例 10 QPS；未来订单模块在进入抢票路径时调用 `SentinelRules.checkTicketEntry()` 并在结束后 `Entry.exit()`。当前模块不实现占座。

规则通过 `SHOWTIME_QUERY_QPS` 和 `TICKET_ENTRY_QPS` 配置，服务启动时加载。超限的场次查询返回 HTTP 429 和 `{ "code": 429, "message": "当前请求较多，请稍后重试" }`，同时写 WARN 日志。Sentinel Dashboard 1.8.8 地址由 `SENTINEL_DASHBOARD` 配置，客户端命令端口由 `SENTINEL_CLIENT_PORT` 配置；Dashboard 只负责管理，真正限流发生在排期服务 JVM 中。

实测脚本（先启动排期实例，默认 8081）：

```powershell
python scripts/measure_sentinel.py --url http://127.0.0.1:8081/api/showtimes --count 4 --workers 1 --delay-ms 250
python scripts/measure_sentinel.py --url http://127.0.0.1:8081/api/showtimes --count 20 --workers 20
```

调整规则可修改 `SHOWTIME_QUERY_QPS=30` 并重启该实例，或在 Dashboard 对 `showtimes-query` 资源下发临时规则。Dashboard 规则未做持久化，服务重启会恢复环境变量配置。多实例时每个实例各自计数，不应把 5 QPS 说成全系统总阈值。实际三组数据见 `test-record.md`。

本机 Dashboard 接入截图见 `evidence/REDACTION.md`：页面显示 `cinema-schedule-service` 实例及两条 QPS 规则。2026-11-27 的 Compose 复现中，Dashboard API 也确认容器化排期实例健康在线，流控规则为 `showtimes-query=5 QPS`、`ticket-entry=10 QPS`；验证记录见 `test-record.md`。

## 第二轮：真实熔断与规则恢复

压测默认地址已改为127.0.0.1:8081；8084 为协调器B。count范围1–100000，workers范围1–200，delay-ms>=0，URL必须HTTP(S)。输出各HTTP状态数、timeout/connection/unexpected错误数、mean/max/P95（nearest-rank），保留 success/limited/other 旧字段。耗时包含网络，不能据此宣称生产容量。

消费者新增 Sentinel DegradeRule（客户端版本仍1.8.8），保护 schedule-downstream 的真实下游调用；实验资源 schedule-experiment 仅 governance-demo profile 可访问。异常数策略统计窗口10秒，最小请求数3，count=2（超过2次，即第3次异常打开），熔断窗口3秒。阻断请求不会执行下游 Supplier；窗口后允许半开探测，成功关闭，失败重新打开。上游429不计入下游异常；流控、普通异常处理和熔断分开呈现。

`python scripts/round2_acceptance.py circuit` 验证正常200、连续模拟异常503、熔断503带 X-Sentinel-Blocked=degrade、等待窗口后探测200、恢复200。ticket-entry 仍仅是订单入口预留，未实现抢票业务。每实例QPS不能当全局限流。

`python scripts/round2_acceptance.py dashboard` 登录本地Dashboard，将schedule-a的showtimes-query从5改成0，实测4次均429，然后重启客户端并从Dashboard重新拉取实际规则，验证恢复5及正常200。客户端命令端口为懒启动，验收会等待它就绪；没有增加规则持久化。接口依据 [Sentinel 1.8.8 FlowControllerV1](https://github.com/alibaba/Sentinel/blob/1.8.8/sentinel-dashboard/src/main/java/com/alibaba/csp/sentinel/dashboard/controller/FlowControllerV1.java)。
