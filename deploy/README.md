# 影院系统统一部署

在 Windows 启动 Docker Desktop 的 Linux 容器模式，从项目根目录执行：

```powershell
.\deploy\start.ps1
```

首次启动按 `.env.example` 生成 `deploy/.env`，然后构建 H5 和 Java 服务镜像并等待 Compose 健康检查。首次构建会拉取镜像和依赖。提交代码时仅使用配置模板 `.env.example`。

默认入口是 `http://127.0.0.1:8080`，Prometheus 在 `http://127.0.0.1:9090/targets`。若保留上一版本的本机容器，可使用另一对端口：

```powershell
$env:GATEWAY_PORT = '8086'
$env:PROMETHEUS_PORT = '9096'
.\deploy\start.ps1
```

| 服务 | 主机入口中的请求或容器地址 |
| --- | --- |
| Nginx | `/`，托管镜像中的 H5 页面与资源 |
| 认证 | `/api/auth/**`，`auth-service:8081` |
| 排期 | `/api/movies`、`/api/cinemas`、`/api/halls`、`/api/showtimes` 及其管理接口，`schedule-service:8083` |
| 订单 | `/api/orders`、`/api/orders/**`、`/api/showtimes/{id}/seats`，`order-service:8084` |
| 检票 | `/ticket-admin/api/**`，`checkin-service:8082` |
| 后台对账 | `coordinator:8085`，通过 ZooKeeper 选主，访问排期和订单内部接口 |
| 指标 | Prometheus 从 `checkin-service:18082` 抓取 |

空 MySQL 数据卷按认证、订单、检票、排期及其迁移的顺序初始化。认证、订单和检票共享 `cinema` 库，排期使用 `cinema_schedule`。Compose 项目名是 `cinema-member6-integrated`，与第一阶段的 `cinema-member6` 数据卷独立。订单默认通过两个连接池访问同一 MySQL，已有只读副本时可配置 `ORDER_REPLICA_JDBC_URL` 指向副本。

购票用户可以在 H5 注册并登录。排期管理员通过管理接口新增电影和场次，再执行初始化和开售。空库默认只有影院和影厅。个人订单用 JWT 鉴权并按用户归属读取，模拟支付返回真实入库的票券码。检票员使用 `deploy/.env` 生成的本地检票账号登录，用 Shiro 会话核销票券。

在 `deploy/` 中可查看容器状态和日志。Nginx 访问日志记录 upstream 和后端响应的 `traceId`，便于定位对应请求。

```powershell
docker compose ps
docker compose logs --tail=100 nginx auth-service schedule-service order-service checkin-service coordinator
docker compose down
```

订单 Kubernetes 配置见[双副本和故障恢复验收](k8s/README.md)。

## 接口修复增量验收

[2026-12-03接口修复](../docs/interface-linkup-20261203.md)包含新V2迁移、统一上海时区和已确认的30/15分钟检票窗。旧卷不自动升级，先备份停写。compose.interface-check.yaml仅用于隔离接口验收，不代替本文件完整部署。
