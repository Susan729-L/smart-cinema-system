> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 数据库V3/V4迁移与复核

## 执行前

先停止业务写入/安排维护窗口，保持MySQL可用。`scripts/backup_round3.py` 用mysqldump单事务备份到项目外目录，SQL备份不作为源码提交；证据只记录路径、大小、SHA-256和复核结果。不要打印 `.env` 或把密码写进命令。

```powershell
python scripts/backup_round3.py --backup-dir '<WORKSPACE>\_local_tools\cinema-backups'
# 使用上一命令输出的报告文件名
python scripts/migrate_round3.py V3 --backup-report docs/evidence/round3/preflight-backup-日期时间.json
python scripts/migrate_round3.py V4 --backup-report docs/evidence/round3/preflight-backup-日期时间.json
```

脚本通过Docker容器环境取本地数据库密码，不回显。报告必须指向实际存在且哈希一致的备份。备份含当时业务数据，应仅本地保存；未实施对原库回滚/恢复，不把备份校验说成已完成灾难恢复演练。

新生成的preflight-backup-日期时间.json包含私有备份路径，已由.gitignore排除；保留本机供migrate_round3.py使用，不推送。需要公开审阅时另导出不同文件名的脱敏副本，不能拿脱敏占位路径报告执行真实迁移。

## 本机实际复核与迁移

2026-11-28迁移前：movie=10、hall=10、showtime=16。备份 `preflight-backup.json` 记录私有备份位置及哈希。没有超出新座位上限的影厅；发现5组旧场次不满足15分钟清场，记录ID对为(1,2)、(4,5)、(7,8)、(10,11)、(14,15)。保留原时间和业务记录，不删除或移动旧场次。

正式SQL：

- `V3__stable_seats_lifecycle.sql`：seat、稳定唯一键、影厅策略版本、sale_status/version/初始化模式/截止时间/操作字段、business_operation与operation_target、schema_migration。
- `V4__operation_results.sql`：持久保存每个操作/场次/阶段的原始回执和准备前快照。

seat字段：id BIGINT自增、hall_id、row_no、seat_no、enabled；唯一 `(hall_id,row_no,seat_no)`。seat_no为列序号，展示码由行列拼成。回填只INSERT不存在坐标，永不删旧座位或重新分配ID。当前回填182座，ID总和16653，首次和重复执行一致。电影/影厅/场次数保持10/10/16。

旧超限布局若存在会标记layout_policy_version=2，保留旧硬上限；新布局策略3限制50×50且总数<=500。存量超限厅必须先评审升级方案，不能静默删除座位。当前实际无此类超限。

旧场次统一NOT_OPEN，未标记任何正式初始化；已取消的为CLOSED。saleCutoff按5分钟回填。旧状态/订单不物理删除；后续维护仅把已经结束的SCHEDULED标FINISHED。

## 重复执行与中断

V3使用GET_LOCK防并发迁移，检查列/约束/表是否存在后执行；MySQL DDL会隐式提交，不能假装整份脚本可整体事务回滚。若中断，保留现场和错误，按相同已复核脚本继续；不要手工清空表重新跑。V4 CREATE IF NOT EXISTS。

迁移器记录SQL文件校验和到schema_migration，已应用脚本变更会拒绝执行，后续变化必须新建版本。重复执行会比较前后座位数和ID总和，防止重编号。首次/重复证据：`migration-first.json`、`migration-repeat.json`、`V4-first.json`、`V4-repeat.json`。第一次迁移是在备份后执行，不删除旧电影、影厅、场次。

全新空数据卷：Compose按01-init、02-v3、03-v4执行；这是首次建库路径。已有卷不会重新执行entrypoint，必须按上述迁移流程。新建库若需登记迁移器校验和，同样先备份再运行幂等检查；不能绕过备份检查。

## 回滚注意事项

生产式回滚需维护窗口、完整备份及两侧状态核对。出现新seatId外部引用后，不能DROP seat或重建ID；开始使用新状态后，也不能直接运行旧应用覆盖状态。优先修复前进、关闭售票、保留操作进度。不得删除已关联订单/票券/退款的业务记录。

若必须恢复旧备份，应先在独立副本验证恢复和数据差异，再由全组确认订单/退款对账与停机方案；本轮没有对原库执行恢复、删除卷或降级。座位占用showtime_seat仍不在本迁移中。

存量已INACTIVE电影的旧场次不会在迁移时偷偷触发订单退款：它们保持NOT_OPEN，待管理员在订单对接就绪后显式发起带operationId的下架协调。清场/停售配置作用于新建与修改时的规则及截止时间计算，存量时间快照不批量重写。
