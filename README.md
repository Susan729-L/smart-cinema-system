# 智慧影院：小组协作仓库

**展示包下载与使用：[智慧影院展示版](docs/demo-usage.md)**。从Release下载`智慧影院展示版_20261205.zip`，完整解压后运行`start-demo.bat`；账号在本机首次启动生成。源码构建另见deploy/README.md。

2026-12-05：按要求恢复成员6原界面，保留业务修复；后端已重启、8组旧测试容器已清理。参见 [恢复与清理记录](docs/original-style-20261205.md)。

本地展示整合版（2026-12-04）：PR #6与成员4最新交接已在本地合入，12部真实海报及真实看板已验收；此前仅在本地验收。详细修复、测试与展示包说明见 [本轮交付记录](docs/showcase-delivery-20261204.md)。

高并发订票与检票系统课程项目。统一部署包含 H5、认证、排期、订单、检票与后台对账，启动方式见[部署说明](deploy/README.md)。

| 路径 | 负责人 | 内容 |
| --- | --- | --- |
| frontend/ | 成员1 吕美玲 | Uni-app、ECharts、Nginx |
| backend/member2/ | 成员2 卢钰钰 | Spring Security、JUnit、Logback；认证和公共模块 |
| backend/member3/ | 成员3 蒋佳倩 | 排期、Nacos、Sentinel、ZooKeeper；已应用1.2.0安全桥 |
| backend/member4/ | 成员4 代光金 | 真实订单、Redis、RabbitMQ、读写分离 |
| backend/member5/ | 成员5 李佳颖 | 独立Shiro检票、ES、Prometheus |
| deploy/ | 成员6 林航宇 | Docker、Kubernetes、统一路由与系统验收 |

先看 [协作步骤与各人待办](docs/TEAM-WORKFLOW.md) 和 [接入差异](docs/INTEGRATION.md)。各模块保留独立父POM，根目录没有统一Maven父工程，不要在根目录直接运行mvn。

分模块构建时先在 `backend/member2` 执行 `mvn clean install`，排期用 `-Pmember2-compat`，订单用 `-Pmember2,middleware`。统一部署脚本通过 Docker 完成这些构建及 H5 编译。GitHub Actions 提供基础测试检查，跨服务验证见[接入说明](docs/INTEGRATION.md)。

仓库不提交JAR、依赖缓存、私有.env、运行日志或大体积压缩交付包。代码构建产物由Maven生成；必要真实截图/报告另行脱敏审核。

现有验证基线见docs/verification-baseline：成员二35通过/3跳过、成员三73通过、跨服务HTTP22通过。历史H2验证不代表真实订单、MySQL、Nacos、MQ、检票全链路已验收。

接口衔接修复、共享主库退款/核销互斥及检票时间窗，见 [2026-12-03修复交接](docs/interface-linkup-20261203.md)。旧卷须先备份执行增量迁移；本轮真实接口证据与历史失败记录均独立保存。
