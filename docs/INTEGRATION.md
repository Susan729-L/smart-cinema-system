# 当前接入基线与待处理差异

主业务安全公共模块版本1.2.0；认证Boot3.3.5，成员三Boot3.2.9/Cloud2023.0.3/Alibaba2023.0.3.4，分别运行。主业务Spring Security与独立检票Shiro不叠加。

建议端口认证8081、排期8083、检票8082/18082。排期用SCHEDULE_PORT和DB_USER，认证/检票用SERVER_PORT和DB_USERNAME；各自配置，不能一个环境文件不映射就全组通用。

二/五必须指向同一cinema_user库；排期库按其schema单独部署。主业务共享JWT_SECRET/issuer/audience，排期内部三种scope凭据各自独立，不能用用户JWT或把密钥发给前端。

详细二/三兼容步骤：backend/member2/docs/MEMBER3-ALIGNMENT.md。由于仓库目录调整，其中历史交付路径member3-compatible在本仓库对应backend/member3；成员二路径对应backend/member2。二/五共享CHECKER：backend/member2/docs/MEMBER5-ALIGNMENT.md。

成员三当前README包含原包历史说明，当前以已导入兼容代码和本页为准。不要将历史阻塞测试报告误读为本轮集成失败或全链路成功。

2026-11-30成员3接管核对入口：[当前README](../backend/member3/README.md)、[小组接入说明](../backend/member3/docs/member3/小组接入说明-20261130.md)。保留成员2的三处1.2.0依赖、受控服务身份桥与更新后的兼容测试，未用旧个人包覆盖。历史真实MySQL/治理证据与本轮H2/真实JWT HTTP分别标注，最终全链路仍由成员6组织。

待完成：成员四真实订单模块；成员五内部搜索缺userId归属过滤，禁止给USER直接透传全量；outbox/ticket协议统一；真实MySQL与各中间件及前端验证；成员六正式部署。
