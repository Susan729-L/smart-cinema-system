> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 第三轮数据库设计

现有MySQL仍为 `cinema_schedule`，JdbcTemplate持久层保持不变。DDL以 database/init/01-schedule.sql 与 V3/V4迁移为准，不包含订单、票券、退款或showtime_seat业务表。

| 表 | 用途与关键字段 |
| --- | --- |
| movie | 电影基础信息；ACTIVE/INACTIVE；下架不物理删除 |
| cinema | 影院基础数据 |
| hall | 行列、名称、layout_policy_version；新厅50行/50列/500座上限 |
| seat | id稳定自增；hall_id/row_no/seat_no唯一；enabled停用，不重编号 |
| showtime | status、sale_status、version、initialization_mode、initialized_version、sale_cutoff、operation_id、updated_at；原电影/影厅/时间/票价保留 |
| business_operation | operation_id主键、kind、target_id、请求payload、状态、错误、时间戳；检测ID复用不同请求 |
| operation_target | `(operation_id,showtime_id)`主键，关联本次下架/取消的目标场次 |
| operation_result | `(operation_id,showtime_id,phase)`主键，持久记录准备前快照与各阶段回执 |
| schema_migration | 版本、SQL校验和、应用时间；不自动接受已应用脚本被修改 |

```mermaid
erDiagram
    cinema ||--o{ hall : contains
    hall ||--o{ seat : owns
    movie ||--o{ showtime : screens
    hall ||--o{ showtime : schedules
    business_operation ||--o{ operation_target : targets
    showtime ||--o{ operation_target : tracked
    business_operation ||--o{ operation_result : receipts
```

showtime.operation_id逻辑指向当前协调操作；根kind区分UNLIST/CANCEL/UPDATE/INITIALIZE/OPEN。关联另一个未完成取消时，目标保留原owner operationId，根进度可通过目标引用追踪原操作，避免换ID重复退款。

initialized_version必须与当前version相同才可能售票；状态变化预留版本时先关售票。局部SQL操作在短事务中完成，外部HTTP在事务外执行。回执持久化后仍核对ID、版本、模式、数量及异常；不因对端任意宣称SUCCEEDED就标记完成。

现有影厅/电影/场次外键、名称唯一、时间索引保留；新seat为启用物理基础数据，不代表可售/空闲。管理员和内部接口读全部业务状态，公众查询额外过滤电影状态、销售状态、初始化版本和截止时间。

V3兼容旧数据：旧场次NOT_OPEN，未伪造正式初始化；超限旧布局策略2可保留，新增布局策略3受新上限约束。存量清场冲突只报告，不自动移动或删除。迁移、备份、校验和与回滚注意事项见 [database-migration.md](database-migration.md)。
