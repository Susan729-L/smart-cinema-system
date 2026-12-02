# GET /api/orders 允许清单同步

按成员四cb913ce新增列表接口的交接要求，成员二在HttpMethod.GET匹配中显式加入`/api/orders`，权限USER/ADMIN。保留现有详情规则和默认拒绝策略；不扩大为任意`/api/orders/**`或开放其他HTTP方法。

已查看成员四的实际OrderController.list和OrderQueryService.listOrders：列表响应为顶层数组，参数limit/offset；USER使用CurrentUserPort.id()强制本人过滤，ADMIN可查看全量。授权规则只负责角色，不能省略该服务层数据隔离。

新增JUnit通过真实JWT与安全链检查：匿名401；USER/ADMIN携带分页参数可进入列表控制器；CHECKER403；ADMIN对列表路径PUT仍403。测试夹具只证明URL规则，不冒称在本轮重新验证真实订单数据库列表。

集成人先合入本PR后在backend/member2运行`mvn clean install`，再重建成员四`-Pmember2`产物，并以member2 Spring profile启动。依赖版本继续1.2.0，必须刷新本地构件/镜像，不能只重启旧JAR。现在前端可使用正式JWT列表接口，无需为了本条规则退回local调试身份。

本轮准确测试结果见ORDER-LIST-VERIFICATION-20261201.json；与上一轮42项+3外部实际联调结果区分。未改动成员四源码，未自动合并或部署。
