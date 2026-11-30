# 成员5 测试说明

## 1. 单元测试（无需外部中间件）

```bash
mvn clean verify
```

覆盖：

| 测试类 | 用例 | 断言 |
| --- | --- | --- |
| `CheckinServiceTest` | 核销成功 | 条件更新=1；写流水；写 outbox；指标 `SUCCESS` |
| `CheckinServiceTest` | 重复核销 | 条件更新=0；不写流水；`ALREADY_CHECKED_IN` |
| `CheckinServiceTest` | 未支付 / 场次不匹配 / 票券无效 | 不执行核销更新；返回对应 status |
| `CheckinConcurrencyTest` | 20 线程同时提交同一票券 | 成功 1 次、重复 19 次、流水只存 1 条 |

## 2. 外部依赖测试（默认禁用）

`ExternalBusinessTest` 标了 `@Disabled`，需要真实 MySQL/ES/RabbitMQ 与预置 PAID 票券才启用。**不要在未配置环境时删除 @Disabled 后宣称通过。**

## 3. HTTP 冒烟（真实启动 JAR）

```bash
mvn -q package -DskipTests
python scripts/smoke.py --port 18085
```

脚本会：
- 启动自己的 JAR（不连别人已启动的进程）；
- 检查未登录访问被拦截、登录、核销成功、重复核销、检索、Prometheus 指标；
- 只写红acted证据，不保存密码/token；
- 结束后只终止自己启动的子进程。

若本机没有 MySQL/ES/RabbitMQ，请用 `--spring.profiles.active=dev`（H2）运行，并在证据里注明"dev H2 演示，未验证真实中间件"。

## 4. 证据规范

见 `evidence/README.md`。硬性要求：

- 截图必须来自真实运行；不得伪造，不得编造 QPS/耗时数字。
- JUnit 报告由 `mvn verify` 生成，不要手写 XML/JSON。
- 外部集成测试未运行时，明确写"未运行/已跳过"，不要写 PASS。

## 5. 已知限制

本包没有附带构建产物、JUnit XML 或 HTTP 冒烟 JSON；这些必须在你的机器真实执行后生成。打包脚本 `scripts/package.py` 会拒绝把失败测试或未通过的冒烟结果打进交付包。
