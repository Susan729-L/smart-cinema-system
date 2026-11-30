# 成员三对齐与最终整合指南（1.2.0）

整理日期：2026-11-30。以收到的成员三源码、README、docs/integration-contract.md、完整技术交接文档以及可选安全兼容测试为依据。根目录“3其他组员_使用与统一集成说明.txt”实际内容仍是旧版成员二说明，不能当成成员三的真实新协议。

## 这次处理的三个实际阻塞

成员三原来的 Member2ActualCompatibilityTest 通过“断言请求被拦截”记录旧组件局限，旧报告的 PASS 并不表示集成成功。本版用真实应用重新验收修正结果：

1. **公开 GET 清单补齐**：/api/cinemas、/api/halls、/api/halls/{id}/seats、/api/showtimes/{id}。仅补明确只读路径，不公开写入或任意 /api/**。不存在场次返回业务404是正常结果；物理座位布局不等于实时占用。
2. **CORS 排期头补齐**：允许 X-Operation-Id、If-Match 请求头；浏览器可读取 X-Operation-Id、X-Schedule-Instance、X-Trace-Id。前端必须保存操作ID和版本，202不代表退款完成。
3. **内部服务身份独立处理**：新增 InternalServiceAccess 接口及仅匹配 /internal、/internal/** 的独立安全链，不再把内部 opaque Bearer 凭据按用户 JWT 解析。没有可信桥接 bean 时全部拒绝，不全局 permitAll。

成员三的 InternalAccessFilter 原实现保留：它在 Spring Security 之前验证随机凭据、调用方和方法/路径权限。新增 Member2InternalServiceAccess 桥只检查前置 filter 设置的实际 Caller 枚举属性，只接受 ORDERS/CHECKIN/COORDINATOR。HTTP header 不能伪造 servlet request attribute；不根据客户端自报角色授权。LEGACY、ISOLATED_DEMO 在这套整合桥中不被接受。

JWT(USER/ADMIN) 仍不能调内部任务，内部凭据也不能进入 /api/admin/**。没有降低成员三自己的scope检查，不接管她的订单生命周期、补偿或数据库事务逻辑。

## 文件组织和原交付保护

member2 是本人的正式1.2.0源码；integration/member3-overlay 仅放两份需要加入/替换到成员三的可审查文件：新增桥接类、更新后的真实兼容测试。scripts/prepare-member3-integration.py 会在新目录复制成员三原包，升级可选 profile 的 cinema-security 版本，再应用这两份文件；拒绝覆盖已有目标目录，不改原包。

最终组合目录中的 member3-compatible 是已应用上述改动的源码副本，便于集成人直接构建；仍保留成员三自己的 Maven 父工程与 Boot 版本，不强行合成单一父POM。来源和变更哈希在 evidence/member3-overlay-provenance.json。原始收到的目录及其ZIP保持不动。

## 给成员六的构建步骤

```powershell
# 最终组合目录下：先安装成员二公共组件
mvn -f member2/pom.xml clean install
# 再构建成员三的显式兼容profile
mvn -f member3-compatible/pom.xml -Pmember2-compat clean verify
```

若只有成员二包与原成员三源码，没有组合副本：

```powershell
python member2/scripts/prepare-member3-integration.py --source <原成员三member3目录> --output <不存在的新整合目录>
mvn -f member2/pom.xml clean install
mvn -f <新整合目录>/pom.xml -Pmember2-compat clean verify
```

Maven的 -Pmember2-compat 和运行时 --spring.profiles.active=member2-compat 都需要。只设置 Spring profile 不会把依赖装进去；原成员三启动守卫会检查。默认独立构建仍不依赖成员二；正式接入选择上述显式兼容构建。

## 版本、端口、数据库变量不要混淆

- 成员二认证服务保留 Java17/Boot3.3.5，公共模块版本1.2.0。成员三原工程保留 Boot3.2.9、Cloud2023.0.3、Alibaba2023.0.3.4。两边分服务运行。本次专门执行她的Boot3.2.9实际兼容测试；结论只适用于收到的组合，不笼统承诺所有Boot3版本兼容。
- **端口冲突**：原认证与原排期默认都8081；独立检票默认8082。建议最终认证8081、排期8083、检票8082/管理18082。给认证设 SERVER_PORT=8081，给排期设 SCHEDULE_PORT=8083；不要在所有容器里复制一个全局SERVER_PORT。内部容器端口如保留原值则通过Service/代理分别指向它们，也可行。
- **数据库用户名变量不同**：成员二/五用 DB_USERNAME，成员三用 DB_USER。共享部署时在各服务配置正确名字，不能以为所有人都读DB_USERNAME。
- 成员三排期可能用 cinema_schedule 库，成员二/五用户表用 cinema 库。需要共享同一库的是成员二/五的 cinema_user；不要为了统一而随便将排期数据库覆盖。成员四/三若采用跨库同主库锁协议，须按她的契约另行实现。
- JWT_SECRET、JWT_ISSUER、JWT_AUDIENCE、允许来源在认证/排期等主业务验签端一致。排期 profile 默认issuer=cinema-auth/audience=cinema-main-api。

## 运行示例（真实环境由集成人填入私有值）

认证继续按 MEMBER5-ALIGNMENT.md 初始化共享CHECKER账号。本次保留该能力与检票Shiro独立边界。

排期在已经完成可选兼容构建后，配置自己的MySQL连接和Nacos，再运行：

```powershell
$env:SCHEDULE_PORT='8083'
$env:DB_URL='<排期MySQL连接>'
$env:DB_USER='<排期数据库用户>'
$env:DB_PASSWORD='<数据库密码>'
$env:JWT_SECRET='<与认证服务相同的随机密钥>'
$env:JWT_ISSUER='cinema-auth'
$env:JWT_AUDIENCE='cinema-main-api'
$env:CINEMA_ADMIN_DEVELOPMENT_ENABLED='false'
$env:SCHEDULE_ORDER_BEARER_TOKEN='<独立随机值A，至少32字符>'
$env:SCHEDULE_CHECKIN_BEARER_TOKEN='<独立随机值B，至少32字符>'
$env:SCHEDULE_COORDINATOR_BEARER_TOKEN='<独立随机值C，至少32字符>'
$env:SCHEDULE_SERVICE_BEARER_TOKEN=''
$env:SCHEDULE_ALLOW_LEGACY_WITH_SCOPED='false'
java -jar member3-compatible/cinema-schedule-service/target/cinema-schedule-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=member2-compat
```

不要使用示例尖括号字样作为真实密钥。A/B/C分别且仅分发给订单、检票、协调调用方；不能用JWT_SECRET或用户token代替。成员三内部filter的权限为：订单只读内部场次及物理座位；检票只读内部场次；协调器只查pending、操作进度和POST retry。协调器实际发送哪个配置变量，需按她的客户端配置设置，与接收端相应值匹配；不要把三把钥匙全部给前端。

## 路由与错误格式

前端 /api/auth/** → 认证；/api/movies、/api/cinemas、/api/halls、/api/showtimes 及相应 /api/admin/** → 排期；订单路径 → 成员四；/ticket-admin/api/** → 成员五。/internal/**不设公共代理，Nginx与集群网络继续隔离。

成员二安全拒绝体的code是字符串（UNAUTHORIZED/FORBIDDEN），成员三业务和内部filter的code是数字（401/409等）。本次保留原协议，不伪称已经统一；前端先按HTTP status分支，再读取message/traceId，不能假设所有code都是同一类型。需要全组规范化时双方一起修改和回归。

成员三的 RequestCorrelationFilter 已能识别成员二早先设置的trace上下文，兼容模式由成员二filter拥有并清理；保留这个fallback即可。成员五依然是本地同名日志副本，按上一轮说明避免重复引入JAR。本次没有更改成员五原源码。

## 怎样验证，以及哪些还没验证

本轮最终实际结果：成员二JUnit35项通过、3项真实订单跳过；成员三全部三个模块73项通过（其中8项为更新后的真实安全兼容测试）；独立认证HTTP18项、初始化7项、两个真实JAR跨服务HTTP22项通过，最终失败0。构建与HTTP均已亲自执行，证据中记录本轮环境与时间。

本地成员二JUnit、成员五原始provider兼容、认证HTTP与初始化检查继续执行；成员三整合副本执行 -Pmember2-compat clean verify，新增的8项实际兼容测试覆盖公开路径、CORS、ADMIN、三种服务scope、反向越权和trace。数量与结果以evidence当前文件为准。

scripts/member3-http-smoke.py 会同时启动真实认证JAR和实际成员三排期JAR，使用认证签发的真实JWT跨服务访问，使用三种随机服务凭据校验内部路径。测试采用H2、关闭Nacos注册，没有伪装MySQL或治理平台已联调。场次不存在返回404时只证明到达真实业务校验，不证明可售流程已完成。

仍需全组验证：真实MySQL、Nacos实例发现、Sentinel限流和Dashboard、ZooKeeper选主、真实订单初始化/冻结/退款/补偿，前端及独立Shiro核销。成员五的用户历史搜索owner过滤未解决，成员四真实订单模块仍未收到，原外部订单测试保留跳过。
