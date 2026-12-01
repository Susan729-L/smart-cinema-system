# 成员 2：认证、测试与日志

订单列表最新同步：`GET /api/orders`已按成员四cb913ce约定加入USER/ADMIN允许清单；补角色边界测试，USER本人过滤仍由真实订单服务执行。组件继续1.2.0，集成前重新`mvn clean install`并重建订单镜像/进程。

最新：成员四真实订单已上传，本轮修复非Web测试误加载HTTP安全链，补可重复的双服务JWT/订单联调和外部JUnit独立认证地址；见[订单兼容修复说明](docs/MEMBER4-ALIGNMENT-20261201.md)。请先重新mvn clean install更新本地1.2.0构件。之前“未收到订单”属于历史基线。

2026-12-01同步入口：[按最新团队分支的核对与接入说明](docs/TEAM-SYNC-20261201.md)。公开认证接口与组件版本继续1.2.0；本轮补前端8088精确来源回归及前端/部署交接，不直接扩大默认白名单。

**1.2.0 最新接入入口：[成员三对齐指南](docs/MEMBER3-ALIGNMENT.md)。已补公开排期路径、操作/版本CORS头及默认拒绝的内部服务身份桥。`integration/member3-overlay` 与准备脚本供成员三原包生成可审查整合副本。成员五上一轮CHECKER能力保留。**

对应原方案成员 2 的 **Spring Security / JUnit / Logback**，Java 17、Spring Boot 3.3.5、Maven 3.9+。本目录是可独立构建的交付单元，不包含其他成员的 Redis、RabbitMQ、排期和 Shiro 业务实现。

**本版 1.2.0 已按收到的成员五文件补充。集成人先读 [成员五对齐说明](docs/MEMBER5-ALIGNMENT.md) 和根目录的 [最终交接 TXT](最终整合交接说明.txt)。新增 CHECKER 受控初始化与成员五原始账号代码兼容测试；主业务依赖从 1.0.0 升为 1.2.0。原始成员五交付未改动。**

## 先运行

```powershell
mvn clean verify
java -jar auth-service/target/auth-service-1.2.0.jar --spring.profiles.active=dev
```

无 Maven 时，分发包中的 `bin/auth-service-1.2.0.jar` 可直接用第二条命令启动（替换路径为 `bin/…`）。开发服务监听 8081，`GET /actuator/health` 检查健康状态。

dev 账号：`viewer`、`otheruser`（USER），`admin`（ADMIN），`checker01`（CHECKER），密码均为 `CinemaDemo123!`。这些账号仅在显式启用 dev profile 时创建，H2 内存数据重启即消失。集成环境使用 MySQL、独立随机密钥，不启用 dev。真实共享 CHECKER 账号使用 `scripts/start-with-checker-bootstrap.ps1` 初始化，详见对齐说明。

```powershell
$body = @{username='viewer'; password='CinemaDemo123!'} | ConvertTo-Json
$login = Invoke-RestMethod -Uri http://localhost:8081/api/auth/login -Method Post -ContentType application/json -Body $body
Invoke-RestMethod -Uri http://localhost:8081/api/auth/me -Headers @{Authorization="Bearer $($login.accessToken)"}
```

## 交付内容

| 目录 | 用途 |
| --- | --- |
| cinema-security | 主业务应用引入的角色鉴权、JWT 验证和 CurrentUser 工具 |
| cinema-observability | 可复用的日志模块；成员五当前已自带同名实现，不要重复引入 |
| auth-service | 注册、登录、当前身份、JDBC 账号存储、开发演示账号 |
| auth-service/src/test | 认证/授权/日志测试；显式标注的订单夹具；可选真实订单联调测试 |
| docs | 接口约定、按成员联调说明、个人报告、演示与验收清单 |
| scripts | 冒烟验证与交付打包脚本 |
| evidence | 实际构建、运行记录与测试报告；以最终文件为准 |

先读 [组员同步说明](docs/TEAM-HANDOFF.md)，再按 [集成指南](docs/INTEGRATION.md) 合并。接口见 [API](docs/API.md)，本人报告见 [个人任务报告](docs/MEMBER2-REPORT.md)。

已生成的可编辑材料：[个人 Word 报告](docs/member2-report.docx)、[组员同步 Word](docs/team-handoff.docx)、[7 页个人答辩 PPT](docs/member2-presentation.pptx)。[真实测试报告](evidence/TEST-REPORT.html)可直接用浏览器打开。

分发包还包括 `bin/` 下的可执行服务 JAR 与两个公共模块 JAR，源码目录中的 `target/` 不随包传送。重新打包前运行测试与冒烟，再执行 `python scripts/package.py`；加 `--documents` 可再生成 Word/PPT（需要 python-docx/python-pptx）。压缩包 SHA-256 校验值在同名 `.zip.sha256` 文件，每个包内文件的哈希在 `SHA256SUMS.txt`。

## 重要边界

公共安全模块必须装到实际处理订单的应用；仅让网关验 JWT 而后端信任 `X-User-Id` 不安全。URL 角色校验不能替代订单归属校验，组员 4 必须在服务层查主库后调用 `CurrentUser.requireOwner*`。

本地 JUnit 的订单状态测试使用内存夹具，只验证鉴权连接方式和状态契约。真实 Redis/MySQL/RabbitMQ 的防超卖、支付/超时竞争，以及 Shiro 重复核销，需要全组集成后执行，不能用本地测试报告替代。可选 `ExternalBusinessTest` 未配置真实服务时会跳过，详见测试说明。
