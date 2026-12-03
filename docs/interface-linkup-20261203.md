# 接口衔接修复交接（2026-12-03）

基于成员6集成分支 `9322b35`，修复分支 `fix/member3-interface-linkup`。仅提交可复核增量，交由成员4、5、6复核；不直接合并main。原个人交付包与历史证据不改动。

## 可售座位查询

- 网关继续将 `GET /api/showtimes/{id}/seats` 交给订单服务；订单服务先调用排期 `GET /api/showtimes/{id}` 的公众可售门，不再读取历史详情后直接展示座位。
- 排期统一要求：电影ACTIVE、场次SCHEDULED、saleStatus OPEN、初始化版本与当前版本一致、正式模式初始化、未到停售时间。其失败404保持404；协调冲突409；下游故障503。独立Mock允许条件仍受原显式配置控制。
- 查询订单占用时，若副本缺少物理座位行，补查主库；主库仍不完整返回409 `SEATS_NOT_INITIALIZED`。不能把缺失记录推定为AVAILABLE。展示查询允许副本延迟，实际下单仍由主库条件更新裁决。
- 两个公众入口统一增加/保留 `seatId`、`showtimeSeatId`、`seatCode`、`seatNo`、`row`、`number`、`status`。seatId是物理座位主键；showtimeSeatId是订单占用表真实主键，不能混用。

示例（标识仅作说明）：

```json
[{"seatId":101,"showtimeSeatId":78,"seatCode":"1-1","seatNo":"1-1","row":1,"number":1,"status":"SOLD"}]
```

排期HTTP适配器新增调用 `GET /internal/orders/showtimes/{id}/seats`，使用 `ORDER_SERVICE_BEARER_TOKEN`。订单通过自己的过滤器及成员2内部身份桥验证。用户JWT不能调用；无效内部凭据对浏览器映射503，不能误导为用户需重新登录。真实ID缺失、重复ID、非法状态返回502。

订单读取公众详情时不携带opaque内部令牌；读取 `/internal/halls/{id}/seats` 和历史详情仍携带 `SCHEDULE_ORDER_BEARER_TOKEN`。请求逐次传递traceId。

## 取消、退款与核销

原问题：订单退款留痕后仍PAID，并物理删除未核销票券，排期因此无法结束取消。现流程在订单主库同一事务中完成：

1. 冻结销售门，锁订单当前行；取消PENDING。
2. 已核销PAID进入MANUAL_REVIEW，不退款、不作废；排期保留CANCELLING。
3. 未核销PAID条件迁移为REFUNDED，写refunded_at；票券逻辑作废为VOIDED，保留原票券码与记录；释放该订单SOLD座位并记录全额模拟退款。
4. 票券或座位不一致时回滚，禁止成功回执；待支付/已支付剩余数量以加锁当前读计算。
5. 相同operationId重放原回执；不同operationId遇到已退款订单也不重复退款。MANUAL_REVIEW回执不擅自重做，先由组员确认异常处理。

这仍是课程模拟退款，没有支付平台转账。已有旧退款记录、已被旧代码删除的票券必须人工核对，本次迁移不推断补造。

检票资格在原Shiro会话授权后校验：票券VALID、订单PAID、关联场次一致、场次SCHEDULED且未结束。无需saleStatus仍为OPEN，因为停售后已购票仍可核销。

经用户确认，启用开场前30分钟至开场后15分钟，两个边界均包含；超前/超后分别为 `CHECKIN_TOO_EARLY` / `CHECKIN_TOO_LATE`。可配置 `CHECKIN_WINDOW_ENABLED`、`CHECKIN_BEFORE_MINUTES`、`CHECKIN_AFTER_MINUTES`。时间取Asia/Shanghai。排期、订单、检票容器统一TZ，避免JVM默认UTC与JDBC serverTimezone=Asia/Shanghai混用造成DATETIME偏移8小时。

共享主库方案：检票的JdbcTemplate与JPA使用同一个DataSource和事务，按场次→订单→票券加锁，持有到核销、流水、outbox提交。退款先锁订单再用加锁当前读判断核销状态，避免MySQL REPEATABLE READ旧快照误判。销售冻结门与创建/支付使用同一行锁。检票前数据库校验不可用返回503，不放行。

