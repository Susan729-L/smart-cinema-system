# 订单服务部署材料（交给成员6）

> 成员4｜订单与并发｜v1.0 ｜ 镜像：`cinema-order-service`（标签用明确版本或 Git commit，不用 latest）

## 1. 服务概览

| 项 | 值 |
|---|---|
| 服务名（Nacos） | `cinema-order-service` |
| 业务端口 | 8080（`SERVER_PORT` 可覆盖） |
| 健康检查 | `GET /actuator/health`（总览）、`/actuator/health/liveness`、`/actuator/health/readiness` |
| 依赖中间件 | MySQL 主从（3306/3307）、Redis（Lua 占座）、RabbitMQ（outbox/超时）、成员3 排期服务、成员2 auth-service（JWT 验签，同 secret） |
| 副本 | 双 Pod + Service 负载均衡（无状态 JWT，无需粘性会话） |

## 2. 环境变量清单（全部走环境变量，无硬编码凭据）

| 变量 | 必填 | 说明 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 是 | 生产用 `middleware`；叠加 `member2` 启用 JWT（需镜像已含构件） |
| `CINEMA_MASTER_URL` | 是 | 主库 JDBC（`jdbc:mysql://…:3306/cinema?…`） |
| `CINEMA_REPLICA_URL` | 是 | 只读副本 JDBC（3307） |
| `DB_USERNAME` / `DB_PASSWORD` | 是 | 与成员2/5 同账户约定 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | 是 | Redis Lua 占座 |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` / `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` / `RABBITMQ_VHOST` | 是 | outbox/超时消息 |
| `SCHEDULE_BASE_URL` | 是 | 成员3 排期服务（Nacos 名发现接入后替换为负载均衡地址） |
| `JWT_SECRET` | member2 叠加时 | ≥32 字符，与 auth-service 相同 |
| `JWT_ISSUER` / `JWT_AUDIENCE` / `JWT_TTL_SECONDS` | member2 叠加时 | `cinema-auth` / `cinema-main-api` / 1800 |
| `ORDER_SERVICE_BEARER_TOKEN` | 是 | 排期调用订单内部动作（≥32 字符随机） |
| `ORDER_RECONCILE_BEARER_TOKEN` | 是 | 协调器对账 |
| `SCHEDULE_ORDER_BEARER_TOKEN` | 排期侧配置时 | 订单调用排期内部接口 |
| `ORDER_TIMEOUT` / `ORDER_TIMEOUT_GRACE` | 否 | 默认 15 分钟 / 5 秒宽限 |
| `OUTBOX_POLL_INTERVAL` | 否 | 默认 0.5s |

## 3. K8s 关键配置（双副本 + 探针）

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: cinema-order-service
spec:
  replicas: 2
  selector:
    matchLabels: { app: cinema-order-service }
  template:
    metadata:
      labels: { app: cinema-order-service }
    spec:
      containers:
        - name: order-service
          image: cinema-order-service:<git-commit>
          ports: [{ containerPort: 8080 }]
          envFrom:
            - secretRef: { name: cinema-order-secrets }
            - configMapRef: { name: cinema-order-config }
          readinessProbe:
            httpGet: { path: /actuator/health/readiness, port: 8080 }
            initialDelaySeconds: 20
            periodSeconds: 10
          livenessProbe:
            httpGet: { path: /actuator/health/liveness, port: 8080 }
            initialDelaySeconds: 30
            periodSeconds: 20
          resources:
            requests: { cpu: "250m", memory: "512Mi" }
            limits: { cpu: "1", memory: "1Gi" }
---
apiVersion: v1
kind: Service
metadata:
  name: cinema-order-service
spec:
  selector: { app: cinema-order-service }
  ports: [{ port: 8080, targetPort: 8080 }]
```

## 4. 注意事项

- **首次部署前在主库执行** `sql/schema-mysql.sql`（幂等，可重复执行）。
- **主从**：3307 副本按 `docs/MASTER_SLAVE.md` 搭建；副本挂掉时读副本的展示查询会报错 → 重启恢复，写路径不受影响（强一致读全在主库）。
- **RabbitMQ 拓扑**：应用启动自动声明（durable）；vhost 建议独立（`RABBITMQ_VHOST`），不要与默认 guest 混用。
- **内部接口**：`/internal/**` 只允许集群内访问（网络策略限制），凭据走 secret，绝不入 Git。
- **安全**：`member2` profile 下 `/internal/**` 会被成员2 allowlist 拒绝（已知边界），内部接口与用户 JWT 链路分开部署或等全组扩展 allowlist。
- **镜像**：默认镜像不含 member2 构件；全组统一后构建时加 `-Pmember2`。
