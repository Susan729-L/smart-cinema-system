# 2026-12-04 本地整合与展示交付

## 代码来源与PR #6

本地目录为 smart-cinema-local-run，分支 test/member6-local-20261204。基于成员6的2053e15，已在本地合入PR #6头9fae2cb及成员4的5527824，随后完成本次修复。远端PR #6仍未合并：本包包含其修复，直接使用远端main或成员6旧分支则不自动包含。本轮没有push、提交PR或上传压缩包。

保留原Java17、Spring Boot/Cloud/Alibaba及JdbcTemplate基线。成员5原Boot3.3.5未替换。原个人工程、历史证据、旧Compose项目和数据卷均保留。本包不是生产发布，不声称完成生产容量或全局集群限流验收。

## 修复与界面

- PR6中的公众座位可售条件、退款票作废、共享主库退款/核销互斥、检票前30分钟至后15分钟限制已纳入。
- 成员4最新超时重试回退曾可能提前取消未到期订单。兜底路径改为复核权威到期时间，未到期重新排队，REFUNDED按终态处理。
- 退款事务新增OrderRefunded outbox事件；订单事件携带业务状态和stateVersion。检票搜索消费端用ES原子脚本按业务状态等级合并，允许旧文档迁移，防止迟到支付事件把REFUNDED覆盖为PAID；并发冲突重试。真实MQ和ES已验证，不借用ES内部_version冒充业务版本。
- 已退款票明确返回TICKET_VOIDED。前端保留退款历史并隐藏有效票码动作；公共排期不再可售时仍能查看订单。
- 新增ADMIN专用GET /api/admin/statistics?days=7（1..31）。订单按创建时间，收款、退款、核销各按事件日期；净额为收款减退款，跨期可为负。全部金额为模拟金额。Nginx精确转发该路径，保留现有认证边界。
- 运营看板读真实MySQL统计，新增排期取消和操作进度页；修复无权限提示，正式接口失败不静默退回假数据。
- 首页改为米白、墨绿和金色，电影卡片/搜索分类及购票页面统一；手机与桌面布局均已观察。12部真实影片海报存于本地，含来源与SHA256，不依赖运行时外链。不将海报声明为商用免版权素材。
- 应用容器非root账户创建可写home，避免Sentinel/Nacos客户端日志目录错误；增加可登录Sentinel Dashboard，随机密码，所有可访问入口默认仅绑定127.0.0.1。
- 展示包自带编译JAR/H5；首次启动随机生成凭据，12部电影、36个真实初始化场次，三组时间段。重启不清库，new-session新增当前时间排期并复用电影。PS5.1显式UTF-8解码和展开JSON数组，修复中文片名重复/未新增排期问题。

## 实测结果

时间：2026-12-04，Windows x64，Windows PowerShell5.1和PowerShell7、Java17.0.20、Maven3.9.11、Node24.21.0、Docker Desktop Linux容器。Docker分配上限8GB。以交付运行文件从无.env、无.local的新目录启动，项目cinema-showcase使用新数据卷。旧source试运行项目停止但保留数据，避免内存和端口冲突。

| 检查 | 实际结果 | 证据（同目录evidence/showcase-20261204） |
|---|---|---|
| 成员2 Maven clean verify | 43通过、3原有外部用例跳过 | member2-showcase-verify.txt / maven-test-summary.json |
| 成员3 Maven clean verify | 76通过 | member3-showcase-verify.txt |
| 成员4 Maven clean verify | 31通过 | member4-showcase-verify.txt |
| 成员5 Maven clean verify | 32通过、1原有外部用例跳过 | member5-showcase-verify.txt |
| 前端npm test / build:h5 | 5通过 / 构建成功 | frontend-contract-tests.txt / frontend-redesign-build.txt |
| 全新包真实接口/中间件 | 41/41通过 | bundle-live-results.json / services-health.json |
| PS5.1普通重启 | orders5/tickets3/movies13/showtimes37全部不变 | bundle-restart-proof.json |
| PS5.1修复后的NewSession | 电影25、订单5、票券3均不变，场次73→109（+36） | bundle-new-session-proof.json |

合计后端182通过、4跳过，无失败；前端5通过。跳过的4项来自原有需额外外部环境的ExternalBusinessTest，不计作通过，名称列于JSON。真实集成41项另行计数，不用于伪装这些跳过项已运行。无删测试、降断言。

