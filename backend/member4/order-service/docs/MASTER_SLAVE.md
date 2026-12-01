# MySQL 主从读写配置（P3 / 交付2）

> 成员4｜订单与并发｜v2.0 ｜ 本机 MySQL 8.4.13（`E:\Database\mysql-8.4.13-winx64`）
> **状态：✅ 已落地并验证（2026-12-01）**——主库 3306（binlog ROW/server-id=1）+ 只读副本 3307（server-id=2/read_only），异步复制双 Yes、Seconds_Behind_Source=0；读写路由代码与日志证据见 `evidence/`。

## 1. 拓扑（已实现）

```text
写 / 强一致读（支付、取消、座位可售性、超时复核、对账）
        ──────────────────────────▶  master  127.0.0.1:3306  (server-id=1, binlog=ROW)
                                            │ 异步复制（账号 repl，SOURCE_AUTO 公钥交换）
                                            ▼
展示/历史只读（座位图、订单历史）◀────  replica 127.0.0.1:3307  (server-id=2, read_only=ON)
```

## 2. 本机已执行的搭建记录（证据见 evidence/master-binlog-status.txt、replica-status.txt）

1. 主库无需改配置：`log_bin=ON`、`server_id=1`、`binlog_format=ROW`（8.4 默认，已核对）。
2. 副本数据目录 `E:\Database\mysql-replica`：`mysqld --no-defaults --initialize-insecure --datadir=... --basedir=...`。
3. 副本启动配置已固化到 `E:\Database\mysql-replica\my-replica.ini`（重启命令：`mysqld.exe --defaults-file=E:\Database\mysql-replica\my-replica.ini`）。
4. 主库复制账号：`CREATE USER 'repl'@'127.0.0.1' ...; GRANT REPLICATION SLAVE ...`。
5. 副本：`CHANGE REPLICATION SOURCE TO SOURCE_HOST='127.0.0.1', SOURCE_PORT=3306, SOURCE_USER='repl', SOURCE_PASSWORD='<实际密码>', SOURCE_LOG_FILE='binlog.000069', SOURCE_LOG_POS=158, GET_SOURCE_PUBLIC_KEY=1; START REPLICA;`
   - **坑**：`caching_sha2_password` 非 TLS 首连需公钥 → `GET_SOURCE_PUBLIC_KEY=1`（或配置 SOURCE_PUBLIC_KEY_PATH）。
   - **坑**：副本 `--initialize-insecure` 的 root 空密码与应用统一密码不一致 → `ALTER USER 'root'@'localhost' IDENTIFIED BY ...`。
6. 验证：`SHOW REPLICA STATUS` → IO=Yes、SQL=Yes、Seconds_Behind_Source=0；主库建表/写入后副本数据一致（压测时 HELD=10 同步核对通过）。

## 3. 应用侧读写路由（已实现，代码即证据）

- `DataSourceConfig`：master（3306）+ replica（3307）双 HikariCP → `AbstractRoutingDataSource`（`routingDataSource`）。
- `DataSourceRoute`：ThreadLocal 路由上下文，默认 **master**；`DataSourceRoute.replica(() -> …)` 显式声明“允许短暂延迟”的只读查询；强一致读取不切换（默认 master）。
- 审计点（P3-05）：
  - `SeatRepository.findByShowtime`（座位图）→ `DataSourceRoute.replica(...)`，日志 `read_route=replica`（DEBUG）。
  - `OrderRepository.findByOrderNo`（支付/取消/超时前加载）→ 默认 master。
  - `OrderCreationService.persistOrder`（可售性判断 `findByShowtimeAndSeatId`）→ 默认 master。
- 配置：`application-middleware.yml`（`CINEMA_MASTER_URL` / `CINEMA_REPLICA_URL` / `DB_USERNAME` / `DB_PASSWORD`；连接池 master 最大 12 / replica 最大 8，适配本机 max_connections=20）。
- 副本延迟防护（P3-09）：支付/取消/座位判断一律不读副本；仅展示类查询读副本，即使读到旧状态也不影响正确性。

## 4. 已知事项

- 主库 `max_connections=20` 偏低：my.ini 已改为 150（备份 `my.ini.bak-20261201`），**待以管理员权限重启 MySQL 服务生效**（本会话无管理员权限，错误 5）。
- 副本为进程级启动（非 Windows 服务）；后续可注册为服务或交给成员6 Docker 编排。
- 真实密码不写入 Git 文档；本机使用值见 evidence/real-stack-verification.txt（提交前请从版本库排除该文件或替换为占位）。

## 5. 环境变量清单（middleware profile）

| 变量 | 说明 |
|---|---|
| `CINEMA_MASTER_URL` | 主库 JDBC（默认 `jdbc:mysql://127.0.0.1:3306/cinema?...`） |
| `CINEMA_REPLICA_URL` | 副本 JDBC（默认 `127.0.0.1:3307`） |
| `DB_USERNAME` / `DB_PASSWORD` | 与成员2/5 同名约定 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 占座 |
| `SCHEDULE_BASE_URL` | 成员3 排期服务地址 |
| `ORDER_SERVICE_BEARER_TOKEN` / `ORDER_RECONCILE_BEARER_TOKEN` / `SCHEDULE_ORDER_BEARER_TOKEN` | 内部身份 |

