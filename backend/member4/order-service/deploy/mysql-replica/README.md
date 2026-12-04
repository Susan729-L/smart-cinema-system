# 只读副本搭建与复制（成员6统一部署参考）

> 来源：成员4 本机已按此流程落地并验证（主库 3306 + 副本 3307，双 Yes、延迟 0）。
> 统一部署环境（Docker/K8s）只需替换地址与初始化方式，复制逻辑一致。

## 1. 主库要求（通常已满足）

```sql
-- 主库核对（MySQL 8.4 默认开启 binlog）
SHOW VARIABLES LIKE 'log_bin';        -- ON
SHOW VARIABLES LIKE 'server_id';      -- 1
SHOW VARIABLES LIKE 'binlog_format';  -- ROW
SHOW BINARY LOG STATUS;               -- 记录 File/Position 供第3步使用
```

## 2. 初始化副本实例

```bash
mkdir -p /data/mysql-replica
mysqld --no-defaults --initialize-insecure \
  --datadir=/data/mysql-replica --basedir=/usr/local/mysql-8.4
# 以 deploy/mysql-replica/my-replica.cnf 启动（Docker 用 mysql:8.4 镜像挂载数据卷，
# 命令行为 --server-id=2 --read-only=ON --log-bin=mysql-bin）
```

## 3. 建立复制（在副本上执行）

```sql
-- 主库先创建复制账号：
CREATE USER 'repl'@'%' IDENTIFIED BY '<强随机密码>';
GRANT REPLICATION SLAVE ON *.* TO 'repl'@'%';

-- 副本：
CHANGE REPLICATION SOURCE TO
  SOURCE_HOST='<主库地址>', SOURCE_PORT=3306,
  SOURCE_USER='repl', SOURCE_PASSWORD='<强随机密码>',
  SOURCE_LOG_FILE='<第1步的 File>', SOURCE_LOG_POS=<第1步的 Position>,
  GET_SOURCE_PUBLIC_KEY=1;   -- caching_sha2 非 TLS 必填（或配置 SOURCE_PUBLIC_KEY_PATH）
START REPLICA;
SHOW REPLICA STATUS\G   -- Replica_IO_Running/SQL_Running=Yes、Seconds_Behind_Source=0
```

## 4. 应用侧接入（订单服务环境变量）

```text
CINEMA_REPLICA_URL=jdbc:mysql://<副本地址>:3307/cinema?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai
DB_USERNAME / DB_PASSWORD  与主库同账号（需有 cinema 库读权限）
```

## 5. 已知行为与故障口径

- 副本宕机：**写路径与强一致读不受影响**（全部走主库）；仅座位图/订单列表等展示查询报错，副本恢复后自动可用（Hikari 重连）。如需自动降级到主库，由全组决定后加 fallback。
- 复制延迟：状态转换类判断（支付/取消/座位可售性/超时复核）一律读主库，不受延迟影响（P3-09）。
- 主库 DDL 变更自动复制（binlog ROW）；副本只读（read-only=ON），不存在双写风险。

## 6. 验证清单（统一部署验收用）

```sql
-- 主库写入后副本核对
-- master: INSERT INTO cinema.orders(...) ...
-- replica: SELECT COUNT(*) FROM cinema.orders;
SHOW REPLICA STATUS\G        -- 双 Yes + Seconds_Behind_Source=0
```

订单服务日志（`edu.cinema.order.config.DataSourceRoute` DEBUG）：座位图/列表查询出现 `read_route=replica`，支付/取消/建单路径无该日志。
