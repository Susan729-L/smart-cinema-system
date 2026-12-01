# 成员 6 部署入口

这套 Compose 用于当前分支的第一阶段联调。它从仓库源码构建认证、排期和检票服务，由 Nginx 提供统一入口，使用 MySQL、Nacos、RabbitMQ、Elasticsearch 和 Prometheus。真实订单和订单 Pod 故障实验在订单服务交付后接入。

## 启动

在装有 Docker Engine 和 Compose V2 的机器上，从项目根目录运行。Windows 使用 Docker Desktop 的 Linux 容器模式。

```powershell
.\deploy\start.ps1
```

首次启动会根据 `.env.example` 生成本地 `deploy/.env`，包括共享检票员密码和各服务凭据。再次运行会使用已有配置。第一次构建需要拉取基础镜像和 Maven 依赖。脚本等待各服务通过健康检查后再显示状态。

也可以在 `deploy/` 内将 `.env.example` 复制为 `.env`，填写空值后直接运行 Compose。JWT 密钥和三个内部服务凭据分别使用至少 32 字符的随机值。检票员密码须为 8 至 64 个字符，且最多 72 个 UTF-8 字节。

```sh
docker compose config --quiet
docker compose up -d --build --wait --wait-timeout 300
docker compose ps
```

| 服务 | 构建目录或实例 | 访问入口 |
| --- | --- | --- |
| 认证 | `backend/member2/auth-service` | `/api/auth/**` |
| 排期 | `backend/member3/cinema-schedule-service` | `/api/movies`、`/api/cinemas`、`/api/halls`、`/api/showtimes` 及对应排期管理 API |
| 检票 | `backend/member5/checkin-service` | `/ticket-admin/api/**` |
| Nginx | `deploy/nginx/default.conf` | `http://127.0.0.1:8080` |
| Prometheus | `backend/member5/monitoring/prometheus.yml` | `http://127.0.0.1:9090/targets` |

Dockerfile 先安装成员 2 的公共依赖，再用 Maven `member2-compat` profile 构建排期镜像。Compose 启动排期时也启用同名 Spring profile。MySQL 首次初始化按认证表、检票表、排期基础表、排期 V3/V4 迁移、账号授权的顺序执行。认证与检票共用 `cinema` 库，排期使用 `cinema_schedule` 库。首次启动时由认证服务创建共享检票员。已有 MySQL 数据卷继续使用原始账号及密码。

## 接入前端 H5

在装有 Node.js 22 的机器上，从项目根目录构建并启动 H5。

```powershell
.\frontend\deploy\local.ps1 build
.\frontend\deploy\local.ps1 start
```

构建输出到 `frontend/unpackage/dist/build/h5/`，Compose 将这个目录只读挂载到 Nginx。页面与接口共用 `http://127.0.0.1:8080`，前端通过相对路径调用 `/api/` 和 `/ticket-admin/api/`。H5 产物就位前，可以继续通过该入口调用后端接口。

## 检查运行情况

在项目根目录用 Python 3 运行下面的检查。脚本会提示输入 `deploy/.env` 中的 `CHECKER_PASSWORD`。端口或用户名改过时，分别传入 `--base-url` 和 `--username`。检查覆盖 JWT 登录及身份查询、电影和场次查询、检票入口的同源跳转，以及使用 Shiro 会话访问受保护接口。电影和场次查询返回空列表也可通过，因为初始排期数据只包含影院与影厅。

```sh
python deploy/smoke.py
```

在 `deploy/` 中运行以下命令集中查看状态与日志。Nginx 访问日志记录应用返回的 `traceId`，可用它定位后端同一次请求的日志。Prometheus 的目标页应显示检票服务为 `UP`。停止 Compose 后，数据库、消息队列和搜索数据保留在各自的命名卷中。

```sh
docker compose ps
docker compose logs --tail=100 auth-service schedule-service checkin-service nginx
docker compose logs -f
docker compose down
```

## 订单服务 Kubernetes 验收

[订单服务双副本配置与验收步骤](k8s/README.md) 包含 Deployment、ClusterIP Service、健康探针以及 Pod 故障恢复的记录方法。
