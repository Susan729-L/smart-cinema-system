# 测试与验收

1.2.0新增排期公开路径、CORS操作/版本头、无内部桥默认拒绝测试。成员三原应用的整合副本另跑其全部Maven测试（含8项更新后的Member2ActualCompatibilityTest）；scripts/member3-http-smoke.py使用两个真实JAR和认证服务签发的JWT进行TCP/HTTP验证。结果在evidence/member3-integration-tests.json、member3-integration-build.log、member3-http-smoke.json，原始兼容测试报告在evidence/member3-surefire。H2/关闭Nacos范围应与真实全组验收区分。

1.2.0 新增 `Member5AccountCompatibilityTest`：使用成员五原始 JdbcCheckinUserProvider/CheckinUserProvider/CheckinUser 三份源码（仅 test scope），验证成员二初始化的 CHECKER 在共享测试表中能被正确读取，BCrypt(12) 可验密、ID一致、权限正确，且不会重置密码、提升 USER 或重新启用禁用账号。原文件来源及哈希见 evidence/member5-source-snapshot.json。这不等于完整 Shiro/MySQL 联调。

新增 `python scripts/checker-bootstrap-smoke.py`：以 integration profile 启动真实新版 JAR 三次，使用同一持久化 H2 数据库验证创建、重复初始化不改密码、关闭初始化后旧账号仍有效。报告在 evidence/checker-bootstrap-smoke.json，真实启动日志按阶段保存。重跑后的 JUnit 和 HTTP 数量以 evidence 当前结果为准。

## 已可独立执行

`mvn clean verify`：测试使用真实 Spring Security FilterChain、真实签名 JWT、BCrypt 和 H2 JDBC。账号数据按用例重置；测试 profile 不运行 dev 初始化器。

| 测试类 | 范围 | 能证明什么 |
| --- | --- | --- |
| SecurityIntegrationTest | 注册/登录、错误凭证、禁用账号、角色、订单归属、令牌篡改、过期/issuer/audience/sub/exp、CORS、默认拒绝、健康检查、订单状态夹具 | 认证鉴权模块可用，主业务约定可连接；夹具不证明真实订单实现 |
| LoggingTest | trace 透传/生成、orderId 关联、敏感字段不记录、异常后 MDC 恢复、线程复用不泄漏 | 日志 filter 的局部行为 |
| ExternalBusinessTest | 可选真实 HTTP 订单幂等、跨用户拒绝、支付后拒绝取消、支付/主动取消竞争 | 仅在配置真实服务且运行通过后，证明相应实际业务接口 |

默认本地结果与每个用例名称见 `evidence/TEST-REPORT.html`、`junit-summary.json`，原始 Surefire 报告在分发包 `evidence/surefire/`。未配置外部环境时 3 个 ExternalBusinessTest 跳过，报告必须保留跳过状态。

`python scripts/smoke.py`：启动真实可执行 JAR，通过 TCP/HTTP 验证 health、登录、/me、注册、重复用户名、拒绝自报角色、无效令牌和禁止路径。结果见 `evidence/http-smoke.json` 和真实标准输出 `runtime.log`。脚本仅停止自己启动的子进程，默认端口 18081；启动前检查端口未占用。分发包中改为 `python scripts/smoke.py --jar bin/auth-service-1.2.0.jar`。

## 真实业务外部测试（成员 2 与 4 联调）

仅在可清理的测试环境使用。准备两个不同 USER 账号及同一场次至少三个 AVAILABLE 座位，支付测试会使其中座位成为 SOLD，重跑前需重建测试场次或补充新座位。

```powershell
$env:CINEMA_E2E_BASE_URL='http://localhost:8080' # 全组路由入口，含认证和订单
$env:CINEMA_E2E_USERNAME='viewer'
$env:CINEMA_E2E_PASSWORD='CinemaDemo123!'
$env:CINEMA_E2E_OTHER_USERNAME='otheruser'
$env:CINEMA_E2E_OTHER_PASSWORD='CinemaDemo123!'
$env:CINEMA_E2E_SHOWTIME_ID='1'
$env:CINEMA_E2E_SEAT_IDS='101,102,103'
mvn verify
```

如果全组响应采用 data 包装、业务错误码/支付幂等规则不同，先统一契约再修改外部测试；不得为通过测试跳过真实归属校验。测试只触发主动取消，不模拟 RabbitMQ 的真正超时消息；需要成员 4 独立验证支付/超时竞争。

## 集成后仍要验证（本交付未冒充已完成）

1. MySQL 8 表创建、用户名唯一、BCrypt 登录；主库连接和读写路由；关闭 H2 dev。
2. 真正的 200 并发抢 10 个座位，核对 MySQL 最多 10 个有效占用；Redis 锁 token 和最终数据库约束一致。
3. RabbitMQ 相同 eventId 重复投递、重试、死信、超时取消，检查实际表状态。
4. 并发支付与 RabbitMQ 超时取消，只允许一个终态；核对座位、票券、outbox 同事务。
5. 独立 Shiro 检票权限、未支付拒绝、重复/并发核销一次；ES 索引延迟不影响核销资格。
6. 端到端前端登录—选座—支付—检票，以及管理员统计；多副本/故障转移、监控指标。

## 应保存的真实截图

IDE/Maven 测试树或终端 BUILD SUCCESS、HTTP 登录与 /me（遮住 token）、401/403、实际 stdout 中服务/traceId/orderId、全组真实订单支付与取消记录、检票唯一记录、真实数据库约束。可以打开 HTML/JSON 结果截图作为辅助，不能合成界面截图或将测试夹具标为真实业务。
