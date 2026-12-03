> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 排期 API（开发环境）

2026-11-29当前补充优先见[成员3完整API及DTO](member3/成员3_完整技术与交接文档.md#13-完整实际api与dto)。错误新增traceId（code仍int）；SeatStatus新增可空seatId/showtimeSeatId/row/number，未接真实占用仍501；公众座位先检查全部可售条件。内部最小scope、操作400/404、CORS与真实安全组件阻塞见同文。下文第二/三轮文字保留历史，不再把旧100×100上限或旧修改钩子解释成当前规则。

第三轮以 [integration-contract.md](integration-contract.md) 和 [business-rules.md](business-rules.md) 为当前规范；下文第二轮补充保留历史对照。

基础路径 `/api`，JSON 使用 camelCase 字段，日期时间为 `yyyy-MM-dd'T'HH:mm:ss`（课程演示统一按 Asia/Shanghai 解释），金额为十进制元。业务错误统一 `{ "code": 409, "message": "..." }`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/movies`、`/movies/{id}` | 电影列表与详情 |
| POST | `/admin/movies` | 新增电影，`{title,duration,genre,description,posterUrl}` |
| PUT | `/admin/movies/{id}` | 修改电影，片长在已有有效场次时不可变 |
| POST | `/admin/movies/{id}/unlist` | 立即下架并协调取消未开始场次 |
| GET | `/cinemas`、`/halls?cinemaId=1` | 影院与影厅 |
| POST | `/admin/cinemas/{cinemaId}/halls` | 新增影厅，`{name,rowsCount,seatsPerRow}` |
| PUT | `/admin/halls/{id}` | 修改没有场次记录的影厅 |
| GET | `/halls/{id}/seats` | 物理座位布局，无占用状态 |
| GET | `/showtimes?movieId=&cinemaId=&hallId=` | 场次筛选 |
| GET | `/showtimes/{id}` | 场次详情 |
| POST | `/admin/showtimes` | 创建NOT_OPEN场次，`{movieId,hallId,startTime,price}`；结束时间由片长计算 |
| PUT | `/admin/showtimes/{id}` | 修改场次，重新检查时间冲突 |
| POST | `/admin/showtimes/{id}/cancel` | 关闭销售进入取消流程；200完成或202待补偿，必须查询operationId进度 |
| GET | `/showtimes/{id}/seats` | 预留订单服务座位状态接口，当前 501 |

管理路径尚未接入认证，部署时须限制为隔离开发环境。冲突返回 HTTP 409；不存在返回 404；请求参数错误返回 400。

重复影厅名称或关联数据约束冲突返回统一 409 JSON；路径或查询参数类型不合法返回统一 400 JSON。消费者 `/demo/showtimes` 遇到上游限流返回 429，遇到网络异常、无可用实例或其他上游错误返回统一 503；连接/读取超时分别为 3/5 秒。

示例：

```json
{"movieId": 1, "hallId": 1, "startTime": "2026-12-01T10:00:00", "price": 35.00}
```

## 第二轮接口变化

- `GET /api/movies` 与详情只展示 ACTIVE；`GET /api/showtimes` 与详情只展示电影 ACTIVE、场次 SCHEDULED 且未开始的记录，不删除历史记录。
- `GET /api/admin/movies`、`/api/admin/movies/{id}`、`/api/admin/showtimes`、`/api/admin/showtimes/{id}` 查询全部状态，列表仍支持 movieId/cinemaId/hallId。
- MovieInput：title 1–200、genre 1–100，非空白；duration 1–600；description 最多10000，posterUrl 最多500。
- HallInput：name 非空白、最多100；rowsCount/seatsPerRow 各1–100。布局响应最多10000座。
- ShowtimeInput：movieId/hallId 为正数；票价>=0、最多8位整数2位小数；新建 startTime 必须未来，时间年份1000–9998。JSON 时间按 Asia/Shanghai 解释，结束时间由片长计算。
- 修改电影、影厅、开始时间或票价前调用 `beforeShowtimeUpdate(previous,proposed)`；正式适配缺失时503。取消仍走现有订单边界。修改竞态与退款规则见 round2-decisions.md。
- `X-Schedule-Instance` 由排期服务返回，消费者转发，供双实例观察。
- 管理默认503关闭，隔离开发开关才放行；它不是正式权限。与卢钰钰的 Security 集成仍待完成。
- `/demo/circuit-experiment?fail=true` 仅 governance-demo profile 存在；熔断阻断返回503且 `X-Sentinel-Blocked: degrade`，普通上游异常503没有该标记。
- 8090 Mock 接口只用于实验，`POST /internal/orders/reconcile` 与 `/demo/mock-orders/state` 不属于正式订单交付协议。

## 第三轮当前接口补充

- GET `/internal/showtimes/{id}`、`/internal/halls/{id}/seats`：服务间身份入口，历史状态不被公众过滤。
- POST `/api/admin/showtimes/{id}/initialize`、`/open`：`{operationId,version}`，初始化不等于开售。MOCK与FORMAL显式区分。
- 下架/取消/修改使用X-Operation-Id；取消/修改建议同时传If-Match数字版本。未传ID为旧客户端生成并回传，客户端须保存以查询和重试。
- GET `/api/admin/operations/{id}` 和POST同路径`/retry`：取消及下架进度/补偿。
- 公众场次只含电影ACTIVE、SCHEDULED、OPEN、初始化版本有效、未到停售时间的场次。管理员与内部可查CANCELLING/CANCELLED/FINISHED。
- 物理座位含稳定seatId、seatCode，保留旧seatNo/row/number。新布局最大50×50且总数500，清场15分钟，开场前5分钟停售。
- 存在订单禁止直接改关键字段；失败保持冻结，不把503/202当退款成功。完整DTO、错误码与示例见内部契约。

## 2026-12-03集成增量

真实HTTP订单适配器已接入占用查询；两个公众座位入口返回真实seatId/showtimeSeatId并兼容seatCode/seatNo。操作进度网关路由已补齐，详见[接口交接](../../../docs/interface-linkup-20261203.md)。
