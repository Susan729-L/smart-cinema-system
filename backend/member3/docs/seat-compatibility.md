# seat 稳定 ID 兼容设计（第二轮历史方案）

第三轮已按新授权正式实施V3稳定seatId，当前实现见 database-design.md / database-migration.md；下文保留为设计历史，草案不再作为部署脚本。

当前 `GET /api/halls/{id}/seats` 返回 `{seatNo,row,number}`，按 hall 的行列实时生成；`seatNo=2-3` 只在影厅内唯一，没有独立 seatId。`GET /api/showtimes/{id}/seats` 仍为订单适配预留 501。原小组方案的 seat 是物理基础数据，showtime_seat 是某一场次的占用快照，二者不能用动态字符串相互代替。

建议排期库新增 seat：自增 BIGINT 主键稳定保留，外键 hall_id；唯一键 `(hall_id,row_no,seat_number)`；seat_no 为展示标签；enabled 标记停用。不要通过“行数×列数公式”推导 seatId，不要因改名或停用删表重建 ID。座位已有订单引用后，只允许停用，布局重构需新版本影厅或新座位集合。

兼容期物理座位 DTO 在原字段上添加 seatId、hallId、enabled，例如：

```json
{"seatId":1203,"hallId":1,"seatNo":"2-3","row":2,"number":3,"enabled":true}
```

showtime_seat 由订单模块初始化与维护，以 `(showtimeId,seatId)` 为幂等唯一键，含占用状态/版本/锁过期时间。建议场次发布后通过幂等任务拉取物理座位快照生成场次座位，失败可重试；售票开启前校验初始化完成。订单占用 DTO 草案：

```json
{"showtimeId":77,"seatId":1203,"seatNo":"2-3","status":"AVAILABLE","version":0}
```

Redis 锁、订单状态转换、原子占座和真实修复仍归订单服务；不对不同服务数据库建立跨库外键。历史订单需要保存 seatId 及座位标签快照，避免布局改名改变历史票面。

独立 SQL 草案：`database/drafts/seat_stable_id_DRAFT.sql`。它不在 MySQL entrypoint 目录映射中、不被程序执行。正式迁移前备份、核对影厅边界、双方确定 ID 类型和唯一键，再在隔离副本演练。先创建/回填/校验，再启用新 DTO 和订单适配，保留旧字段过渡；不删除现有 hall 字段或历史数据。