`CHECKIN_SHARED_SCHEDULE_ENABLED=true`为正式集成默认；`CHECKIN_SCHEDULE_SCHEMA=cinema_schedule`。独立H2 dev显式关闭跨库场次检查，仅用于孤立演示；不能据此通过集成验收。若未来改为不同MySQL服务器，必须重新实现冻结/核销持久化协议，当前行锁方案不适用。

保留检票原响应语义：业务拒绝仍HTTP200，必须判断body.status；仅SUCCESS表示成功。数据库不可用503；Shiro未认证/无权限401/403（原重定向行为仍按成员5会话配置）。主业务JWT与Shiro JSESSIONID不混用。

## 网关和部署

新增明确的 `/api/admin/operations` 路由，进度查询与retry均交给排期，仍由成员2验证ADMIN；不开放任意internal接口。端口沿用成员6：认证8081、检票8082/18082、排期8083、订单8084、协调8085，统一入口8080。

新增迁移 `backend/member4/order-service/sql/migrations/V2__refund_ticket_history.sql`；不修改已发布的原建表与排期V3/V4。新卷Compose初始化在原表后执行；旧卷不会自动升级，必须备份、停写后人工执行。

迁移步骤：

1. 停止订单/检票/协调写入，备份cinema库并记录校验和；复核PAID、refund_record及缺失票券，旧不一致需人工处理。
2. 使用有DDL权限的账户对cinema执行新V2；脚本按information_schema判断字段和约束，支持停写条件下重复运行，DDL自动提交，不能依赖事务回滚。
3. 复核orders新增refunded_at、status约束允许REFUNDED；ticket新增status默认VALID且约束VALID/VOIDED；核对历史行数、ID未变化。
4. 同步部署订单和检票新代码。回滚优先回滚应用前向修复，不删除REFUNDED/VOIDED历史；回旧版本可能无法读取REFUNDED，不能直接删列/降约束。

本次仅对新建验收库执行迁移与重复运行，未对用户旧库升级。

## 验证与可复现命令

详细实际结果见同目录 `evidence/interface-linkup-20261203/` 和后续验收结果小节。原始失败及修复记录单独保留。

```powershell
mvn -B -f backend/member2/pom.xml -DskipTests install
mvn -B -f backend/member3/pom.xml -Pmember2-compat clean verify
mvn -B -f backend/member4/order-service/pom.xml clean verify
mvn -B -f backend/member5/pom.xml clean verify
mvn -B -f backend/member4/order-service/pom.xml -Pmember2,middleware -DskipTests package
# deploy/.env由本机生成，不入库。测试项目使用全新卷，仅绑定回环端口。
docker compose --env-file deploy/.env -f deploy/compose.yaml -f deploy/compose.interface-check.yaml -p cinema-interface-20261203 up -d --no-build mysql redis rabbitmq auth-service schedule-service order-service checkin-service nginx
```

`compose.interface-check.yaml`只是本地JAR接口验收配置；使用真实MySQL/Redis/RabbitMQ/认证/检票/Nginx。未启动ES、Nacos、ZooKeeper，不能据此声称搜索、注册发现、领导者故障转移、全系统或生产容量验收。占用副本地址本次与主库相同，实际复制延迟仅由回归测试模拟，不是MySQL主从验收。

## 组员复核事项

- 成员4：确认REFUNDED、refunded_at与模拟退款明细对齐；后续真实支付接入须提供支付渠道幂等与事务补偿，不能沿用本地数据库模拟转账的假设。
- 成员5：复核共享主库权限、实体新增status、时间窗和拒绝码；ES历史检索仍不能作为核销资格事实源。
- 成员1：兼容两个座位ID，区分HTTP200的业务拒绝及取消202；操作进度改走已补齐路由。
- 成员6：复核增量迁移并备份旧库，统一合并和部署；本轮不自动合并main。后续补齐包含ES等中间件的全链路验收。

## 实际验收结果

环境：Windows PowerShell、Java 17.0.20.1+1、Maven 3.9.11、Docker Linux容器。修复工作树smart-cinema-linkup。Maven使用原共享缓存，无依赖版本升级。

