> 2026-11-30小组副本说明：本文保留2026-11-29个人交付历史。当前已使用成员2公共组件1.2.0修复原公开GET/CORS/内部身份阻塞，见[当前接入说明](member3/小组接入说明-20261130.md)及本轮测试JSON；历史1.0.0阻塞不是当前结论，真实订单和最终全链路仍待对应成员。

> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 小组内部接口契约 v1（第三轮暂定版）

2026-11-29兼容补充：内部scope为订单读场次/物理座位、检票只读场次、协调器查进度及retry；新增三个SCHEDULE_*_BEARER_TOKEN与旧共享凭据迁移开关，用户/ADMIN JWT不能执行内部任务。SeatStatus增加稳定物理seatId及可空订单showtimeSeatId/row/number，真实占用仍未接入。未知operationId404、非法400，已受理取消可越过开场时间继续原操作。成员5的12字段快照和候选检票窗、真实成员2安全链阻塞及事务锁序详见[完整交接](member3/成员3_完整技术与交接文档.md)。实际组件固定规则尚不支持内部身份共存，未宣称正式集成完成。

排期服务名 `cinema-schedule-service`；订单服务名暂定 `cinema-order-service`，由全组统一后配置替换。本文是代码已支持的对接规范，不代表代光金的正式订单模块已经实现。HTTP Mock 只证明接口和流程可运行。

## 基础约定

JSON 字段 camelCase；ID 为正 BIGINT/Java long；金额为十进制元，最多8位整数2位小数；日期时间为 ISO LocalDateTime（例如 `2026-12-20T10:00:00`），统一 Asia/Shanghai。正式调用通过 Nacos 服务名发现，HTTP 客户端连接/读取超时为3/5秒。

排期对外操作根 operationId 为8–64位字母、数字、`_`、`-`，推荐 UUID。排期传给订单的阶段 ID 是 `根ID-场次ID-action`，最长128位；不同action不能共用同一阶段ID。订单必须保存请求摘要、版本与结果，在业务事务内持久化幂等。同ID不同请求/目标/版本返回409，不得再次退款。

管理接口仍由卢钰钰的 Security 模块接管。当前只有明确隔离开发模式能访问管理接口。内部接口支持 `Authorization: Bearer <token>` 配置占位：排期读取 `SCHEDULE_SERVICE_BEARER_TOKEN`，订单调用端读取 `ORDER_SERVICE_BEARER_TOKEN`；无内部token时只允许显式开发模式。不实现账号登录、签发或正式RBAC。Mock token同名但只用于模拟。

## 排期提供的内部查询

| 方法/路径 | 请求 | 成功响应 |
| --- | --- | --- |
| GET `/internal/showtimes/{id}` | 正数ID，可选配置的Bearer | 完整场次快照，所有状态均可查 |
| GET `/internal/halls/{id}/seats` | 影厅ID | 已启用的物理座位数组 |
| GET `/internal/operations/{operationId}` | 根ID | 操作进度、目标场次状态、阶段回执 |
| GET `/internal/cancellations/pending` | 服务身份 | 最多100个超过重试年龄的待取消根ID |
| POST `/internal/operations/{operationId}/retry` | 根ID，无请求体 | 对同一取消/下架操作幂等重试，返回最新进度 |

场次示例（管理员详情字段相同，公众只筛选可售记录）：

```json
{"id":77,"movieId":1,"cinemaId":1,"hallId":2,"startTime":"2026-12-20T10:00:00","endTime":"2026-12-20T12:00:00","price":35.00,"status":"SCHEDULED","createdAt":"2026-11-28T14:00:00","saleStatus":"NOT_OPEN","version":0,"initializationMode":"NONE","initializedVersion":-1,"saleCutoff":"2026-12-20T09:55:00","operationId":null}
```

物理座位兼容字段示例：

```json
[{"seatId":1203,"seatCode":"2-3","seatNo":"2-3","row":2,"number":3}]
```

旧接口原本使用 seatNo 字符串；本轮同时补充 seatCode 别名和稳定 seatId，保留 row/number。数据库 `seat_no` 是列序号整数；DTO seatNo/seatCode 是展示编码，不能把它们当全局唯一键。showtime_seat及占用由订单模块维护，排期不提供“全座可用”的假占用状态；原占用预留接口仍501。

## 订单提供的动作与进度

| 方法/路径 | 业务含义 | 成功条件 |
| --- | --- | --- |
| POST `/internal/orders/showtimes/{id}/initialize` | 按稳定seatId初始化场次座位；不得重置已有订单占用 | 实际初始化座位数匹配请求，版本匹配 |
| POST `/internal/orders/showtimes/{id}/freeze` | 持久冻结销售，协调进行中的创建事务，返回待支付/已支付数量 | 冻结已生效，后续订单创建不能绕过 |
| POST `/internal/orders/showtimes/{id}/cancel` | 取消待支付订单、释放座位；已支付未核销全额模拟退款并作废券 | 所有可处理订单完成，剩余待支付/已支付为0，无异常 |
| POST `/internal/orders/showtimes/{id}/unfreeze` | 初始化/修改完成且验证版本后恢复销售准入 | 版本与座位初始化有效；仍须校验停售时间 |
| GET `/internal/orders/operations/{stageOperationId}` | 查询阶段回执，用于请求超时或本地提交失败恢复 | 已知操作返回原结果；未执行/未完成的Mock返回404 |
| POST `/internal/orders/reconcile` | 原有后台对账接口，保留原请求/响应 | 由订单模块事务修复并幂等去重 |

前四个动作统一请求 DTO `OrderContracts.Command`：

