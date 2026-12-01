# 成员5（李佳颖）对集成反馈的回复

> 本文是用户提供的原始交接记录。2026-12-01后续修复以UPDATE-20261201.md为准；下文Nginx internal/actuator代理片段不得直接暴露到公网，最新部署应阻止这些公共路由。新增logout、重新登录验密和消息兼容修复详见更新页；原始probe完整会话URL/日志不入库。

> 对应反馈截图：`ab10dc83abd3beb2ed12c1c3a69f15c1.png`
> 可直接粘贴到群的正文见同目录 `REPLY-TO-INTEGRATION-可发送正文.txt`
> 本文件为备查版，含配置片段与证据索引。

---

## A. 反馈逐条对照

| # | 反馈项 | 归属 | 状态 |
|---|---|---|---|
| 1 | 检票登录路径、登录/核销请求示例、会话使用方式缺失 | 成员5 | **已补齐**，有真实 HTTP 证据 |
| 2 | Nginx 对全部 `/api/` 返回 503，需按路径分别转发并透传请求头 | 集成负责人 / Nginx 配置 | 成员5提供检票段配置建议，不代改 Nginx |
| 3 | 认证服务与排期服务默认端口 8081 冲突 | 林宇航协调 | 成员5端口为 8082/18082，不占用 8081 |
| 4 | 排期安全白名单需成员2、3 修后端规则 | 成员2、3 | 成员5侧权限链已固定，需联合排查 |
| 5 | ECharts 可沿用，但真实统计接口返回格式未提供 | 统计/订单负责人 | 成员5只提供 Prometheus 指标，不产出业务统计接口 |
| 6 | 按“登录 → 电影与场次 → 真实选座与订单 → 检票 → 统计”推进 | 全组 | 成员5列出上游输入清单 |

---

## B. 成员5已闭环项与证据

- 登录路径：`POST /ticket-admin/api/login`（`application/x-www-form-urlencoded`，`username` / `password`）。
- 请求示例：`docs/TEAM-HANDOFF.md` 第 3.2 节、`docs/API.md`，含可直接复制的 curl（登录、核销、重复核销、历史检索）。
- 会话用法：`docs/TEAM-HANDOFF.md` 第 3.3 节，共 6 条，含未登录 302、权限、退出、不要与 JWT 混用。
- 真实性证据：`evidence/session-probe.json`（2026-12-01 10:24 +08:00）
  - 登录 200：`{"authenticated":true,"username":"checker01","roles":["CHECKER"],"permissions":["checkin:verify","search:history"]}`
  - Cookie：`JSESSIONID`，`Path=/`，`HttpOnly`（**不是 JWT**）
  - 未登录受保护接口：HTTP 302 → `/ticket-admin/api/login;jsessionid=...`
  - 核销成功 / 重复核销 `ALREADY_CHECKED_IN` / 检索降级 `indexMayLag=true` 均有原始响应体
- `evidence/http-smoke.json`：health、shiro_login、checkin_success、duplicate_checkin、search、prometheus 共 6 项全 PASS。
- `evidence/junit-summary.json`：6 个用例，5 通过 1 跳过（真实外部依赖用例默认禁用），失败 0。
- **可靠性修复**：此前 checker01 仅靠 `CommandLineRunner` 创建，runner 未执行时登录 500。现改为 `data-h2.sql` 固定 BCrypt(12) 种子，seeder 仅作兜底，登录可复现。

---

## C. Nginx 检票段配置建议（成员5只提供片段，不代改全局配置）

成员5**不占用**主业务 `/api/**`，只使用：

| 路径 | 端口 | 说明 |
|---|---|---|
| `/ticket-admin/api/**` | 8082（可用 `SERVER_PORT` 覆盖） | 检票端，Shiro 会话 |
| `/internal/search/orders` | 8082 | 内部检索，仅集群内可达 |
| `/actuator/**` | 18082（可用 `MANAGEMENT_PORT` 覆盖） | health / prometheus |

```nginx
# 检票端：业务端口 8082；部署后替换为成员5服务实际 upstream
location /ticket-admin/api/ {
    proxy_pass http://127.0.0.1:8082;
    proxy_set_header Host              $host;
    proxy_set_header X-Real-IP         $remote_addr;
    proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Trace-Id        $request_id;   # 与 TraceFilter 对齐
    proxy_pass_request_headers on;                    # 必须透传 Cookie: JSESSIONID
    proxy_cookie_path / /;                            # 保住 JSESSIONID 的 Path=/
    # 不要把 shiro 的 302 Location 改写掉；如统一域名需显式 proxy_redirect
}

# 内部检索：仅内网开放，不暴露给前端
location /internal/search/orders {
    proxy_pass http://127.0.0.1:8082;
    proxy_set_header X-Trace-Id $request_id;
}

# 指标：建议 Prometheus 直连 18082，不经公网域名
location /actuator/prometheus {
    proxy_pass http://127.0.0.1:18082;
}
```

认证、排期、订单三段 upstream 请由卢钰钰、成员2/3、代光金分别给出最终地址后填写，成员5不猜端口。

**鉴权提醒**：不要把主业务 Bearer JWT 发到 `/ticket-admin/**`，也不要把 `JSESSIONID` 发到主业务 `/api/**`；两套鉴权互不通用。

---

## D. 端口冲突、白名单、统计接口

1. **8081 冲突**：同意先由林宇航确定认证服务和排期服务的最终端口，再写 Nginx upstream。成员5默认 8082（业务）/18082（管理），与 8081 不冲突；如同机仍冲突，可用 `SERVER_PORT` / `MANAGEMENT_PORT` 覆盖。
2. **排期安全白名单**：属于成员2、3 后端规则。成员5侧 Shiro 链固定为 `/ticket-admin/api/login` 放行、`/ticket-admin/api/checkin` 需 `checkin:verify`、`/ticket-admin/api/search` 需 `search:history`、`/internal/**` 与 `/actuator/**` 放行。合法请求被拒时，先确认是否漏带 `JSESSIONID`，再请成员2、3 修后端规则。
3. **统计接口 / ECharts**：成员5不产出业务统计接口，只提供 Prometheus 指标 `cinema_checkin_total`、`cinema_checkin_duration_seconds`、`cinema_checkin_inflight` 和 Grafana 面板 `monitoring/grafana-checkin-dashboard.json`，数据源为 `18082/actuator/prometheus`。真实统计返回格式请统计或订单负责人给出；拿到 JSON 结构后 ECharts 可直接替换数据源，无需改核销逻辑。若需要成员5新增“检票统计”只读接口，请先明确口径（按场次 / 时间窗 / 操作员）。

---

## E. 按建议推进顺序，成员5需要的上游输入

| 顺序 | 向谁要 | 需要什么 | 为什么必须 |
|---|---|---|---|
| 1 | 卢钰钰 | 认证服务代码包或可访问地址 | 把 dev 的本地 checker01 切换为真实认证源；未拿到前不得用演示账号做验收 |
| 2 | 蒋佳倩 | 电影 / 场次 / 订单三份查询响应示例 | 校验 ES 字段映射与检索条件；ES 不可用时成员5降级返回 `indexMayLag=true`，不能当作检索验收通过 |
| 3 | 代光金 | 订单交接说明 | 核销要求 `paid=true` 且 `showtimeId` 匹配；字段口径错了会误拒合法票 |

---

## F. 边界声明

本次只完成了成员5的资料与代码对照、补齐成员5交接文档与交付包，**未修改其他成员的项目或配置**。上述非成员5项已逐条标注归属与所需输入，请按负责人推进。