真实MySQL/Redis/RabbitMQ/ES/Nacos/Sentinel/ZooKeeper/Prometheus等14服务健康。41项覆盖随机账号登录、匿名401、越权403、非法范围400；本地12海报；真实初始化与稳定座位ID；下单幂等、支付出票、核销及重复拒绝；取消待支付订单；退款、票作废、重复退款无额外效果；有核销订单转MANUAL_REVIEW；过早核销拒绝；真实统计；OrderRefunded经outbox→RabbitMQ→ES与迟到支付不覆盖退款；Nacos注册和Prometheus采集；Sentinel登录及30次并发中200=5、429=25。支付/退款是模拟业务，数据库、队列、索引与认证均真实执行。本轮没有重做生产故障接管/容量验收，原治理证据仍在历史目录。

浏览器实际观察：新版首页12海报、真实电影场次页；原试运行环境完成注册→选座→下单→模拟支付出票；退款详情保留历史且隐藏有效票操作；管理员真实看板四张图渲染。桌面1280视口六列且无横向溢出，移动视口已检查，最终恢复默认视口并停在首页。当前展示包账户与原试用账户隔离，不使用旧JWT。

## 命令与复现

根仓库没有统一父POM，逐模块运行（本机使用共享Maven缓存和既有工具，未创建新环境）：

```powershell
# JAVA_HOME为JDK17；mvn为Maven3.9.11
mvn -f backend/member2/pom.xml clean install
mvn -f backend/member2/pom.xml clean verify
mvn -f backend/member3/pom.xml clean verify
mvn -f backend/member4/order-service/pom.xml clean verify
mvn -f backend/member5/pom.xml clean verify
cd frontend
npm test
npm run build:h5
# 实际集成JAR另用既有安全/中间件profile打包，-DskipTests仅用于已验收后的打包步骤：
mvn -f backend/member4/order-service/pom.xml -Pmember2,middleware -DskipTests package
```

源码常规构建流程见根README与deploy/README；交付包直接运行start-demo.bat，无需本地Java/Maven/Node。Windows5.1实测命令：`powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\start-demo.ps1 -NoOpen`；新一轮加`-NewSession`。启动脚本自动执行docker compose up -d --build --wait，服务全部健康后才初始化。

41项复测脚本为source/tools/verify-showcase.py（Python标准库）。仅针对**新数据卷、恰好36个初始场次**且尚无测试订单的隔离包运行：`python source/tools/verify-showcase.py --runtime-root . --output 本机验收输出`。先把docker加入PATH；脚本读取本机.env，不打印凭据，会创建真实本地测试订单/模拟退款并归档测试影片，不要对已有展示数据库盲目重复运行。证据JSON是本轮原始结果，不用新结果覆盖历史文件。

## 失败与修复保留

1. 统计SQL的DAY别名被H2解释为区间类型，改为report_date，完整clean verify后通过。见member4-statistics-alias-failure.txt。
2. 集成测试客户端函数http遮蔽http.cookiejar导入，前8项后中断；改为直接导入CookieJar，随后41项全部执行。见bundle-test-client-name-failure.txt。
3. PowerShell5.1中文JSON响应按旧代码页解码，第一次NewSession多建12电影；更换解码后又暴露数组未展开导致0场次。已显式UTF-8读取及逐项输出。测试重复电影通过unlist归档（12条），其36场次正常取消，未物理删除任何记录；最终修复实测仅新增36场次、影片/订单/票券不变。失败记录见bundle-winps51-encoding-failure.json、bundle-new-session-fixed.txt；最终成功见bundle-new-session-utf8-array-fixed.txt。交付包不携带这些测试数据库，收件人首次启动仍是12电影36场次。

## 数据与交付边界

新安装依次使用本包database目录的建表及既有增量迁移；此次不新增破坏性数据库结构。已存在数据库不能靠重启镜像自动升级，应先备份并按source/docs既有迁移文档复核执行。展示包默认独立卷，不接管其他工程数据库。退款、核销事务互斥依赖当前**共享MySQL主库**，独立库部署需冻结/补偿协议，不能宣称已验证。

源码在source，运行JAR在services、H5在web。本包不含.env、.local、真实密码/token、target、node_modules、.git、工具缓存或数据库备份。首次运行后生成的.env和.local只留收件人机器，不再转发。本包未附Docker镜像，第一次需联网；不是双击即可脱离Docker运行的独立exe。默认仅本机展示，如需局域网公开访问，应另行确定绑定与认证配置。

远端后续仍需组内审核合并PR6和本轮本地改动；订单服务事件新增stateVersion及OrderRefunded、统计接口口径、检票错误TICKET_VOIDED需向对应成员交接。正式退款渠道、独立数据库一致性、生产安全认证/部署均不在本地模拟展示承诺内。
