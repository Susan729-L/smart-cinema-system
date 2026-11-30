# 给组员的同步说明

1.2.0最新：按成员三真实源码修复公开GET/CORS/内部服务身份共存；依赖升级1.2.0，详细构建和运行步骤见MEMBER3-ALIGNMENT.md。认证8081与排期默认8081冲突，建议排期8083；排期DB_USER与认证DB_USERNAME分别配置。成员五上轮约定保留。根目录“最终整合交接说明.txt”为最新摘要。

1.2.0 更新：按成员五实际源码对齐；最终操作步骤和现存边界见 [MEMBER5-ALIGNMENT.md](MEMBER5-ALIGNMENT.md)。新增共享 CHECKER 初始化、原始 provider 兼容测试；成员五自带日志副本时不要再加日志 JAR。用户历史搜索须补强制 owner 过滤后才能对 USER 提供，本版没有不安全地直接转发。

以下文字可以直接复制到小组群；这里仅准备交付材料，没有自动向任何人发送消息。

> 成员 2 已交付认证/测试/日志代码，入口 README.md。技术栈 Java17 + Boot3.3.5。公共依赖 cinema-security:1.2.0 负责主业务 JWT/角色鉴权，cinema-observability:1.2.0 可独立给 Shiro 检票服务用。登录 POST /api/auth/login，后续携带 Authorization: Bearer token。请共同确认 docs/API.md 的路径、角色、订单响应字段与数据库 cinema_user 字段。各自接入后再做全组业务回归；本包真实执行范围见 evidence，不代表 Redis/MQ/Shiro 已验收。

| 成员 | 需要同步/接入的内容 | 联调验收 |
| --- | --- | --- |
| 1 前端 | 登录请求 username/password；使用 accessToken；调用 /api/auth/me；处理 401/403；订单 Idempotency-Key；展示响应 traceId 便于排错 | viewer 登录、ADMIN 统计页、越权提示；不要让前端 role/userId 成为后端信任来源 |
| 3 治理 | 排期主业务接 cinema-security；公开读取和 ADMIN 维护接口按 API.md；RestClient trace 透传；新增 URL 同步安全清单 | Nacos/Sentinel 和安全链同时工作；新增接口未误开放 |
| 4 订单 | 安全 starter + 相同 JWT 配置；创建从 CurrentUser 取身份；查询 owner/admin；支付取消 owner；真实主库条件更新；订单响应 orderNo/status | 执行 ExternalBusinessTest；另做 200 并发/10 座位、MQ 幂等、真实超时竞争和数据库核对 |
| 5 检票搜索 | 保留现有独立 Shiro 与本地日志实现；共享 cinema_user/CHECKER/BCrypt12；不能用主业务 JWT 代替 Shiro cookie；用户搜索尚需 owner 过滤 | 使用成员二新初始化账号验证登录与核销；不要重复引入日志同名类 |
| 6 集成部署 | 复制源码模块或发布本地 Maven；建 cinema_user；容器注入 DB/JWT/CORS 配置；同步密钥/时钟；stdout 日志收集 | 认证与订单多副本共享 MySQL/JWT 配置；health 探针、前端路由与独立监控网络 |

## 待全组确认的契约

1. 当前仓库只有设计 Word，无既有实现。请以全组统一版本确认 Boot、数据库表名、JSON 是否统一 data 包装；若调整须一起更新测试。
2. ADMIN 仅管理/查看，不默认具有 USER 支付权限；CHECKER 的登录属于独立 Shiro 应用。
3. 注册默认 USER；演示账号和内存数据库仅 dev。生产模式不会自动初始化账号。
4. 订单顶层 orderNo/status、创建 showtimeId/seatId、冲突 409，见 API.md。真实集成测试会消耗可售座位，必须使用测试数据。
5. 当前认证是短期 JWT，无刷新/即时吊销机制；如课程要求停用立即生效，应另约定服务端 tokenVersion/黑名单并补测试。

## 建议合并顺序

成员 6 建全组分支 → 合并公共模块和认证服务 → 成员 1 验证登录 → 成员 3/4 接主业务鉴权与归属检查 → 成员 5 接日志并保持 Shiro 独立 → 配置真实业务环境运行外部测试 → 保存实际截图、测试报告与数据库核对记录。
