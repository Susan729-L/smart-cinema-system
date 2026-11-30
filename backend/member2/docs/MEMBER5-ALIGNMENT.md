# 成员五文档对齐：成员二最终整合补充

版本：1.2.0；整理日期：2026-11-29。以收到的 `team-handoff.docx` 及成员五包中真实源码为依据。原 1.0.0 已发给组员，本版独立发布，不覆盖旧交付包。

## 已落实到成员二的要求

| 成员五要求 | 本版落实 | 检查方式 |
| --- | --- | --- |
| cinema_user 中准备 CHECKER | dev 新增 checker01；真实数据库新增默认关闭的受控初始化开关 | CheckerProvisioner、启动初始化器、真实进程初始化测试 |
| BCryptPasswordEncoder(12) 一致 | 继续使用原有 cost=12；初始化也用同一 PasswordEncoder | 断言哈希前缀及用成员五原始 provider 实际验密 |
| 共用表、身份 ID 与角色 | 继续沿用 id/username/password_hash/role_code/enabled | 三个成员五原文件进入 test scope，实际读取同一 H2 测试表 |
| 不在同一请求链叠加鉴权 | 主业务 /ticket-admin/** 仍拒绝；检票端独立 Shiro 会话 | 原安全测试及新 CHECKER HTTP 检查 |
| traceId 规范一致 | 保留 X-Trace-Id 与脱敏 Logback 约定；说明成员五已有本地日志副本 | 源码核对及原日志测试 |

新增账号初始化只接受合法用户名和合规密码。已存在启用的 CHECKER 不改密码；同名为 USER/ADMIN 或账号禁用则报错，不升级角色、不重新启用。数据库用户名唯一约束仍生效。公开注册继续只能创建 USER。

## 集成人按这个顺序做

1. 用本版 `member2/` 替换集成分支中的旧版成员二源码。不要让两个不同版本的同名源码同时参与编译。执行 `mvn clean install`，其他主业务应用的 Maven 依赖升级为 1.2.0。
2. 在 MySQL8 主库执行 `auth-service/src/main/resources/db/schema.sql`，确认认证服务和检票服务 DB_URL 指向同一库。两个独立 dev H2 即便都叫 cinema_user，也不是共享数据库。
3. 在 PowerShell 设置 DB_URL、DB_USERNAME、DB_PASSWORD、JWT_SECRET。其他配置参考 integration/shared.env.example，文件是模板，不能直接当真实凭证使用。
4. 进入 member2，执行 `./scripts/start-with-checker-bootstrap.ps1`，在隐藏输入框设置 checker01 的密码。该脚本只接受 MySQL，强制 integration profile，后台以 BCrypt(12) 写入账号。新账号日志为 `checker_bootstrap result=CREATED`；已存在有效 CHECKER 为 `EXISTS_UNCHANGED`，输入新密码不会重置旧密码。
5. 用 integration/verify-shared-accounts.sql 核对角色、启用状态和 BCrypt 成本。初始化器只建账号，不建表，不负责管理员账号，也不操作成员五业务表。
6. 停止此次前台进程后，正常启动认证服务：`java -jar bin/auth-service-1.2.0.jar --spring.profiles.active=integration`。不要长期设置 CHECKER_BOOTSTRAP_ENABLED=true；脚本退出时会恢复它管理的环境变量。
7. 启动成员五的检票服务，用同一 MySQL 库和刚才设置的密码登录 Shiro；真实环境不启用其 dev 的 SEED_CHECKER。最后完成下述真实会话验收。

也可不使用 PowerShell 脚本，临时在认证服务的受控环境注入 CHECKER_BOOTSTRAP_ENABLED=true、CHECKER_USERNAME、CHECKER_PASSWORD 后启动。密码没有默认值，不应放入命令行或源码。与 dev 同时启用会明确拒绝启动，避免将共享账号错误地建到内存库。

## 检票端登录方式与前端约定

主业务：POST /api/auth/login 是 JSON，得到 JWT；后续 Authorization: Bearer token。

检票端：POST /ticket-admin/api/login 是表单 username/password，得到 Shiro 会话 cookie；后续带同一会话访问 checkin/search。两套身份会话不能互相替代。前端管理页要保留 cookie，建议同源 Nginx 代理；跨域 cookie 的允许来源、credentials 和 SameSite 等由成员一/五/六共同确认，不沿用主业务 Bearer-only CORS 规则。

PowerShell 手工验收示例（需先启动真实成员五服务）：

```powershell
$checkerSecret = Read-Host '检票员密码' -AsSecureString
$checkerPlain = (New-Object System.Net.NetworkCredential('', $checkerSecret)).Password
$login = Invoke-RestMethod -Uri http://localhost:8082/ticket-admin/api/login -Method Post `
    -ContentType 'application/x-www-form-urlencoded' `
    -Body @{username='checker01'; password=$checkerPlain} -SessionVariable ticketSession
# 应核对 authenticated=true、roles含CHECKER、permissions含checkin:verify。
# 换成实际已支付票券；会产生真实核销记录。
$ticketBody = @{ticketCode='<真实已支付票券>'; showtimeId=9} | ConvertTo-Json
Invoke-RestMethod -Uri http://localhost:8082/ticket-admin/api/checkin -Method Post `
    -ContentType 'application/json' -Body $ticketBody -WebSession $ticketSession
$checkerPlain = $null
$checkerSecret = $null
```

此处是人工验收步骤，不能把示例当成已运行的证据。检票端业务失败可能仍是 HTTP200，必须检查 JSON status：SUCCESS、ALREADY_CHECKED_IN、ORDER_NOT_PAID 等，不能只看网络成功状态。

## 路由、端口和日志的实际组合

| 请求 | 目标 | 说明 |
| --- | --- | --- |
| /api/auth/** | auth-service:8081 | 本版提供 |
| 电影/场次和订单接口 | 对应排期/订单服务 | 引入 cinema-security:1.2.0，在实际服务层查真实 owner |
| /ticket-admin/api/** | checkin-service:8082 | Shiro 会话；不要转进认证服务 |
| /internal/search/orders | 检票服务集群内部 | 不通过公网入口暴露；成员五源码当前 anon，必须做网络限制 |
| /actuator/prometheus | 检票服务:18082 | 仅监控网络，不能公网开放 |

成员五当前源码已经自带 `edu.cinema.observability.TraceFilter`、cinema-logback.xml，并由 CinemaCheckinConfig 注册 filter。**保持其自带实现时不要再加入 cinema-observability JAR**，否则同名类/重复日志配置可能冲突。未来若统一改用公共日志模块，成员五应一起删除本地同名类、重复 filter 注册与重复资源，再单独引入 cinema-observability:1.2.0。两种方式选一种，本版没有擅自修改她的原交付。

## 仍需全组处理，不能认为已经完成

1. **用户历史搜索未实现数据归属过滤。** 成员五 `SearchQuery` 只有 keyword/showtimeId/checkedIn/from/size，`SearchService` 没有 userId 过滤，`InternalSearchController` 直接调用它。成员二原安全规则只是允许 USER/ADMIN 请求主业务 `/api/search/orders`，并不自动实现接口或数据过滤。因此本版不在认证服务中加一个直接透传给 USER 的转发。需要成员四/五与主业务集成人先统一索引中的所有者字段，再由服务端用可信 CurrentUser.id() 强制过滤；未实现前不要向普通用户开放全量历史。管理员是否增加代理也应明确授权与网络边界。
2. **outbox/ticket 统一由成员四与五对齐。** 本版只管理 cinema_user，不重复建立 ticket/outbox 表。成员四须在支付事务生成票券，并确认 ticket.checked_in 路由键、outbox字段及发布器职责。
3. **真实两服务 Shiro 登录和核销还待共享 MySQL 环境。** 新兼容测试使用成员五原始账号 provider 和 H2，证明表字段、ID、BCrypt、角色权限可配合；不等于跑过完整 Shiro FilterChain、真实 MySQL、ES、RabbitMQ 或前端会话。
4. **收到的成员五 Word 有部分旧说明。** Word称未提供JAR/报告，但包内实际有 bin JAR 与 evidence；以实际文件为准，并区分成员五提供的证据与本次亲自验证的证据，不代她重写验收结论。

## 交接验收清单

- 认证与检票指向同一真实数据库，checker01 的 ID 和角色一致；BCrypt cost=12。
- 用 CHECKER/ADMIN 能获得检票权限，USER 不具有 checkin:verify；禁用账号不能登录。
- JWT 访问主业务成功；相同 JWT 不能代替 Shiro 会话执行检票。
- 带同一 Shiro cookie 首次核销成功、重复核销被拒绝；核对实际表唯一记录与 outbox。
- 请求 traceId 可关联；日志不包含密码/完整 token；没有重复 filter。
- /internal/** 与18082管理端口只在授权网络可达；用户搜索具备强制数据过滤后再开放。

新版实际测试结果以 evidence/TEST-REPORT.html、http-smoke.json、checker-bootstrap-smoke.json 为准。兼容测试引用的成员五三个源码及 SHA256 见 evidence/member5-source-snapshot.json，只存在 test 源码，不打入正式认证 JAR。
