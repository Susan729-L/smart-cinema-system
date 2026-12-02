# 智慧影院前端

从项目根目录启动统一部署。Compose 会编译 H5 并把产物复制到 Nginx 镜像。

```powershell
.\deploy\start.ps1
```

默认入口为 `http://127.0.0.1:8080`。用户可注册登录、查询排期、查看实际座位状态、下单、模拟支付、取消订单和查看个人订单及票券码。检票员从独立登录入口使用 Shiro 会话核销票券。票房看板仍显示标明的演示数据，统计接口的口径待小组确认。

只检查 H5 编译时，可用 Node.js 22 运行 `.\frontend\deploy\local.ps1 build`。

网关配置和容器管理见 [部署说明](../deploy/README.md)。
