# 每个人接下来要做什么

## 加入私有仓库

私有仓库链接不能让未授权的人自行加入。仓库拥有者打开Settings → Collaborators（或Collaborators and teams）→ Add people，用GitHub用户名添加对应成员；对方从通知/邮箱接受邀请后才能clone。普通GitHub仓库没有“拿仓库链接自动获得写权限”的开放入口。

目前用户名未知，不自动邀请任何人。请五位成员先注册/登录GitHub，将自己的用户名发给仓库拥有者，再逐一添加；邀请码只能给已指定的账号使用。

## 第一次拿代码

安装Git、Java17、Maven3.9+；登录GitHub并接受邀请，复制本仓库Code中的HTTPS地址执行：

```powershell
git clone https://github.com/Susan729-L/smart-cinema-system.git
cd smart-cinema-system
git switch -c feat/member1-frontend # 改为你自己的分支
```

修改后：

```powershell
git add <你修改的具体路径>
git commit -m "说明本次改动"
git push -u origin HEAD
```

到GitHub提交PR，不直接往main堆未验证代码。main保护规则需要仓库拥有者在Settings→Rules/Branches根据账号计划配置；本地文档不能自动保证远程已保护。

## 逐人待办

1. 成员1：把前端源代码放frontend；完成两种登录（主业务JWT、检票Shiro cookie），传Idempotency-Key/X-Operation-Id/If-Match；与六配合路由，区分202受理与检票HTTP200的业务失败。
2. 成员2：维护backend/member2；按新增API更新安全清单/测试，协助JWT、CHECKER共享账号、日志与真实订单联调。不要将本地H2测试当全系统验收。
3. 成员3：接管backend/member3兼容副本；核对三处依赖1.2.0、安全桥与更新的兼容测试；运行真实Nacos/Sentinel/ZooKeeper演示，与四对齐座位初始化、冻结/取消/补偿协议。
4. 成员4：将真实订单源码放backend/member4；服务端查owner，完成Redis/MQ/主库事务、幂等与outbox；支付写ticket；对齐三/五的数据表与事件，再与二跑当前跳过的3项外部测试。
5. 成员5：接管backend/member5；用同一MySQL cinema_user和BCrypt12验证CHECKER；保持Shiro独立。现有本地日志副本别重复引入公共JAR。内部搜索必须加可信owner过滤后才能给普通用户用；与四对齐ticket/outbox。
6. 成员6：维护deploy、组织PR合并；配置独立端口、数据库变量、密钥、服务凭据和网络；统筹全链路/多副本验收，保存脱敏证据，负责main发布版本。

## 推荐协作顺序

先每人PR确认目录及构建 → 登录与排期 → 真实订单 → 支付与检票 → 搜索隔离 → 治理/监控/容器全链路。每次跨模块变更同时更新docs/INTEGRATION.md。完成后由成员六打明确版本tag，别每人各留一套最终ZIP覆盖仓库。
