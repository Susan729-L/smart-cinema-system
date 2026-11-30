# 智慧影院：小组协作仓库

课程项目：高并发订票与检票系统。当前已导入成员二1.2.0、成员三兼容副本及成员五源码；前端、真实订单和统一部署待对应成员提交。

| 路径 | 负责人 | 内容 |
| --- | --- | --- |
| frontend/ | 成员1 | Uni-app、ECharts、Nginx |
| backend/member2/ | 成员2 卢钰钰 | Spring Security、JUnit、Logback；认证和公共模块 |
| backend/member3/ | 成员3 蒋佳倩 | 排期、Nacos、Sentinel、ZooKeeper；已应用1.2.0安全桥 |
| backend/member4/ | 成员4 代光金 | 真实订单、Redis、RabbitMQ、读写分离，待提交 |
| backend/member5/ | 成员5 李佳颖 | 独立Shiro检票、ES、Prometheus |
| deploy/ | 成员6 林航宇 | Docker、Kubernetes、统一路由与系统验收，待提交 |

先看 [协作步骤与各人待办](docs/TEAM-WORKFLOW.md) 和 [接入差异](docs/INTEGRATION.md)。各模块保留独立父POM，根目录没有统一Maven父工程，不要在根目录直接运行mvn。

构建：先在 backend/member2 执行 `mvn clean install`，再在 backend/member3 执行 `mvn -Pmember2-compat clean verify`，在 backend/member5 执行 `mvn clean verify`。排期运行还需 Spring profile `member2-compat`。GitHub Actions提供本地测试检查，不代替真实中间件验收。

仓库不提交JAR、依赖缓存、私有.env、运行日志或大体积压缩交付包。代码构建产物由Maven生成；必要真实截图/报告另行脱敏审核。

现有验证基线见docs/verification-baseline：成员二35通过/3跳过、成员三73通过、跨服务HTTP22通过。历史H2验证不代表真实订单、MySQL、Nacos、MQ、检票全链路已验收。