```json
{"operationId":"550e8400-e29b-41d4-a716-446655440000-77-initialize","version":1,"reason":"course-v1-initialize","seats":[{"seatId":1203,"seatCode":"2-3","row":2,"number":3}]}
```

initialize 的 seats 必须为该厅启用座位的完整快照；其他动作 seats 为空数组。订单服务应通过内部场次查询获取电影、时间、票价与 saleCutoff，订单价格取创建时快照，不能用修改后的票价计算历史退款。

动作统一响应 DTO `OrderContracts.Result`：

```json
{"operationId":"550e8400-e29b-41d4-a716-446655440000-77-cancel","version":3,"mode":"MOCK","status":"SUCCEEDED","seatCount":6,"pendingOrders":0,"paidOrders":0,"cancelledOrders":1,"refundedOrders":1,"voidedTickets":1,"anomalies":[],"refundedAmount":42.50}
```

mode 必须区分 MOCK / FORMAL。默认排期拒绝把MOCK结果当正式完成；只有独立实验 `cinema.orders.allow-mock=true` 才接受MOCK并在场次上保留其标签。FORMAL也须经过可信服务身份验证，不能只靠客户端任意填字符串取得信任。

status 为 SUCCEEDED 才可能完成阶段；异常例如已核销用 MANUAL_REVIEW + anomalies 返回，保持冻结。cancel 即使返回SUCCEEDED，若剩余待支付/已支付非0、退款金额空或负数，排期也不标记CANCELLED。成功幂等重放返回原计数和金额；计数是原结果，不表示本次重复产生了金融效果。

原有对账请求/响应保持：

```json
{"batchSize":100,"requestId":"reconcile-1795848000"}
```

```json
{"scanned":100,"repaired":3,"skipped":97}
```

## 管理动作及 operationId

阶段回执version对应当次请求的冻结/授权版本；本地终结取消时还会递增版本，旧回执不能当成新版本授权。开售仅改变销售授权，保持已核验座位快照有效；修改关键字段必须重新初始化。

新建场次仍为 `POST /api/admin/showtimes`，201返回 NOT_OPEN/version0。随后：

```http
POST /api/admin/showtimes/77/initialize
Content-Type: application/json

{"operationId":"initialize-operation-77","version":0}
```

初始化完成仍 NOT_OPEN，版本变为1，模式由实际适配结果决定。再调用 `/api/admin/showtimes/77/open`，提交新的operationId与最新version；成功为OPEN，version再次递增。失败保持不可售。

下架 `POST /api/admin/movies/{id}/unlist`、取消 `POST /api/admin/showtimes/{id}/cancel`、修改 `PUT /api/admin/showtimes/{id}` 使用 `X-Operation-Id`。取消/修改可附 `If-Match: 3`（本课程接口使用数字版本，不使用弱ETag）。修改请求体保留旧 ShowtimeInput。新客户端必须传稳定根ID和读取到的版本；兼容旧客户端未传ID时服务端生成唯一ID，在响应 `X-Operation-Id` 回传。未保存此ID就重新发请求，不保证复用同一个操作记录。

200表示本地动作已完成；202表示已关闭销售并进入取消流程，不能解释成退款成功。进度为 `/api/admin/operations/{根ID}`，人工重试为同路径后加 `/retry`。根操作状态：PENDING、SUCCEEDED、MANUAL_REVIEW、REJECTED、SUPERSEDED。被取消流程取代的未完成修改操作标记SUPERSEDED；拒绝且未预留场次的请求可记录REJECTED。

## 错误与恢复

| HTTP | 含义/处理 |
| --- | --- |
| 400 | 参数/operationId/金额/时间格式非法，不重试原错误输入 |
| 401 | 内部Bearer无效；检查配置，不把认证失败当业务成功 |
| 404 | 查询对象或阶段回执不存在；阶段回执404时才可用同ID幂等发起 |
| 409 | 版本/清场冲突、已有订单禁止修改、异常需核对、ID复用不同请求 |
| 202 | 下架/取消已受理，仍需查询操作进度 |
| 503 | 订单未接入、网络/超时/下游异常，保留关闭销售与待补偿状态 |
| 502 | 回执ID、版本、数量等不可信，禁止当完成处理 |

下架协调中的下游失败通常记录在202操作进度中；初始化/修改等同步失败返回对应错误。HTTP客户端将订单下游409保留为409，其余下游错误映射成503，原始响应不泄漏凭据。请求可能已在对端成功但本地未收到：先查询同stageOperationId进度，再以同ID重试，不能换ID再退款。

## 两种并发集成方案（真实订单模块仍需实现）

共享MySQL主库时，订单创建事务必须在同一主库连接上 `SELECT ... FROM cinema_schedule.showtime WHERE id=? FOR UPDATE`，校验 SCHEDULED、OPEN、电影有效、版本、初始化与saleCutoff，再在同一事务创建订单/条件更新showtime_seat并提交。排期冻结也锁此行后先关闭销售。仅查询一次版本或从从库读取不能替代同一行锁与事务。实际组员尚未接入，不能宣称跨服务一致性已经验收。

独立数据库时，先本地关闭售票并持久记录operationId，再由订单服务在自身事务里冻结销售门、排空/协调在途创建、返回订单快照与冻结版本；任何新订单必须经过该门。后续取消/退款/作废券与幂等回执在订单事务内提交。排期根据可信回执结束状态，失败由补偿重试；修改后重新初始化并经版本核对才解冻。需持久化去重、冻结租约/恢复策略和人工异常流程，不能拿 version 字段代替协议。
