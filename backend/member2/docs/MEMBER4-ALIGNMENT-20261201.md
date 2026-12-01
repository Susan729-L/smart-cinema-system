# 成员四上传后：成员二实际兼容修复与联调

基线：2026-12-01，订单分支feat/member4-orders / d758ddd；成员三915a98b；前端f22fab2；部署d2a718c；成员五分支当时仍指向4fb0373，没有新源码变更。团队内容仍分散在个人分支，不能因为“都上传了”就理解为main已合并或全链路完成。

## 本次确实需要修改成员二代码

成员四Maven -Pmember2会加载真实cinema-security，但其OrderFlowTest/ConcurrencyTest使用非Web应用上下文。旧自动装配无条件创建HttpSecurity过滤链，实际构建报No qualifying bean of type HttpSecurity，11项订单测试均无法启动。

本次给CinemaSecurityAutoConfiguration增加`@ConditionalOnWebApplication(type=SERVLET)`，将Servlet安全组件限定于真实Web应用。新增NonWebSecurityAutoConfigurationTest验证非Web上下文不再要求HttpSecurity。真实HTTP服务仍加载原JWT及内部身份链，并通过后续联调验证，未放宽任何路径权限。

公共模块继续1.2.0，避免破坏成员三/四/六现有源码引用；这是尚未统一发布到制品仓库的同版本兼容修复。集成人必须先在最新member2执行mvn clean install，更新自己的本地Maven构件，再重建订单/排期。不要只git pull而继续使用缓存旧JAR。

## 实际订单联调怎么复现

本次将成员四原样源码导出至本地隔离副本，没有合并其分支、没有改其业务代码。需要使用其源代码时，可以由成员六合并对应PR；或先在独立worktree/副本构建。

```powershell
mvn -f backend/member2/pom.xml clean install
mvn -f <成员四副本>/backend/member4/order-service/pom.xml -Pmember2 clean verify
python backend/member2/scripts/member4-integration-smoke.py `
  --order-jar <成员四副本>/backend/member4/order-service/target/order-service.jar
```

脚本还可显式传--java、--maven、--settings、--maven-repo、--evidence-dir与空闲端口。会启动真实认证JAR及真实订单JAR，认证用dev数据，订单用local,member2（真实JWT适配器，禁用debug身份桩），强制关闭匿名内部调用、设置两把随机服务凭据，MQ关闭，锁座内存桩、排期桩、H2数据库。脚本仅停止自己创建的进程；数据仅在隔离进程中，重跑不会消耗真实环境座位。

外部JUnit新增可选CINEMA_E2E_AUTH_BASE_URL：统一网关时仍只填原BASE_URL；分别运行两个服务时，可将认证地址与订单地址分开。没有引入新网关、没有复制或替换真实订单逻辑。脚本会自动执行原ExternalBusinessTest三项，要求0失败0跳过，并保存脱敏汇总；原始包含环境属性的Surefire XML留本机不上传。

## 与成员四已对齐的内容

- `SecurityCurrentUserPort`调用可信CurrentUser，创建/支付/取消URL仍只给USER；ADMIN查询允许，CHECKER不能下单。
- 内部`InternalTokenFilter`早于Security运行，`InternalServiceAccess`只信任进程内已验证标记。动作与对账凭据分开，用户JWT不授予内部权限。整合环境必须显式关闭local的匿名内部放行。
- 订单创建请求showtimeId/seatId、Idempotency-Key，顶层orderNo/status以及200/201/409契约符合当前外部测试。
- 真实GET /api/showtimes/{id}/seats同时出现在订单服务；未来统一Nginx必须明确优先将座位占用查询送到订单，不能被通用排期路径先匹配，否则仍返回旧排期501。

## 其他成员仍需修正或核对

1. 成员六部署分支当前尚未构建或运行真实order-service，也没有/api/orders/**路由、Redis或主从订单数据库配置。需纳入订单实际Maven -Pmember2与运行profile、中间件、SQL和接口代理后才谈全组验收。保持/api/admin/operations进度/重试路由补齐。
2. 成员四本地`TraceIdFilter`与成员二公共TraceFilter都运行，且前者不清洗外部traceId；其内部错误自行生成的traceId可能与响应头不同。建议成员四在member2模式让公共filter拥有并清理上下文，独立模式保留其fallback并校验格式。成员二不跨分支修改此源码。
3. 实际核对成员四/五outbox_event的核心字段相同，ticket字段亦按共享约定提供，没有证据表明需要成员二修改账号表。表建序、时间精度与真实映射仍应在MySQL联调核对，不能仅靠IF NOT EXISTS推断数据迁移已完成。
4. 用户历史搜索归属过滤仍未补，不能给普通USER直接透传全量ES结果。前端当前仍Mock，无新增真实登录/订单改动。管理员受控建号、真实Shiro核销和退款核销竞争还需各方完成。
5. 成员四已提供自己的真实中间件证据；本次只报告亲自执行的测试范围，不拿对方证据替代本机MySQL/Redis/MQ运行。local内存锁和排期桩明确保留，不宣称全中间件验证。
6. 本轮HTTP实测发现订单请求缺Idempotency-Key时返回500，契约应400；原因是MissingRequestHeaderException落入成员四通用异常处理。脚本如实单列KNOWN_PEER_CONTRACT_MISMATCH，不把它当通过。请成员四补具体400异常处理及回归，本分支不替改他人代码。

最终本轮真实结果见MEMBER4-INTEGRATION-VERIFICATION.json；上轮TEAM-SYNC-20261201及其中“尚未收到订单”的结论是较早基线，现以本文为准。现有PR #3在成员二个人分支继续更新，供审核，不自动合并团队业务分支。

## 本轮实际结果

成员二完整本地回归42项通过、3项外部默认跳过；随后脚本实际启动两服务并启用ExternalBusinessTest，原3项全部通过、0跳过，合计45项通过。成员四原样代码以修复后的公共构件执行-Pmember2 clean verify，11项全部通过。28次HTTP观察中27次符合契约，缺幂等头500是1项明确已知差异，因此整合脚本结论为PASS_WITH_KNOWN_PEER_ISSUES，不标作全量通过。两服务日志未发现本次随机秘密、密码及完整token。完整中间件和浏览器全链路未在本次执行。
