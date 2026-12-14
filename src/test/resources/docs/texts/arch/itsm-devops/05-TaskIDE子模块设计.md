# TaskIDE 子模块设计文档

> **所属**：ITSM 企业服务集成架构设计 · 子模块
> **返回**：[README 索引](./README.md)
> **配套**：[01 流程内核契约](./01-流程内核契约.md)｜[02 完整架构・表单与DevOps](./02-完整架构-表单与DevOps.md)｜[03 附录与补充骨架](./03-附录与补充骨架.md)｜[04 SSR 运行时与 git 版本模型](./04-SSR运行时与git版本模型.md)
> **定位**：TaskIDE 是 Task 的**集成工作台**——一个 SPA，运行在 SSR 内存工作区之上，通过终端插件调平台服务；TaskUI 是它的后台核心组件，负责 SSR 内存与 git 的同步。本文不改 `01` 任何契约语义，只定义 TaskIDE 子模块的边界、实体与流程。
> **状态**：TaskIDE 子模块设计基线（与 01~04 配套；SSR/git 语义以 04 为准）

---

## 目录

- [一、总体定位](#一总体定位)
- [二、核心分层：核与壳](#二核心分层核与壳)
- [三、领域模型](#三领域模型)
- [四、SSR 存储模型：业务结构 + 回执索引](#四ssr-存储模型业务结构--回执索引)
- [五、终端插件模型](#五终端插件模型)
- [六、渲染链路：JSON Document + 绘图算法](#六渲染链路json-document--绘图算法)
- [七、表达式体系与 details 分章节](#七表达式体系与-details-分章节)
- [八、待办浏览器：Todos / Dones](#八待办浏览器todos--dones)
- [九、平台服务调用](#九平台服务调用)
- [十、生命周期与关键链路](#十生命周期与关键链路)
- [十一、关键 API](#十一关键-api)
- [十二、架构约束与禁止项](#十二架构约束与禁止项)
- [十三、风险与待确认项](#十三风险与待确认项)

---

## 一、总体定位

**TaskIDE = 一个 Task 的集成工作台（SPA）**，运行在 SSR 内存工作区之上。

> **TaskIDE 本质上是一个 Excel**：工作簿 = SSR，Sheet = 终端，单元格 = 字段，公式 = 表达式，`#N/A` = 求值失败标记，模板 = 单据模板，宏 = 平台服务。

**核心跃迁**：传统 BPMN 的 Task 是“流程的叶子节点”，只能完成/不完成。TaskIDE 的 Task 是**“流程节点 + 工作台”**——能在 Task 里调平台服务（Rollback、Recovery）、共享 SSR、启动高级流程。**能调服务，才是 IDE**。

**命名**：SpaTask = SPA（形态）+ Task（粒度）——一个 Task 一个 SPA 实例，Task 激活时启动，Task 完成时销毁。

---

## 二、核心分层：核与壳

| | **TaskUI（核 / 后台）** | **TaskIDE（壳 / 前端）** |
|---|---|---|
| 定位 | 平台核心组件，TaskIDE 的“文件系统 + 渲染引擎” | 终端界面，SPA |
| 职责 | SSR 内存与 git 同步（物化/落盘/封卷/回收/恢复）+ 渲染执行 + 服务编排入口 | 终端插件加载、用户交互、调平台服务、显示回执 |
| 复杂度 | **保持简单**（职责清单固定，接口少而稳定） | **可以很复杂**（终端插件、界面布局、服务组合） |
| 不碰 | 界面渲染、用户交互、终端布局 | git、Redis、封卷逻辑 |
| 状态 | 无状态、可水平扩（状态在 Redis/Mongo/git） | 交互状态在前端，现场状态在 SSR |

**边界原则**：

- **TaskIDE 的复杂度不能倒逼 TaskUI 改接口**——TaskUI 的接口是契约，不是可协商的；
- **TaskUI 不感知业务**——不知道 Task 是财务变更还是运维变更，只管同步；
- **TaskIDE 调服务经 TaskUI 转发**——治理逻辑（权限、幂等、审计、重试）收敛在 TaskUI。

---

## 三、领域模型

### 3.1 TaskIDE 外壳

```
TaskIDE 外壳（常驻 SPA 容器）
  ├─ Todolist Explorer（Todos + Dones 双列表，切换器）
  └─ 当前挂载的 SSR 工作区（单例，同一时刻只挂一个）
```

### 3.2 SSR（Task 级内存工作区）

```
SSR
  ├─ bizStructure（业务结构：facet_schema + renderPolicy 合成）
  ├─ callbackIndex（执行回执索引：谁写的、什么时候、结果）
  ├─ resourceIndex（资源索引：脚本/配置/审批/日志的指针）
  ├─ terminals（终端列表：按需开）
  └─ doneRef（完成后的 commitId 指针，供 Dones 用）
```

### 3.3 Terminal（终端，SSR 子资源）

```json
{
  "terminalId": "t-001",
  "taskId": "task-001",
  "terminalType": "ops | business | verify | rollback",
  "sessionId": "sess-001",
  "permissions": ["jump-host:access", "rollback:invoke"],
  "resources": ["ci-item-001"],
  "status": "active | closed",
  "openedAt": "...",
  "expireAt": "..."
}
```

> 终端是**权限的载体**，不是页面的容器。权限在终端上，不在用户上——同一用户在不同终端有不同权限。

### 3.4 TodoRecord / DoneRecord

```json
// todo_task（待办）
{ "taskId": "...", "executionId": "...", "activityId": "...", "bizRef": "...", "ssrRef": "ssr://exec-{executionId}/", "taskTag": "task/task-001" }

// done_record（已办，轻量指针）
{
  "taskId": "...",
  "executionId": "...",        // SSR 持久键 = executionId(分支)
  "taskTag": "task/task-001",  // taskId = 分支标签,指向下面 commitId
  "commitId": "...",           // taskTag 解析到的 SSR commitId(封卷产生)
  "doneType": "completed | aborted | rolled_back",
  "doneAt": "...",
  "title": "..."
}
```

> **Dones 绑 taskTag(→commitId)，不挂载 SSR**——按 commitId 读 git 快照，天然只读。**executionId=分支键、taskId=分支标签(tag)、commitId=标签指向的不可变坐标**（见 04 §3.1）。

---

## 四、SSR 存储模型：业务结构 + 回执索引

**SSR 不存业务数据本体**，存的是**业务结构 + 执行回执索引 + 资源索引**。

| 存什么 | 说明 | 在哪 |
|---|---|---|
| **业务结构** | `facet_schema` + `renderPolicy` 合成（字段、sysid、类型、读写权） | SSR |
| **回执索引** | `{msgId, sysid, documentId, result, timestamp}` | SSR |
| **资源索引** | 脚本、配置项、审批、日志的指针（`ciId + commitId`） | SSR |
| **业务数据本体** | 入库单、资产确认凭证等 | **子系统业务库**（不在 SSR） |
| **主数据** | 产品、供应商、客户、伙伴 | **CMDB**（可复用资产，进 CI） |
| **单据模板** | 绘图算法（`document_template` CI） | **CMDB** |

**三层关系**：

```
模板（CMDB）→ 回执索引（SSR，存 documentId）→ 本体（子系统业务库）
```

**回执索引是“业务数据在哪的地图”**——SSR 存 `documentId=WH-IN-001`，TaskIDE 拿这个 ID 去仓库系统要渲染结果。

> **与 04 的口径对齐**：04 中 SSR=git 分支（锚定 executionId）的**持久化真相源**，本文 SSR=Task 级**内存工作区**；两者是同一 SSR 的“内存态 / 持久态”两面——TaskUI 负责二者同步（物化=git→内存，封卷=内存→git commit）。本文“SSR 不存业务数据本体”与 04“值 slices 进 git”不冲突：进 git 的是**回执索引 + 业务结构**，业务数据本体仍在子系统库。
>
> **键与标签**：**executionId = 分支（持久键），taskId = 分支上的标签(tag)**。SSR 键、API 路径均以 `executionId` 为分支定位，taskId 作为 tag 指向分支上某 commit（见 04 §3.1）。故本文 `ssr://exec-{executionId}/`、API `/taskui/ssr/{executionId}/...?tag={taskId}`；Dones 绑 tag、读时解析为 commitId。一个 execution 生命周期内多个串行 Task = 一条分支上顺序多个 tag，不新建分支；会签多实例派生子 execution = 子分支，tag 打在子分支上。Terminal 等子资源仍可按 taskId 归类（tag 语义）。

---

## 五、终端插件模型

### 5.1 插件接口

```typescript
interface TerminalPlugin {
  type: string;                          // ops / business / verify / rollback
  init(context: TaskContext): void;      // 初始化，拿 Task 上下文
  render(container: HTMLElement): void;  // 渲染到容器
  onCallback(result: CallbackResult): void;
  dispose(): void;                       // 销毁，释放权限和资源
}
```

**可插拔**：新增终端类型不改 TaskIDE 核心，只需注册插件 + 在 SSR 的 Terminal 列表声明。

### 5.2 终端类型

| 类型 | 用途 | 权限来源 | 资源 |
|---|---|---|---|
| **ops** | 运维上机执行变更 | 跳板机权限（`GrantTerminalAccess`） | 变更资源（`StageCIResources`） |
| **business** | 嵌入财务/仓库模块界面 | 业务系统权限（按角色） | 业务模块 UI + API |
| **verify** | 跑验证脚本 | 服务账号 | 验证脚本 + 目标环境 |
| **rollback** | 调 Rollback 服务 | `ROLLBACK_ADMIN` | CMDB 版本坐标 |

**布局可配置**：SSR 的 Terminal 列表带 `layout` 字段（`position / size`），TaskIDE 按配置渲染。

---

## 六、渲染链路：JSON Document + 绘图算法

### 6.1 分工

| 角色 | 做什么 | 不做什么 |
|---|---|---|
| **子系统** | 取业务数据 + 引用 CMDB 主数据 + 匹配模板 → 返回 **JSON document** | 不渲染页面 |
| **TaskUI** | 取模板 + 执行绘图算法 + 渲染页面 | 不取业务数据 |
| **TaskIDE** | 显示页面 | 不取数、不渲染 |
| **CMDB** | 存单据模板 + 主数据 | 不渲染、不取业务数据 |

**一句话**：子系统是“数据提供者”，TaskUI 是“渲染引擎”，TaskIDE 是“显示器”。

### 6.2 JSON Document 形态

子系统返回**匹配好的 data + templateRef**（不返回 dataSchema）：

```json
{
  "documentId": "WH-IN-001",
  "documentType": "inbound_order",
  "templateRef": {
    "templateId": "tpl-inbound-001",
    "version": 3,
    "git_url": "...",
    "commitId": "..."
  },
  "data": {
    "wh.receiveNo": "WH-001",
    "shelf.no": "A-01",
    "lines": [
      { "product.code": "SKU-001", "product.qty": 10, "product.name": "螺丝" }
    ]
  }
}
```

### 6.3 扁平 + 嵌套混合

- **简单单据** → 扁平键值（`product.code / product.qty`）；
- **带明细/多层级** → 嵌套结构（`{header, lines: [...]}`）；
- **统一渲染**：模板字段带 `path`，渲染时按 `path` 取值，格式差异被 `path` 吸收；
- **判断权**：子系统决定用扁平还是嵌套（业务知识在子系统）。

### 6.4 `facet_schema` 是数据端口，不是字段全集

**ITSM 只交换“最少够用”的变量**（如入库单只要 `user.id / product.code / product.qty / shelf.no`）；补全字段（厂家、型号、电话、入库时间）由子系统自己检索。**单据的完整字段集在模板里，不在 `facet_schema` 里**。

---

## 七、表达式体系与 details 分章节

### 7.1 `details` 分章节（结构化文档块）

```json
{
  "id": "supplier.id",
  "name": "供应商",
  "type": "string",
  "sysid": "wh-system",
  "details": {
    "description": "供应商编码",
    "enumExpression": "${CI_CRM_SUPPLIERS}",
    "labelExpression": "${supplier.name}",
    "structure": { "type": "object", "properties": { ... } },
    "validation": "must be in ${CI_CRM_SUPPLIERS}",
    "example": "SUP-001",
    "hint": "从 CRM 供应商资产中选择"
  }
}
```

**模板 IDE 自动补全靠 `facet_schema` + `details` 分章节**（不需要 `dataSchema`）：

| 补全类型 | 取哪个章节 |
|---|---|
| 字段名补全 | `facet_schema` 的 `id` 前缀匹配 |
| 字段描述 | `details.description` |
| 嵌套结构 | `details.structure` |
| 枚举值 | `details.enum` / `enumExpression` |
| 校验规则 | `details.validation` |
| 示例值 | `details.example` |

### 7.2 表达式：运行时求值

`${CI_CRM_SUPPLIERS}` 是 **CI 引用表达式**——运行时去 CMDB 查 `CI_CRM_SUPPLIERS`，返回供应商列表。

**求值时机**：

| 时机 | 求值者 | 用途 |
|---|---|---|
| 模板设计时 | 模板 IDE | 自动补全 |
| 单据渲染时 | TaskUI | 取名称（`labelExpression`） |
| 数据校验时 | TaskUI / 子系统 | 校验合法性 |

**缓存 + 权限**：表达式结果缓存、CMDB 变更时失效、求值带用户权限上下文。

### 7.3 求值失败：像 Excel 的 `#N/A` / `#ERROR` 标记

**不静默降级，显式标记**：

| 错误码 | 含义 |
|---|---|
| `#N/A` | 引用的 CI 不存在 |
| `#ERROR` | 求值异常 |
| `#REF!` | 引用失效（CI 被删） |
| `#VALUE!` | 类型不符 |
| `#PERM!` | 无权限 |
| `#TIMEOUT` | 求值超时 |

**页面标记带“错误码 + 原因 + 建议”**；**不阻塞渲染**（局部错误，局部标记）；**可追溯**（表达式、求值时间、求值者）；**允许手动重试，不自动重试**（避免雪崩）。

---

## 八、待办浏览器：Todos / Dones

### 8.1 双列表

| | Todos | Dones |
|---|---|---|
| 内容 | 待处理的 Task | 已处理的 Task |
| SSR 状态 | 激活中、可读写 | 已封卷、只读 |
| 挂载语义 | 挂载活的 SSR（可操作） | 按 commitId 读 git 快照（只读） |
| 生命周期 | Task 未完成 | Task 已完成 |

### 8.2 切换语义

**单工作区，可切换**（不是多工作区并行）：

```
点 Todos 里的待办 → 卸载当前 SSR → 挂载新 SSR
点 Dones 里的已办 → 卸载当前 → 按 commitId 读历史快照
```

**切换规则**：
- **不销毁旧 SSR**（还在 Redis，切回来重挂）；
- **未保存操作提示确认 + 自动保存草稿**；
- **终端会话保持不关闭**（会话是跳板机资源，有时效）；
- **Dones 的 commitId 必须记录**（用户提交时封卷产生）；
- **`aborted` 也封卷**（Dones 总有现场可看）；
- **Dones 保留 N 天 + 归档**；支持“基于历史快照复制为新待办”。

### 8.3 TaskIDE 不打开多个待办

**一个待办一个 TaskIDE 实例，处理完即关**。多待办“不可以、也没有必要”——用户一次处理一个待办，切换是秒级的（SSR 在 Redis，挂载很快）。

---

## 九、平台服务调用

### 9.1 服务清单

| 服务 | 用途 | 调用方 |
|---|---|---|
| `Rollback` | 切流量/重拉 shadow 回滚 | Incident / 运维 / 监控 |
| `Recovery` | Incident 处置（回滚/修复/阻断/接受） | Incident |
| `GrantTerminalAccess` | 开跳板机终端权限 | ops 终端 |
| `StageCIResources` | 物化 CI 资源到目标目录 | ops 终端 |
| `SwitchTraffic` | 切流量（正向/回滚方向） | Rollback / 变更流程 |
| `SearchResource` / `StatResource` | SSR 检索与统计 | TaskIDE 资源面板 |

### 9.2 Rollback 作为“动态申请的服务”

**不是流程里画死的分支，是 ITSM 提供的能力**——Incident、运维、监控都能申请，ITSM 统一校验权限、shadow 状态、通道可用性。

**入参**：`{taskId, targetVersion, scope, reason, applicant, source}`
**校验**：权限、shadow 在保留期、切换通道可用、幂等
**回执**：`{rollback.status, rollback.method, rollback.from/to, rollback.at, rollback.duration}`

**`method`**：`traffic_switch`（秒级）/ `reprovision_then_switch`（降级，shadow 已回收）
**自动回滚**：`source=MONITOR` 走“前置检查 + 短确认窗口”半自动模式。

### 9.3 Task 可以启动高级流程

传统 BPMN 的 Task 不能启动子流程；TaskIDE 的 Task **可以**（`callableSubProcess=true`，完成条件 = 子流程结束 + 回执到了）。Rollback 是第一个“服务化的高级流程”——结合当前 Task 所在位置，从 CMDB 取变更前版本，用 **git revert** 生成撤销 commit（不改写历史）。

---

## 十、生命周期与关键链路

### 10.1 TaskIDE 启动（类 Eclipse 选择工作区）

```
用户点待办（todo_task）
  → TaskIDE 启动（SPA 加载）
  → 自动绑定 todo_task 的 SSR（待办 = workspace 入口，点即绑）
  → TaskUI 挂载 SSR（物化，返回挂载点 ssr://exec-{executionId}/，taskId 作为分支 tag 定位）
  → 加载终端插件，渲染工作区
```

### 10.2 完整链路

```
Task 激活
  → TaskUI 物化（git → SSR 内存，异步 + 状态标记 initializing → ready）
  → TaskIDE 启动，挂载 SSR
  → 终端插件加载（ops / business / verify）
  → 用户操作（填表、开终端、调 Rollback）
  → 回执落盘（TaskUI 增量同步）
  → Task 完成
      ├ complete（UEL 判定）
      ├ TaskUI 封卷（SSR 内存 → git commit，异步 + 重试，失败进 DLQ）
      ├ done_record 写入（commitId 指针）
      └ 内存回收（封卷 → 归档 → 释放权限 → 清理内存，顺序不能乱）
```

### 10.3 变更流程与 Incident 流程的边界

- **变更流程**终态：`completed`（走完，验证失败触发 Incident）/ `aborted`（主动放弃）；
- **Incident 流程**处置：`Recovery`（`recovered`，含 `traffic_switch / reprovision / compensate / repair / block / accept`）；
- **运维主动放弃 ≠ 回滚**——放弃是变更流程的 `aborted`，回滚是 Incident 的 `Recovery` 手段；
- **Incident 触发是“有负面后果需要处置”**，不是“验证失败”一个字段——统一 `INCIDENT_REPORT` 入口（`source=VERIFY_SCRIPT / MONITOR / OPERATOR / SECURITY / DEPENDENCY`）。

### 10.4 回滚 = git revert + 切流量

- **pre-change commit** = 上一次变更结束流程写进 CMDB 的 commit（commit 链首尾相接，不需要单独拍快照）；
- **“写 CMDB”是变更结束流程的必经节点，不能失败**（否则 commit 链断、回滚失灵）；
- **回滚验证** = 状态比对（不是跑变更验证脚本）；
- **git checkout 只回滚配置/声明，数据类变更走 `COMPENSATE_EVENT`**；
- **一秒回滚** = 锁机 + 开 shadow（ITSM+CMDB 完成）→ 验证通过切流量 → 出问题切流量回 shadow；
- **“一秒回滚”只适用于无状态变更**（有状态变更需数据迁移）。

---

## 十一、关键 API

| # | 方法 & 路径 | 用途 | 鉴权 |
|---|---|---|---|
| 1 | `GET /taskui/ssr/{executionId}/snapshot?tag={taskId}` | 挂载活的 SSR（executionId 定位分支，taskId 作 tag 定位当前 Task） | 用户有 Task 权限 |
| 2 | `GET /taskui/ssr/history?commitId=xxx` | 读历史快照（Dones 用，只读；commitId 由 taskTag 解析） | 用户有 Task 权限 |
| 3 | `POST /taskui/ssr/{executionId}/sync` | 回执落盘 | 内部 |
| 4 | `POST /taskui/ssr/{executionId}/seal` | 封卷（内存 → git 分支 commit，打 task tag） | 内部 |
| 5 | `POST /taskui/service/{serviceName}/invoke` | 调平台服务（经 TaskUI 转发） | 终端类型 + 用户角色 + Task 状态三层校验 |
| 6 | `POST /taskui/document/render` | 渲染 JSON document | 内部 |
| 7 | `GET /{sysid}/document/{documentId}` | 子系统返回 JSON document | 内部 |
| 8 | `POST /rollback/apply` | 申请 Rollback 服务 | `ROLLBACK_ADMIN` / Incident 受理人 |

---

## 十二、架构约束与禁止项

1. **TaskUI 保持简单**——职责清单固定（物化/落盘/封卷/回收/恢复 + 渲染），清单外不进 TaskUI；
2. **TaskIDE 的复杂度不能倒逼 TaskUI 改接口**——TaskUI 接口是契约，不是可协商的；
3. **TaskIDE 调服务经 TaskUI 转发**——不直接调服务 API，绕过治理逻辑；
4. **SSR 不存业务数据本体**——只存业务结构 + 回执索引 + 资源索引；
5. **CMDB 只存可复用资源**（CI）——不存业务单据本体；单据模板是“绘图算法”，进 CMDB；
6. **`facet_schema` 是数据端口，不是字段全集**——ITSM 只交换最少够用的变量；
7. **子系统不渲染页面**——返回 JSON document（data + templateRef），TaskUI 执行绘图算法；
8. **表达式求值失败显式标记**（`#N/A` / `#ERROR`），不静默降级，不阻塞渲染；
9. **Dones 只绑定 commitId**——不挂载 SSR，按 commitId 读 git 快照；
10. **TaskIDE 不打开多个待办**——一个待办一个实例，处理完即关；
11. **不修改 `01` 的任何契约语义**——`complete(taskId,msgId)`、SLA Timer、GOVERN_TOPIC、COMPENSATE_EVENT 原样保留；
12. **不新增跨系统业务 MQ 事件**——视图层与 TaskIDE 模块不修改业务流转逻辑。

---

## 十三、风险与待确认项

| # | 事项 | 说明 | 建议 |
|---|---|---|---|
| 1 | `details.structure` 深度 | 10 层嵌套是否全描述 | 有限深度（前 3 层）+ 按需展开 |
| 2 | `details` 章节必填性 | 是否所有字段填全 | `description` 必填，其他可选 |
| 3 | 表达式语言 | 简单变量引用 vs 完整表达式 | 简单为主，完整为辅（SPEL/JS） |
| 4 | 渲染接口规范 | 各子系统各自实现 vs 统一规范 | 统一 `GET /{sysid}/document/{id}` |
| 5 | 主数据缓存 | 实时调 CMDB vs 缓存 | 缓存 + 变更通知 |
| 6 | 终端布局 | 固定 vs 可配置 | 按 Task 类型配置（SSR 带 layout） |
| 7 | 终端并发写 | 乐观锁 vs 终端隔离 | 同一 `sysid` 同一时间只允许一个写终端 |
| 8 | 多待办 | 支持 vs 不支持 | **不支持**（一个待办一个实例） |
| 9 | 表达式求值重试 | 自动 vs 手动 | 手动重试，不自动（避免雪崩） |
| 10 | 离线只读 | 支持 vs 不支持 | 支持（断网能看不能操作） |
| 11 | `aborted` 封卷 | 封卷 vs 不封卷 | 封卷（Dones 总有现场可看） |
| 12 | Dones 保留期 | 永久 vs N 天 | N 天 + 归档 |

---

**文档结束。** 本文是 TaskIDE 子模块的设计基线，与 `01`~`04` 配套使用。核心一句话：**TaskIDE 是一个 Excel 式的可计算工作台（SPA），TaskUI 是它的后台核心组件（文件系统 + 渲染引擎），SSR 是它们共享的内存工作区，git 是持久化真相源**。
