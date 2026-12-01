# 订单服务双副本验收

此配置面向成员 4 交付的真实订单服务。生成清单前，确认镜像标签、容器 HTTP 端口、就绪与存活探针路径，以及连接 MySQL、Redis、RabbitMQ 等依赖所需的环境变量。探针路径使用订单服务已提供的健康接口。演示使用单独的 Kubernetes 命名空间。

## 生成与部署

在 Docker Desktop 启用 Kubernetes 后，从项目根目录执行。下列变量按订单交接填写。订单镜像须已构建并能被集群节点读取。需要注入配置时，在同一命名空间准备对应的 ConfigMap 与 Secret，然后向生成脚本传入 `-ConfigMapName` 和 `-SecretName`。真实凭据保存在 Secret 中。

```powershell
$manifest = Join-Path $env:TEMP 'cinema-order-service.yaml'
.\deploy\k8s\New-OrderManifest.ps1 -Image $orderImage -ContainerPort $orderPort `
    -ReadinessPath $orderReadinessPath -LivenessPath $orderLivenessPath |
    Set-Content -LiteralPath $manifest -Encoding utf8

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

本机浏览器和 Nginx 的 `8080` 入口用于第一阶段的 Compose 联调。上述双副本实验从集群内访问 Service，具体业务路径以成员 4 的真实订单接口为准。
