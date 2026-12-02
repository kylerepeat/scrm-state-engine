# SCRM 可配置显式有限状态机服务（scrm-state-engine）

把「线索流转、客户跟进、企微好友状态」里大量易变的 `if-else` 沉淀为**后台可配置、版本化、带审计的显式有限状态机**。
技术栈：Java 17 + Spring Boot 3.3 + 原生 JDBC（乐观锁原子更新）+ PostgreSQL + JUnit 5。

---

## 一、它解决什么问题

| 痛点 | 本服务的机制 |
| --- | --- |
| 企微回调乱序（删好友比加好友先到） | 触发必须带**业务发生时间**，早于实例已记录时间的事件判 `STALE_OUT_OF_ORDER` 直接拦 |
| 回调重试 / 重复推送 | 按 `实例ID + 事件ID` 幂等，重复投递直接返回**首次原始结果**，不重复触发下游 |
| 并发抢改状态 | 单条 SQL 用「当前状态 + 乐观锁版本号 + 最近事件时间」做**原子条件更新**，版本不符即拒 |
| 业务规则随时变，不能写死 | 流程/状态/出边全部接口动态配置，显式白名单 `(状态,事件)→目标状态`，支持可选 SpEL 条件 |
| 改规则影响在途实例 | 每次发版生成**新版本号**，旧版永久保留；实例创建即锁定版本，老实例走旧版、新实例走新版 |
| 脏配置上线 | 发布前**静态校验**：缺初始态、重复出边、不可达孤立节点、终态回退、悬挂引用、非法 SpEL 全部拦截 |
| 欢迎语等耗时动作拖垮事务 | 状态机事务内只写 **Outbox**，提交后再异步通知，下游慢/失败不影响状态流转 |
| 出问题无法追溯 | 成功与拒绝都写**审计日志**，记录事件、前后状态、拒绝原因 |

---

## 二、数据模型（见 `src/main/resources/db/schema.sql`）

- `flow_definition` 流程定义 → `flow_version` 版本（只增不改）
- `flow_state` 状态节点（`INITIAL` / `INTERMEDIATE` / `TERMINAL`）
- `flow_transition` 白名单出边，`(flow_version_id, source_state, event_code)` 数据库层唯一
- `state_instance` 业务实例，含 `current_state` / `lock_version` / `last_event_time`，`flow_version_id` 终身不变
- `instance_event` 幂等表，`(instance_id, event_id)` 唯一
- `state_audit_log` 审计日志（append-only）
- `state_outbox` 状态变更 Outbox，供异步/CDC 投递

---

## 三、快速启动

### 方式 A：Docker 起 PostgreSQL（推荐，需要本机有 Docker）

```bash
docker compose up -d          # 启动 PG16，自动建库建表，监听 localhost:5432
mvn spring-boot:run           # 启动应用，默认连 localhost:5432/scrm_fsm
```

应用打开：<http://localhost:8080/index.html>

### 方式 B：使用已有的 PostgreSQL

修改 `src/main/resources/application.yml` 的 `spring.datasource`（url/用户名/密码），表会在启动时
由 `schema.sql` 自动创建（全部 `IF NOT EXISTS`，可重复执行、不破坏数据）。然后：

```bash
mvn spring-boot:run
```

### 方式 C：打包运行

```bash
mvn clean package -DskipTests
java -jar target/scrm-state-engine.jar
```

---

## 四、两个可视化页面

- **流程配置台** <http://localhost:8080/config.html>：维护状态节点与白名单出边、试校验、发布新版本、回看任意版本定义。页面内置「载入示例 v1」。
- **运行测试演示** <http://localhost:8080/playground.html>：一键发布示例并建实例，手动触发事件、重放测幂等，一键复现「乱序」「终态回退」，实时查看实例状态、审计流水与 Outbox。

---

## 五、核心 REST 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/flows` | 登记流程 |
| POST | `/api/flows/versions` | 静态校验通过后发布**新版本**（脏配置返回 422） |
| POST | `/api/flows/validate` | 仅试校验，不落库 |
| GET  | `/api/flows/{code}/versions` | 版本列表（旧版保留） |
| GET  | `/api/flows/{code}/versions/{v}` | 某版本完整状态机 |
| POST | `/api/instances` | 创建实例（不显式传版本则锁定最新已发布版） |
| POST | `/api/instances/{id}/events` | **触发流转**（必带 `eventId`、`eventTime`） |
| GET  | `/api/instances/{id}` | 实例当前状态/乐观锁版本/最近事件时间 |
| GET  | `/api/instances/{id}/audits` | 审计流水 |
| GET  | `/api/instances/{id}/outbox` | 该实例 Outbox |
| GET  | `/api/instances/outbox/pending` | 全局待投递 Outbox |

