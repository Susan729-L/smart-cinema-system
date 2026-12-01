# 接口与身份契约（供全组确认合并）

2026-12-01订单列表补充：`GET /api/orders?limit=50&offset=0`现允许USER/ADMIN，匿名401、CHECKER403。成员四cb913ce实现顶层JSON数组，USER按凭证userId强制本人过滤，ADMIN可查全量；limit限制1–200、offset最小0。此处角色放行不替代服务层过滤，客户端不能指定可信owner。仅扩展GET，不开放同路径PUT/DELETE，也不改变POST仅USER的规则。

1.2.0补充：公开GET增加 /api/cinemas、/api/halls、/api/halls/{id}/seats、/api/showtimes/{id}；CORS允许X-Operation-Id/If-Match并暴露操作和实例头。/internal/**使用独立安全链，仅可信InternalServiceAccess桥放行已由业务前置filter验证的服务身份；无桥默认拒绝，不接受USER/ADMIN JWT。成员三具体桥接与scope见MEMBER3-ALIGNMENT.md。

## 通用约定

主业务 `/api/**` 接口使用 JSON、UTF-8。无额外 `data` 包装；若全组已有包装规范，需要一起调整前端与 `ExternalBusinessTest`。本目录没有既有代码，以下为可运行的建议契约。

认证请求：`Authorization: Bearer <accessToken>`。不要使用自报 `userId`、`role`、`X-User-Id` 作为身份，不在 URL 中携带 token。客户端可发送格式 `[A-Za-z0-9_-]{1,64}` 的 `X-Trace-Id`，不合规则服务端生成 UUID；响应返回同名头。

错误体：`{"code":"FORBIDDEN","message":"Access denied","traceId":"..."}`。401 未登录、令牌失效/伪造；403 已登录无权限；400 输入错误；409 用户名重复或订单状态冲突。服务端错误响应不返回堆栈。

## 已实现认证接口

| 方法路径 | 请求 / 响应 |
| --- | --- |
| POST /api/auth/register | `{"username":"newuser","password":"NewPass123!"}` → 201 `{"id":4,"username":"newuser","roles":["USER"]}` |
| POST /api/auth/login | 同上凭证 → 200 `{"accessToken":"…","tokenType":"Bearer","expiresIn":1800,"user":{"id":4,"username":"newuser","roles":["USER"]}}` |
| GET /api/auth/me | Bearer 必填 → 当前用户 `id/username/roles` |
| GET /actuator/health | 公开仅返回健康状态，不暴露详情 |

用户名仅 3–32 位英文字母、数字、下划线；密码 8–64 字符且 UTF-8 最多 72 字节。注册强制 USER，不允许通过请求传入角色。未知 JSON 字段返回 400。用户名在 MySQL 默认校对规则下通常大小写不敏感，组员需统一账号命名，推荐小写。

JWT：HS256；`sub` 为数据库 userId 的十进制字符串；`roles` 为不带 `ROLE_` 前缀的列表；另有 `iss/aud/iat/exp/jti/username`。服务端转成 `ROLE_USER/ROLE_ADMIN/ROLE_CHECKER`。默认 30 分钟有效，验证签名、issuer、audience、subject、exp；时钟偏差容忍为 Spring Security 默认 60 秒。所有签名/验签服务须同步时钟和配置。当前没有刷新令牌、服务端注销或即时吊销：前端退出删除 token，账号停用不撤销已发 token，最多等剩余有效期；演示时可缩短 TTL（至少 60 秒）。

## 主业务授权矩阵（URL 规则已实现，业务由对应成员实现）

| 接口 | 授权 | 额外服务层要求 |
| --- | --- | --- |
| GET /api/movies、/api/movies/*、/api/showtimes、/api/showtimes/*/seats | 公开 | 公共查询范围，不返回隐私 |
| POST /api/orders | USER | 从凭证取 userId；要求 Idempotency-Key；价格查主库 |
| GET /api/orders/{orderNo} | USER / ADMIN | 本人或 ADMIN；查主库真实 owner |
| POST /api/orders/{orderNo}/simulate-payment | USER | 仅本人且 PENDING；数据库条件更新 |
| POST /api/orders/{orderNo}/cancel | USER | 仅本人且 PENDING；数据库条件更新 |
| GET /api/search/orders | USER / ADMIN | USER 强制按本人过滤，不能信任请求 userId |
| /api/statistics/**、/api/admin/** | ADMIN | 方法/资源检查由业务层补充 |
| /ticket-admin/** | 主业务应用拒绝 | 由独立 Shiro 应用提供 |
| /actuator/**（health 除外） | 拒绝 | 监控需独立管理端口/网络与独立安全规则 |
| 未列出的其他路径 | 拒绝 | 新增 API 必须同步安全规则和测试 |

ADMIN 不是 USER 的继承角色，不能代他人支付或取消。CHECKER 不具有主业务下单能力。Shiro 检票应用自行认证/校验角色，不能简单信任未验证 JWT 的角色字段。

## 订单联调所需响应

成员 4 的创建请求为 `{"showtimeId":1,"seatId":2}`，幂等键在请求头。成功 200/201，响应顶层含 `orderNo`；订单查询顶层含 `status`（PENDING/PAID/CANCELLED）。支付、取消成功 200，终态冲突 409；跨用户访问 403 或隐藏资源返回 404。相同用户、相同幂等键、相同输入必须返回原订单；同 key 不同输入应拒绝。这些业务未放入认证服务的生产代码。
