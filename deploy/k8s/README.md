# 订单服务双副本验收

统一 Compose 生成的订单镜像是 `cinema-order-service:member6`，容器端口 `8084`。就绪探针是 `/actuator/health/readiness`，存活探针是 `/actuator/health/liveness`。双副本使用单独的 Kubernetes 命名空间以及从集群可达的 MySQL、Redis、RabbitMQ 和排期服务。

## 生成与部署

从项目根目录生成清单。部署前确认订单镜像已构建并能被 Kubernetes 节点读取。在验收命名空间创建 ConfigMap 与 Secret，变量名沿用 Compose 的 `order-service` 配置。将默认 Docker DNS 地址换成集群可达的地址，保持内部接口的 scope 和密钥对应。Secret 负责数据库、Redis、RabbitMQ、JWT 及内部调用凭据。

```powershell
$manifest = Join-Path $env:TEMP 'cinema-order-service.yaml'
.\deploy\k8s\New-OrderManifest.ps1 -Image 'cinema-order-service:member6' -ContainerPort 8084 `
    -ReadinessPath '/actuator/health/readiness' -LivenessPath '/actuator/health/liveness' `
    -ConfigMapName 'cinema-order-config' -SecretName 'cinema-order-secrets' |
    Set-Content -LiteralPath $manifest -Encoding utf8
```

开启并连接 Docker Desktop Kubernetes，然后把配置、密钥和生成的清单应用到同一个命名空间：

```powershell
kubectl --context docker-desktop create namespace cinema-order-lab
kubectl --context docker-desktop -n cinema-order-lab apply -f $manifest
kubectl --context docker-desktop -n cinema-order-lab rollout status deployment/cinema-order-service
```

Service 的集群内地址为 `http://cinema-order-service`，端口为 `80`。就绪探针通过的 Pod 会进入 Service 的可用端点。

## 记录负载均衡和恢复结果

1. 列出 Deployment、Pod 和 EndpointSlice，记录初始的两个 Ready Pod。
2. 从同一命名空间内的测试客户端，通过 Service 的 DNS 地址重复调用成员 4 确认的只读订单接口。让客户端为每次请求建立新连接，使用带 Pod 名称的服务日志核对两个 Pod 都实际处理过请求。
3. 保持测试请求运行，在验收命名空间内删除其中一个已经确认的订单 Pod。记录这段时间内成功和失败的请求，以及仍可用的端点。
4. 确认被删除的 Pod 已退出，并且新 Pod 就绪后恢复到 `2/2 Ready`。记录恢复耗时，保留端点状态、请求结果与 Pod 日志。

```powershell
$lab = @('--context', 'docker-desktop', '-n', 'cinema-order-lab')
kubectl @lab get deployment,pods -l app.kubernetes.io/name=cinema-order-service
kubectl @lab get endpointslices -l kubernetes.io/service-name=cinema-order-service
kubectl @lab logs -l app.kubernetes.io/name=cinema-order-service --prefix=true --tail=100
```

集群内可调用已经开售场次的 `GET /api/showtimes/{id}/seats` 验证订单和排期依赖。Compose 的本机入口可用来独立验证购票与核销链路。

## 订单 Pod 自愈实测

本轮在 Docker Desktop 上通过独立的 kind 集群运行 Kubernetes v1.36.1。两个 Pod 使用 Compose 构建的 `cinema-order-service:member6` 镜像，连接同一验收环境的排期、MySQL、Redis 和 RabbitMQ。测试请求从集群内发给 Kubernetes Service，删除前两个 Pod 分别处理了 16 次和 14 次座位查询。

删除一个 Pod 后，Service 由另一个就绪 Pod 继续响应。10.989 秒后观察到替代 Pod 加入 Service，恢复两个就绪端点。恢复期间 48 次查询和恢复后 26 次查询全部返回 HTTP 200，日志确认新 Pod 处理了真实座位查询。[验收记录](../../docs/verification-baseline/member6-k8s-pod-healing.json)
