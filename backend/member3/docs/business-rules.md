> 第四阶段公共工程说明（2026-11-28）：当前模块位于 `backend/`，构建使用 `mvn clean verify`；初始化脚本为 `database/init/01-schedule.sql`，Dockerfile位于 `deploy/docker/`。第三轮历史验收结论保留，实际新工程验证见 [test-record.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/test-record.md)，协作入口见 [development-guide.md](https://github.com/jiaqianjiaqianjiang-svg/smart-cinema-system/blob/feat/jjq-schedule/docs/development-guide.md)。正式订单/认证/检票尚未集成。

# 第三轮业务规则

## 配置及数据归属

`BusinessRules`默认：行50、列50、总座位500、片长600分钟、清场15分钟、开场前5分钟停售、Asia/Shanghai。对应 `cinema.rules.max-rows/max-columns/max-seats/max-duration/clearance-minutes/stop-sale-minutes/zone`，环境变量可用Spring规范映射。安全硬上限由DTO和数据库共同约束，配置可收紧，不能直接放宽超过数据库边界；清场/停售允许按课程实验调整。

seat由排期管理：稳定自增ID，影厅/行/列唯一。创建影厅在同一数据库事务生成座位；无关联记录的布局变更仅停用超出布局的座位，重用原坐标ID、新增缺失坐标，不物理删除。已有任意场次记录时继续采用保守规则，禁止直接改布局，至少覆盖“有效场次禁止破坏”的要求。showtime_seat、Redis锁、占用、订单、支付、票券和真实修复均归订单模块。

## 场次与销售状态

业务状态 SCHEDULED → CANCELLING → CANCELLED；已结束正常场次由维护任务转FINISHED。销售状态独立为 NOT_OPEN、OPEN、CLOSED。新建只设NOT_OPEN，不虚构座位初始化。

初始化记录 mode=NONE/MOCK/FORMAL 与 initializedVersion；仅数量和版本匹配的成功回执才记录初始化。MOCK需显式允许，仍标记MOCK。初始化后仍需单独开放售票；开放前校验电影有效、尚未停售、版本和初始化有效，再协调解冻。未配置订单适配器时initialize失败，场次保持不可售。

现有初始化流程先预留operationId/版本并关闭销售，再调用订单freeze/initialize。因此未连接适配器而失败后为CLOSED、mode仍NONE；不是自动回退新建时的NOT_OPEN。应查询最新version和操作进度，接入适配器后按原operationId重试，不得绕过初始化开售。

公众可售查询要求：电影ACTIVE、场次SCHEDULED、saleStatus=OPEN、初始化版本有效、模式获当前环境允许、now < saleCutoff。管理员/内部保留全部状态和历史。精确停售由查询和订单创建检查保证；维护任务默认每60秒将到停售时间的OPEN场次关闭，并将已结束场次标FINISHED。维护不更改历史订单或票券。

同影厅冲突范围包含SCHEDULED与CANCELLING。使用电影/影厅行锁、READ_COMMITTED及 `[start,end)` 加清场缓冲校验。前场12:00结束，后场最早12:15开始。历史已存在的相邻场次不被自动移动，修改/新建必须满足当前规则。

## 电影立即下架

与第二轮“仅隐藏”定义不同，本轮按明确新需求：先把电影改INACTIVE，禁止新排期；将所有尚未开始的有效场次在本地事务内关闭售票、递增版本并记CANCELLING和根operationId。已开始/已结束记录保留，不碰其历史订单。

事务提交后调用订单冻结和取消，网络调用不长期占用MySQL事务。每个阶段有稳定ID；成功取消要求全部相关订单处理完成、无未完成数量和异常，才改CANCELLED。失败保留CANCELLING/CLOSED和错误信息，返回202及操作进度入口，不声称已经退款。

重复同根ID恢复原操作；不同请求内容复用ID为409。重复已取消/已退款订单由订单端幂等跳过。已核销异常进MANUAL_REVIEW，自动补偿不擅自处理，需组员/管理员核对。

## 修改规则

仅未开场SCHEDULED场次允许走修改流程。先本地CLOSED并预留版本，再冻结订单销售门。返回任何待支付/已支付（包含异常已核销）订单数时禁止改电影、影厅、开始时间、价格；保持冻结，走取消原场次、模拟退款、创建新场次。拒绝后不自动恢复不确定的销售状态。

无订单时才重新做电影状态和清场校验并写新字段，清除旧初始化有效性，再按新物理座位和版本初始化。原本OPEN且仍符合条件的才解冻恢复OPEN，否则NOT_OPEN。中间失败保持不可售，可按同ID重试修改；取消可以取代未完成修改，并把原操作记SUPERSEDED。已开场、CANCELLING、CANCELLED、FINISHED禁止普通修改。

版本是状态预留和过期请求检测工具。真实订单创建与修改的竞争必须落实 integration-contract.md 的主库行锁或独立库冻结协议，个人模块未声称已验证跨服务强一致性。

## 模拟取消与退款

独立 `mock-orders` profile中演示：PENDING→CANCELLED、释放模拟座位；PAID未核销→REFUNDED，退款金额等于该订单的paidAmount快照，票券VOID、座位AVAILABLE；已有CANCELLED/REFUNDED不增加效果。已核销返回异常，不擅自退款。阶段成功结果按ID缓存，重复回执可返回原计数，累计效果不增加。

Mock使用同步内存临界区计算，不是完整订单系统。重启会丢模拟订单和幂等缓存，不能把它当正式金融持久化设施。排期本地操作和回执持久存MySQL；正式订单仍必须实现事务性取消、退款、券作废及持久幂等。

## Leader补偿

默认补偿关闭；实验覆盖文件才启用。Leader列出超过重试年龄（默认30秒，实验1秒）的待取消根ID，先查询本地进度，再调用同ID重试；排期查询订单阶段回执，必要时重发同阶段ID。Follower不主动调用，连接丢失或领导权丢失后不再发起下一个任务。已经发送的HTTP请求可能继续完成，其安全依赖订单端事务与幂等，而不是ZooKeeper撤销请求。