触发请求示例：

```json
POST /api/instances/demo-lead-001/events
{
  "eventId": "evt-1003",
  "eventCode": "DELETE_FRIEND",
  "eventTime": "2026-12-03T10:03:00",
  "payload": { "channel": "WECHAT" }
}
```

返回 `resultStatus`：`ACCEPTED`（接受）/ `REJECTED`（拒绝，带 `rejectReason`）/ `DUPLICATE`（幂等命中，回原始结果）。

拒绝原因码：`NO_WHITELIST_MATCH`、`CONDITION_NOT_MATCHED`、`STALE_OUT_OF_ORDER`、
`TERMINAL_NO_ROLLBACK`、`CONCURRENT_VERSION_CONFLICT`、`TARGET_STATE_NOT_FOUND`。

---

## 六、测试（连真实 PostgreSQL，不是 H2）

测试用 **`io.zonky.test:embedded-postgres` 启动一个独立的真实 PostgreSQL 进程**（PG 16 二进制，
本机已缓存、可离线），在其上建库建表后驱动完整 Spring 容器与真实 HTTP，覆盖真实的唯一约束、
乐观锁原子更新与事务行为。

```bash
mvn test          # 离线也可: mvn -o test
```

也可切换到外部真实库（如 docker-compose 起的库）：

```bash
mvn test -Dfsm.test.external-db=true \
  -Dspring.datasource.url=jdbc:postgresql://localhost:5432/scrm_fsm \
  -Dspring.datasource.username=scrm -Dspring.datasource.password=scrm_pwd
```

### 测试覆盖（共 31 个用例）

- **配置校验** `FlowValidationTest`：缺初始态、重复出边、孤立节点、终态回退+悬挂引用、非法 SpEL 全部拦截；失败不留半成品
- **版本隔离** `FlowVersionIsolationTest`：发 v1 建实例后再发 v2，老实例仍按 v1（v2 独有事件被白名单拒绝），新实例走 v2；版本只增不覆盖
- **乱序 + 幂等** `OutOfOrderAndIdempotencyTest`：10:03 删好友进 LOST 后，迟到的 10:02 加好友被 `STALE_OUT_OF_ORDER` 拦且不覆盖；同事件 ID 重放返回 `DUPLICATE` 且下游只通知一次；审计与库终态严丝合缝
- **终态防回退** `TerminalNoRollbackTest`
- **乐观锁并发** `OptimisticConcurrencyTest`：8 线程持同一过期快照抢改，仅 1 成功、其余 `CONCURRENT_VERSION_CONFLICT`
- **白名单 / SpEL 条件** `WhitelistAndConditionTest`
- **SpEL 安全沙箱** `ConditionEvaluatorSecurityTest`：`T(...)`、`new`、`@bean` 注入被封死
- **REST 端到端** `FsmApiIntegrationTest`：真实 HTTP 全链路、422/400/404、Outbox

---

## 七、关键设计说明

### 原子条件更新（并发与乱序的核心）

```sql
UPDATE state_instance
SET current_state = ?, lock_version = lock_version + 1,
    last_event_time = ?, last_event_id = ?, updated_at = now()
WHERE id = ?
  AND current_state = ?          -- 状态未被别人改掉
  AND lock_version = ?           -- 乐观锁版本号一致
  AND (last_event_time IS NULL OR ? >= last_event_time);  -- DB 层再挡一次过期乱序
```

影响行数为 0 即判定并发冲突/乱序并拒绝。服务层在更新前还会先做一次可读的乱序判断，给出明确原因码。

### 事务与下游解耦

`FirstEventProcessor` 在一个事务内完成「判定 → 原子更新 → 回填事件 → 审计 → Outbox」；
通知通过 `TransactionSynchronization.afterCommit` 注册，**提交后**才由独立线程池异步执行，
因此欢迎语等耗时动作既不会占用状态机事务，事务回滚时也绝不会误发。生产也可直接由独立进程
轮询/CDC 消费 `state_outbox`。

### SpEL 条件安全

条件表达式运行在加固的受限上下文：禁用类型定位（封 `T(...)`）、清空构造器/方法/Bean 解析器，
仅保留数据读取与比较；payload 为 Map，支持 `channel == 'WECHAT'` 这类直观写法。
