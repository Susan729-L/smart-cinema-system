# 恢复原界面与重启清理记录（2026-12-05）

按用户要求恢复成员6的2053e15原界面：灰白底、红色按钮、原首页横幅和电影卡片、原页面导航。购票/订单/登录/检票/选座/场次页恢复原 scoped CSS；运营看板恢复原卡片、字体和配色，保留后补的真实统计数据。新排期管理页沿用原配色。12部真实海报及已完成的退款票作废、检票时间窗、认证和API修复均保留。绿色全局主题不再导入，未上传远端。

电脑重启后已启动既有cinema-showcase项目，14项服务健康。由于演示排期跨天，使用既有start-demo.ps1 -NoOpen -NewSession补2026-12-05排期，保留账号、5笔订单及历史票券。没有清空或替换数据库卷。

清理前Docker Desktop的9组是多轮课程验收遗留的Compose项目，不是9个新功能。仅保留cinema-showcase；删除8组已停止的旧项目共77个容器。50个原有数据卷全部保留，镜像未删除；旧源码和历史证据未删除。为避免误删业务数据，本轮不执行volume prune/system prune或down -v。清理前已在本机私有工具目录保留Compose来源、挂载清单与每个容器末1000行日志；对外交付仅附无凭据的清理结果。

当前保留14个容器：认证、排期、订单、检票、协调器、Nginx，以及MySQL、Redis、RabbitMQ、Elasticsearch、ZooKeeper、Nacos、Sentinel Dashboard、Prometheus。它们共同支持当前展示链路，属于同一个项目。

## 本轮验证

- npm test：5通过、0失败；npm run build:h5：构建成功。
- 用现有数据卷真实复测15项：14服务健康、仅剩当前项目、77旧容器移除、50卷保留、原管理员/购票账号登录、12影片及本地海报、当日3场排期、40稳定ID座位、5笔历史订单、匿名401、越权403、真实统计、网站首页。
- 浏览器刷新后确认原首页布局恢复，并打开真实场次页，见2026-12-05的3场排期，最后停留首页。
- 本轮只改界面，无后端Java修改；没有重跑上轮182项后端通过/4项跳过和41项业务验收。它们仍作为2026-12-04历史结果保留，不能冒充本轮新跑。此次新增证据位于docs/evidence/original-style-20261205。

执行命令：先以Windows PowerShell5.1执行start-demo.ps1 -NoOpen -NewSession；前端在source/frontend执行npm test和npm run build:h5；构建H5替换web后执行docker compose --env-file .env -p cinema-showcase -f compose.yaml up -d --no-deps --build --wait nginx。清理使用docker inspect核对项目/状态/挂载后逐个docker rm，仅删除停止容器，不加-f/-v。

## 展示交付

请使用智慧影院展示版_原界面_20261205.zip，替代上一版绿色设计包；上一版ZIP保留作为历史，本地不再使用其界面。新包使用同一套已验收JAR，仅更新H5、对应源码、说明和本轮证据。解压后启动Docker Desktop，双击start-demo.bat。初次运行需联网；随机账号在收件人机器首次启动生成的.local/试用账号.txt。支付和退款均为课程模拟。

本机访问http://127.0.0.1:8086，账号文件仍在展示交付_20261204/本机演示运行/智慧影院展示版/.local/试用账号.txt。本包不含.env、.local、真实密码/token、target、node_modules、依赖/工具缓存或数据库备份。PR6仍已在本地整合，远端合并状态没有改变。
