# 本目录是成员三安全兼容副本（成员二1.2.0）

请先读 ../member2/docs/MEMBER3-ALIGNMENT.md 和 ../00-START-HERE.txt。先安装成员二，再用 -Pmember2-compat 构建；运行也要启用同名Spring profile。已升级三个可选公共依赖、增加受控内部身份桥、更新旧阻塞测试。原README下文及历史evidence保留作来源记录，其中旧版本/阻塞结论不代表本副本当前结果。校验以组合根目录SHA256SUMS.txt为准，原始成员三清单不适用于改过的副本。

# 成员3独立源码交付 v1.0.0

Java17、Maven3.9.x、Python3（仅标准库）、Docker Desktop Linux容器。三个模块均以本目录pom.xml为父工程。默认构建无需成员2/4/5源码，不含预编译JAR、私有.env或Maven缓存。

在解压出的member3目录执行：

```powershell
mvn clean verify
python scripts/test_summary.py
python scripts/setup_env.py --project-name member3-demo --port-offset 30000
docker compose --profile apps up -d --build --wait
python scripts/smoke.py --output evidence/smoke-new.json
python scripts/measure_sentinel.py --count 20 --workers 20
docker compose --profile apps stop
```

setup_env不会覆盖已有.env。偏移30000时排期38081、消费者38082、协调器38083/38084、MySQL33306、Nacos38848、Sentinel38858、ZooKeeper32181。已有服务占用这些端口时选择其他合法偏移；所有脚本自动读.env。只停止本项目，不使用down -v。

Compose是显式隔离开发演示：所有宿主机端口绑定127.0.0.1，排期管理入口开启开发开关。直接Java运行默认管理关闭。正式部署须使用真实认证和独立服务凭据，由成员6统一；当前可选成员2实验存在已验证阻塞。

独立Mock与故障演示（会改变本项目测试数据及短暂停止本项目实例）：

```powershell
docker compose -f docker-compose.yml -f compose.mock.yml -f compose.round3-mock.yml --profile apps --profile mock up -d --build --wait
python scripts/round3_acceptance.py
python scripts/member3_acceptance.py --output evidence/member3-business-new.json
python scripts/round3_restart_replay.py
python scripts/round3_nacos_orders.py
docker compose -f docker-compose.yml -f compose.dual.yml -f compose.mock.yml --profile apps --profile dual --profile mock up -d --build --wait
python scripts/round2_acceptance.py nacos
python scripts/round2_acceptance.py dashboard
python scripts/round2_acceptance.py mock
# 将自己的.env中的CONSUMER_PROFILES改为governance-demo后重建consumer，才有实验资源
docker compose --profile apps up -d --no-deps consumer
python scripts/round2_acceptance.py circuit
docker compose -f docker-compose.yml -f compose.dual.yml -f compose.mock.yml --profile apps --profile dual --profile mock stop
```

三项技术的默认配置见docs/nacos.md、sentinel.md、zookeeper.md；本轮详细规则优先看[完整文档](docs/member3/成员3_完整技术与交接文档.md)及[简明交接](docs/member3/3其他组员_使用与统一集成说明.txt)。旧docs中的backend路径只指公共仓库；本ZIP用mvn clean verify，Docker的JAR_FILE已仅在交付副本中改为根模块路径。

可选真实安全实验不是完整正式集成。需从公共仓库取得审查基线92a81332efddf3e2b8fde1255372bffcd6eb8987的真实backend/member2，先mvn -f backend/member2/pom.xml clean install（构建其1.0.0父POM、observability、security及auth），再在本目录mvn -Pmember2-compat clean verify。运行还需spring.profiles.active=member2-compat及私有JWT_SECRET等配置。依赖未安装时仅可选构建失败，默认构建不受影响。不要将此实验部署成全组正式环境。

SHA256SUMS.txt覆盖包内全部文件（自身除外）；可从公共仓库运行python scripts/package_member3.py --verify delivery/member3-team-handoff-v1.0.0.zip验证。包内没有其他成员实现。evidence目录由运行脚本按需创建，历史脱敏证据在docs/evidence；真实订单、正式退款、用户前端与最终集成不在此包范围内。