| 范围 | 用例总数 | 通过 | 失败/错误 | 跳过 |
|---|---:|---:|---:|---:|
| 成员3（含真实1.2.0安全兼容） | 76 | 76 | 0 | 0 |
| 成员4（原local测试+新增接口/退款回归） | 27 | 27 | 0 | 0 |
| 成员5（含主库资格与H2旧数据兼容） | 29 | 28 | 0 | 1 |

合计131项通过，1项原有ExternalBusinessTest跳过；未删除或放宽原断言。成员2本轮用于install依赖，未把skipTests构建记为测试通过。成员4原local测试不带成员2安全运行配置；默认clean verify通过后，单独构建member2,middleware包并通过真实JWT HTTP验收。不是把skipTests当兼容测试。

真实HTTP脚本命令（只允许对指定隔离项目建立/修改测试数据）：

```powershell
python scripts/check-interface-linkup.py --fixture-environment
```

35项通过，证据 `docs/evidence/interface-linkup-20261203/http-results-20261203-174844.json`。包括双入口ID/可售规则、内部身份、缺失初始化409、普通用户拒绝、操作进度/retry、待支付取消、全额模拟退款、票券保留、重复操作、30/15分钟时间窗、三种不可核销场次状态、重复核销、流水及outbox、人工复核和5轮真实共享主库并发请求。另保留较早33项通过记录 `http-results.json`。

5轮并发观察均为检票先成功，取消进入202人工复核，最终PAID/VALID/checked_in=1/退款0。另有先退款后核销拒绝的顺序用例。有限轮次用于回归，不宣称穷尽所有交错、跨独立数据库一致性或生产容量。

新验收库备份后重复执行V2两次，订单/票券/退款行数及ID总和未变化。备份SQL含账号等敏感数据，仅在本机 `_local_tools/linkup-private`，不进入Git；公开的 `migration-results.json`只含校验和及计数。没有修改用户旧库、旧卷、原个人交付包或历史证据。

8个接口验收容器健康，Nginx `nginx -t`通过，Compose配置解析通过；快照见health-snapshot.json。ES、Nacos、ZooKeeper未纳入本次隔离测试，不对这些功能重复验收。

### 保留的失败与修复

- 首次契约测试抓到RestClient默认Authorization头在公众请求中仍被补入；改为仅内部请求显式带令牌，保留严格断言。
- 首次误用member2构建profile运行仅local身份桩的旧Web测试，缺少真实安全配置导致失败。改回原测试运行环境，并以真实JWT独立HTTP验证集成，不降低认证要求。
- `http-first-run-dto-mismatch.json`：两个入口seatCode别名不齐；补齐Models兼容别名后通过。
- `http-second-run-timezone-mismatch.json`：排期UTC/JDBC上海时区导致8小时偏移，已核销取消测试返回409；统一容器TZ后通过。失败批次创建的数据保留在新验收卷，未清空。
- 最后补充Hibernate列默认值，避免原dev H2种子INSERT省略status时启动失败；新增测试验证兼容，不改老演示凭据。

### 后续范围边界

本轮完成阻塞接口修复。搜索索引对新REFUNDED状态的事件同步与前端“已模拟退款”文案，仍需成员1/4/5共同确认；ES不能参与检票资格判断，当前主库校验已生效。不得将本轮结果解释为退款后的ES历史展示全链路验收。

完整修改文件清单见 [change-files.txt](evidence/interface-linkup-20261203/change-files.txt)。验收覆盖文件固定28080入口及28081/28082/28083/28084回环探针端口，并单独指定对应CORS来源；不占用原8080系列环境。

最后一次载入最终检票JAR后复测仍为35/35，独立证据：`docs/evidence/interface-linkup-20261203/http-results-20261203-175410.json`。

最终增加两项错误映射回归：未知场次在独立桩仍为404，物理座位下游身份/网络错误为503。原129项通过快照另存maven-results-before-error-mapping.json，最终计数见maven-results.json。

错误映射修复后的最终HTTP复测35/35：`docs/evidence/interface-linkup-20261203/http-results-20261203-175816.json`。Kubernetes或手工JAR部署须同样统一JVM和数据库上海时区，当前Compose修复不代表Kubernetes环境已复测，交成员6统一检查。
