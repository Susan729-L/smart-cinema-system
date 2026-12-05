# 智慧影院展示版：下载与使用

## 下载哪个文件

在[展示版发行页面](https://github.com/Susan729-L/smart-cinema-system/releases/tag/v0.4.0-demo-20261205)的Assets中下载 **智慧影院展示版_20261205.zip**，不要下载GitHub自动生成的Source code压缩包来直接启动。可同时下载同名`.zip.sha256.txt`核对文件完整性。本次仅更新名称和交付说明，沿用成员6原有界面。

此发行版是课程演示版本，包含已在本地整合的PR #6、后续退款/超时/索引修复及真实统计。它不表示这些PR已经合入main，也不表示完成生产安全或容量验收。

## 第一次运行（Windows）

1. 安装并启动Docker Desktop，使用Linux容器模式。需要WSL 2；验收机器给Docker配置8GB内存。第一次需联网拉取运行镜像，展示包不包含Docker镜像。
2. **完整解压**ZIP，打开里面的“智慧影院展示版”文件夹。不要直接在压缩软件内运行BAT。
3. 双击`start-demo.bat`，等待14项服务健康、演示电影及场次初始化。无需本机安装Java、Maven、Node或MySQL。
4. 打开 <http://127.0.0.1:8086>。
5. 用记事本打开解压目录中的`.local/试用账号.txt`，找到管理员、购票用户和检票员账号。该文件及`.env`在本机首次运行时随机生成，不会预置在ZIP中。不同机器密码不同。

启动需要数分钟。若Docker尚未启动、处于Windows容器模式或镜像下载失败，按报错修复后再次运行，不要删除数据卷。

## 建议展示顺序

1. 首页浏览12部真实海报影片，搜索或分类后选择场次。
2. 使用购票账号选座、下单、模拟支付，查看电子票和“我的订单”。
3. 使用检票员账号登录“检票管理”，输入票码核销。检票窗口是**开场前30分钟至开场后15分钟**，均按北京时间；重复核销、作废票、过早或过晚检票会拒绝。
4. 使用管理员账号查看真实运营统计和排期管理。取消未开始场次后，待支付订单取消，未核销已支付订单全额模拟退款，原票作废，历史记录保留。存在已核销票时转人工复核，不虚假宣告退款成功。

所有影片排期均为演示排期；支付和退款均为课程模拟，不发生真实扣款或转账。首页“离线演示”与在线真实接口隔离，不应把离线数据作为联调证据。

## 停止、重启与隔天展示

- 停止：双击`stop-demo.bat`，只停止本项目容器，保留数据。
- 再次启动：双击`start-demo.bat`，保留已有账号、订单和电影，不重复初始化。
- 旧排期已经过时：双击`new-session.bat`，为仍在架影片增加当前时间排期、影厅和物理座位；保留旧场次和订单。第一个演示场次约在执行后25分钟开场，便于按真实窗口检票。
- 不要执行`docker compose down -v`、删除数据卷或清空数据库。不要把运行后生成的`.env`、`.local`或数据库卷转发给别人。

## 端口与故障定位

默认网站8086、Prometheus9096、Nacos8849、Sentinel8859，均只绑定本机回环地址。同一套项目共14个容器，业务服务与数据库/中间件缺一会影响对应功能，不是14套系统。

如果网站或指标端口冲突，在解压目录用Windows PowerShell执行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\start-demo.ps1 -Port 8096 -MetricsPort 9196
```

以后普通启动和new-session会沿用已保存端口。Nacos/Sentinel端口可在首次运行生成的`.env`中调整；四个入口端口必须互不相同，范围为1至65535。若要运行另一套独立实例，请使用独立解压目录和`-Project`，避免复用账号和数据库。当前目录已初始化后禁止悄悄切换项目名。

查看状态和日志（Docker命令不在PATH时先重新打开终端）：

```powershell
docker compose --env-file .env -p cinema-showcase -f compose.yaml ps
docker compose --env-file .env -p cinema-showcase -f compose.yaml logs --tail=100 nginx auth-service schedule-service order-service checkin-service
```

改过Project时，把命令中的`cinema-showcase`替换为`.env`里的`COMPOSE_PROJECT_NAME`。截图或提交日志前隐藏密码、token和个人路径。

## 从仓库源码开发

GitHub发行附件包含已编译服务和H5，**仓库源码不包含JAR或数据库**。开发者请看[源码部署说明](../deploy/README.md)，从仓库根目录运行`deploy/start.ps1`，该流程会从源码构建，不是展示包的快速启动流程。源码空库默认不会自动填入12部演示电影，不能把两个流程混淆。

源码的`demo/start-showcase.ps1`和`demo/stop-showcase.ps1`是发行包脚本来源，在发行包根目录分别命名为`start-demo.ps1`和`stop-demo.ps1`，依赖同目录已准备好的compose.yaml和运行产物；不要直接在源码demo目录双击它们。

## 验证范围与素材

完整历史验收、失败修复及模块边界见[12月4日交付记录](showcase-delivery-20261204.md)，恢复界面及容器清理见[12月5日记录](original-style-20261205.md)，本次发布前最终复核见[发布记录](release-20261205.md)。H2回归、模拟支付和真实中间件验收分别记录，不替代真实支付、独立数据库一致性或生产压力测试。

海报来源和哈希见[素材说明](poster-sources.md)，图片仅用于课程展示，不声明为商用免版权素材。
