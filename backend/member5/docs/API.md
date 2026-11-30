# 成员5 API 清单

## 检票管理端（Shiro 会话，端口 8082）

| 方法 | 路径 | 权限 | 请求 | 成功响应 |
| --- | --- | --- | --- | --- |
| POST | `/ticket-admin/api/login` | anon | `username`,`password` 表单参数 | `authenticated`,`username`,`roles`,`permissions` |
| POST | `/ticket-admin/api/checkin` | `checkin:verify` | JSON：`ticketCode`,`showtimeId?`,`idempotencyKey?` | `status`,`message`,`ticketCode`,`checkinNo`,`checkedAt` |
| GET | `/ticket-admin/api/search` | `search:history` | `keyword`,`showtimeId?`,`checkedIn?`,`from?`,`size?` | `total`,`hits`,`tookMillis`,`indexMayLag` |
| GET | `/ticket-admin/api/denied` | anon | 无 | `FORBIDDEN` 提示 |

业务失败仍返回 HTTP 200，通过 `status` 区分：

| status | 含义 |
| --- | --- |
| `SUCCESS` | 核销成功 |
| `ALREADY_CHECKED_IN` | 重复核销 |
| `ORDER_NOT_PAID` | 订单未支付 |
| `WRONG_SHOWTIME` | 场次不匹配 |
| `INVALID_TICKET` | 票券不存在 |

系统异常返回 5xx；参数校验失败返回 400。

### 示例

```bash
# 登录（dev 默认账号）
curl -c cookies.txt -X POST 'http://localhost:8082/ticket-admin/api/login' \
  -d 'username=checker01&password=CinemaDemo123!'

# 核销
curl -b cookies.txt -X POST 'http://localhost:8082/ticket-admin/api/checkin' \
  -H 'Content-Type: application/json' \
  -d '{"ticketCode":"TKT-DEMO-0001","showtimeId":9}'

# 重复核销：返回 status=ALREADY_CHECKED_IN
# 历史检索
curl -b cookies.txt 'http://localhost:8082/ticket-admin/api/search?keyword=TKT-DEMO-0001&checkedIn=true'
```

## 集群内部端点（端口 8082，仅内网）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/internal/search/orders` | 供主业务服务内部调用；与 `/ticket-admin/api/search` 同实现；**禁止公网暴露** |

## 运维端点（端口 18082）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/actuator/health` | 健康检查 |
| GET | `/actuator/prometheus` | Prometheus 指标：`cinema_checkin_total{result}`、`cinema_checkin_duration_seconds`、`cinema_checkin_inflight` |

> 注意：`/api/search/orders` 是成员1/成员2主业务 API 的路径，不属于本服务；不要在检票服务里重复暴露。
