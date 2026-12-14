# ITSM-DEVOPS 架构文档 · 归档版

> **归档版本**：v1.3（正式讨论稿）
> **归档日期**：2026-12-14
> **适用对象**：架构评审、跨团队讨论、方案对齐
> **文档状态**：内核契约为基线（可实施）；SSR 运行时与 git 版本模型已由探索稿转正为架构基线（11 项决策已拍板，待评审确认落地）；TaskIDE 子模块设计为前端基线（新增）

---

## 一、这套文档是什么

面向 **ITSM-DEVOPS（业务系统）** 的架构文档：业务人员通过 ITSM 表单触发流程，流程在各节点编排业务系统协作，最终把成果沉淀为可复用资产。

**一条主线贯穿全文**：`Activiti 激活一个 UserTask = 构造一个 SSR 容器`。由此推演出完整的运行时与版本模型——流程=git repo、Task=分支（锚定 executionId）、子系统写入=独立 commit、complete=merge 回 main、commitId 入 CMDB、git 历史即天然审计。

## 二、文件清单与定位

| 文件 | 定位 | 性质 |
|---|---|---|
| `00-归档说明与版本记录.md` | 本页：归档信息、版本、讨论须知 | 索引 |
| `README.md` | 导航 + 关键决策速览 | 索引 |
| `01-流程内核契约.md` | Activiti 引擎切面的**契约级事实**（不动摇底座） | 基线·可实施 |
| `02-完整架构-表单与DevOps.md` | 表单体系 + DevOps 子系统（CI/CD、资产、CMDB） | 主体架构 |
| `03-附录与补充骨架.md` | 消息契约清单、跨模块边界、风险清单 | 骨架·待细化 |
| `04-SSR运行时与git版本模型.md` | SSR 运行时 + git 版本模型（五层正交，11 决策已拍板） | 基线·待评审落地 |
| `05-TaskIDE子模块设计.md` | TaskIDE 前端工作台：核壳分层、Excel 式可计算工作台、终端插件、JSON Document 渲染、`#N/A` 表达式、Todos/Dones | 基线·前端子模块 |
| `ITSM-DEVOPS架构文档-完整版.md` | 以上 01~05 的**合并单文件**，供一次性通读 | 阅读合辑 |

## 三、五层正交模型（一句话速览）

| 层 | 载体 | 管什么 |
|---|---|---|
| 编排 | Activiti | Task 生老病死 = 容器编排 |
| 生命周期 | SpaTask / 封卷 | 一个现场一卷宗 |
| 权力 | 中央 SSR / 地方 BizContext | 议事（流程规则）vs 账（业务数据） |
| 值继承 | overlay 层 + git | 只读下层 + 写时复制 + 版本坐标 |
| 索引 | CMDB（git_url+commitId） | 一切成果的统一坐标 |

## 四、讨论须知（给评审者）

**这套模型的价值在于"解释性升维、不改既有契约"**：`complete(taskId,msgId)`、幂等事务、UEL 求值、SLA Timer、GOVERN_TOPIC / COMPENSATE_EVENT 全部原样保留。git 分支模型是对既有实现的语义外壳，不是推翻重做。

**评审时建议聚焦的点**：
1. 分支锚定 executionId（而非 taskId）——分支树同构于 Activiti 执行树，天然适配并行/会签/子流程演化。
2. complete = merge 回 main，commitId 入 CMDB 作为统一成果坐标。
3. 审计 = git 历史本身（结构化 commit trailer + `git log` 过滤），六套散落审计口径收敛为一套。
4. Mongo = 运行时工作区（缓存层，可重建），git = 现场真相源。
5. 并行 join 的 merge 时序锚定 `ExecutionListener.EVENT_DESTROY`，不依赖物理时钟。

**11 项已拍板决策**的完整留档见 `04` 末章"决策记录表"（两轮共 11 问：SSR 粒度、schema 每 Task 一份、RenderService 异步铺 schema、子系统回执自动写分支、并行按完成时间序 merge、Mongo TTL 走独立清理流程、schema 不建目录靠时间线、merge 锚定 EVENT_DESTROY、归档删除、页面态等）。

## 五、已知待办 / 非本次范围

- 给 `03` 附录 A 的 8 类消息契约补 `git_url / commitId` 字段 —— 属联调契约变更，建议开发前再加。
- `01` 章节编号存在跳号（有"九"无"八"），既有小瑕疵，未改动。
- 实现契约（Mongo 工作区结构 + create/derive/commit/merge 伪代码 + trailer 生成接口）尚未产出。

## 六、版本记录

| 版本 | 日期 | 变更 |
|---|---|---|
| v1.0 | 2026-12-14 | 正式讨论稿归档：01~03 基线 + 04 由思考稿转正为架构基线；五文件互链闭合；产出合并单文件完整版 |
| v1.3 | 2026-12-14 | 新增 `05-TaskIDE子模块设计.md`（TaskIDE 前端工作台基线）；README/00/04 导航与决策记录同步；完整版合辑扩为 01~05 |


---

# ITSM 企业服务集成架构设计（多文件版）

> **文档版本**：V1.0（整理·拆分版）
> **基线文献**：《基于ITSM流程管理的企业服务集成》
> **范围**：ITSM 流程内核 + 表单渲染（FormRenderService）+ SpaTaskUI DevOps CI/CD 一体化

本目录由单文件整理版按「内核 / 架构 / 附录」拆分为 3 个主题文件 + 本索引。拆分**不改动任何设计语义**，仅做结构切分与交叉引用重指向；原文仅有目录标题的小节以骨架形式收敛在附录文件，并显式标注。

## 文件清单

| 文件 | 内容 | 对应原单文件章节 |
|---|---|---|
| [01-流程内核契约.md](./01-流程内核契约.md) | ITSM 流程内核：定位、角色、事件模型、完整链路、`complete(taskId,msgId)`、幂等并发、卡住即等待、存储建模、跨部门示例与表单/治理规范、职责边界 | 第一部分 一~十章 |
| [02-完整架构-表单与DevOps.md](./02-完整架构-表单与DevOps.md) | 完整架构：全景图、CI/CD 子流水线图、领域模型、端到端全流程、关键 API、权责矩阵、架构约束、外部对接、NFR、风险清单 | 第二部分 第 1~10 章 |
| [03-附录与补充骨架.md](./03-附录与补充骨架.md) | 关键消息契约清单（联调对照表）、架构风险清单、整理者补充的骨架小节（时序／部署／契约版本） | 内核附录 A + 第二部分第 10 章 + 附 |
| [04-SSR运行时与git版本模型.md](./04-SSR运行时与git版本模型.md) | SSR 运行时与 git 版本模型：Activiti 激活 Task＝构造 SSR 容器；Task＝git 分支（锚定 executionId）、complete＝merge 回 main、commitId 入 CMDB；子系统写入＝独立 commit；审计＝git 历史本身 | 运行时实现模型（对 01/02/03 解释性升维，不改契约） |
- **分支与标签**：executionId=git 分支(持久键)，taskId=分支标签(tag，指向某 commit)；一 execution 多 Task=一分支多 tag，会签子 execution=子分支
- **消息契约坐标**：跨系统消息信封增 executionId/taskTag（taskId 保留为别名），1/2/6/7 号消息同步，msgId 兼作 commit trailer 幂等/审计键
| [05-TaskIDE子模块设计.md](./05-TaskIDE子模块设计.md) | TaskIDE 子模块：Task 的集成工作台（SPA）。核壳分层（TaskUI 核 / TaskIDE 壳）、Excel 式可计算工作台隐喻、终端插件模型、JSON Document 渲染链路、表达式 `#N/A` 体系、Todos/Dones 待办浏览器、平台服务调用（Rollback/Recovery） | 前端子模块设计（运行在 04 的 SSR 工作区之上，不改 01 契约） |

## 阅读路径建议

- **联调 / 对接子系统** → 先看 `03-附录与补充骨架.md`（消息契约清单），再回 `01-流程内核契约.md`（事件模型与 complete 链路）。
- **理解流程为何这样流转** → `01-流程内核契约.md`（一~八章是内核契约，九章是表单与治理细节）。
- **表单视图资产与上线流水线** → `02-完整架构-表单与DevOps.md`（第 1、2、3、4 章）。
- **评估非功能 / 容量 / 安全** → `02-完整架构-表单与DevOps.md` 第 9 章 NFR。
- **理解运行时现场/版本/审计如何落地（git 分支模型）** → `04-SSR运行时与git版本模型.md`（含决策记录表与术语映射）。
- **理解前端工作台/终端插件/渲染链路/待办浏览** → `05-TaskIDE子模块设计.md`（TaskIDE=Excel 式 SPA，TaskUI 为核；SSR 内存态，git 持久态）。

## 关键架构决策记录

- **spa_template 视图资产主本纳入 CMDB 资产管理**：`spa_template` 作为 CI 配置项（版本／状态／依赖 fieldId／绑定关系／变更审计）由 CMDB 统一治理；Mongo/Redis 仅持**可重建的渲染缓存副本**，未命中或版本落后时回源 CMDB。CMDB 只做配置存储与治理，不参与渲染、不感知流程流转。详见 [《02》3.2.2](./02-完整架构-表单与DevOps.md#322spa_template-视图资产ci-产出物主本存-cmdb) 与第 7 章约束 4.1。
- **SSR 运行时与 git 版本模型**：Task＝git 分支且**分支锚定 Activiti `executionId`**（execution 继承关系同构于分支树，天然适配流程演化与并行）；`complete`＝merge `--no-ff` 回 main；commitId 以 `git_url+commitId` 入 CMDB 作为成果统一坐标；子系统每次写入＝分支上独立 commit（主权＝提交路径权限）；**审计＝git 历史本身**（结构化 commit trailer + `git log` 过滤，不建旁路索引）。Mongo 定位为 **SSR 运行时工作区（缓存层）**，git 为真相源；并行 join 的 merge 锚定 `ExecutionListener.EVENT_DESTROY`。详见 [04](./04-SSR运行时与git版本模型.md)。
- **TaskIDE = Excel 式可计算工作台（核壳分离）**：TaskIDE（壳/前端 SPA）与 TaskUI（核/后台）分层，TaskUI 只做“SSR 内存↔git 同步 + 渲染执行 + 服务转发”且**接口是契约不可协商**，TaskIDE 复杂度不得倒逼 TaskUI 改接口；SSR 为 Task 级内存工作区（04 的 git 分支为其持久态），只存业务结构+回执索引+资源索引、**不存业务数据本体**；表达式求值失败按 Excel 式 `#N/A`/`#ERROR` 显式标记、不静默降级；Dones 只绑 commitId 读 git 快照、aborted 也封卷。详见 [05](./05-TaskIDE子模块设计.md)。

## 拆分与引用约定

1. 各文件内章节独立编号；跨文件引用统一写作：`见《0X-…》第 N 章／附录 A`，并在本目录内以相对链接跳转。
2. 消息契约清单、风险清单**聚合到附录文件**，正文仅保留引用，避免两处维护。
3. 所有 `> 【整理者补充】` 内容集中在附录文件末尾，正文不含骨架级虚构内容。
4. 如需合并为单文件，按本表顺序拼接即可还原整理版阅读顺序。


---

# 01　流程内核契约

> **所属**：ITSM 企业服务集成架构设计 · 第一部分
> **返回**：[README 索引](./README.md)
> **配套**：[02 完整架构・表单与 DevOps](./02-完整架构-表单与DevOps.md)｜[03 附录与补充骨架](./03-附录与补充骨架.md)｜[04 SSR 运行时与 git 版本模型](./04-SSR运行时与git版本模型.md)
> **定位**：本文定义 ITSM 流程内核的**不变契约**——谁有状态、事件怎么走、任务如何完成、卡住怎么办。表单渲染与 DevOps 视图层（`02` 文件）在此基础上扩展，**不修改本文任何语义**。

---

## 目录

- [一、总体定位](#一总体定位)
- [二、系统角色划分](#二系统角色划分)
- [三、事件模型](#三事件模型)
- [四、一次任务节点的完整链路](#四一次任务节点的完整链路)
- [五、complete(taskId, msgId) 的职责](#五completetaskid-msgid-的职责)
- [六、幂等与并发](#六幂等与并发)
- [七、卡住即等待](#七卡住即等待)
- [八、存储建模：照抄纸质单据](#八存储建模照抄纸质单据)
- [九、跨部门流程示例与表单／治理规范](#九跨部门流程示例与表单治理规范)
- [十、职责边界总结](#十职责边界总结)
- [相关附录（见 03 文件）](#相关附录见-03-文件)

---

## 一、总体定位

ITSM 是**流程编排层 + 统一任务入口**，不是所有数据的主。它负责流程配置、发单、任务分发、状态推进；各子系统保留数据主权，通过事件与 ITSM 交互。

> ITSM 管"事怎么走"，不管"数归谁"。

## 二、系统角色划分

| 角色 | 职责 | 状态特征 |
|---|---|---|
| **ITSM 流程引擎** | 流程定义、节点流转、任务分发、`complete(taskId)` 完成判定 | 无状态，按 taskId 索引文档 |
| **子系统（微服务）** | 订阅处理事件、执行业务、发回执事件 | 纯无状态，不维护会话上下文 |
| **消息队列** | 事件持久化、订阅分发、等待消费 | 事件不丢，堆积即等待 |
| **MongoDB / Redis** | 持有任务号 + 流程变量（会话上下文） | 唯一有状态存储；**在 SSR 模型下定位为运行时工作区（缓存层），真相源为 git**，见《04》 |

**关键边界**：流程变量、任务号全部由 ITSM 侧持有在文档存储中；流程引擎与微服务本地都不存会话上下文。

> **补充**：Mongo 的"有状态"仅指**任务号 + 流程变量上下文**（运行时状态），**不存回执消息存档**。回执变量进入上下文后即完成使命；审计追溯由引擎历史表 + MQ 的 msgId 日志承担。
>
> **补充（SSR 模型对齐，见《04》）**：Mongo 在上述语义之上进一步定位为 **SSR 运行时工作区（缓存层）**——Task 激活时从 git 分支物化、Task 完成即归档删除，命中没有则从 git 重建；**现场内容的真相源是 git 历史**（Task＝分支，锚定 `executionId`；子系统每次写入＝独立 commit；`complete`＝merge 回 main）。审计因此分两层：**引擎历史表 + msgId 日志记流程轨迹，git 历史记现场内容**（结构化 commit trailer，按 `git log` 过滤）。本补充不改变本文件任何契约语义。

## 三、事件模型

跨系统只有**两类事件**：

1. **ITSM → 子系统：处理事件**（节点激活时发出，子系统订阅消费）
2. **子系统 → ITSM：回执事件**（子系统处理完发出，ITSM 消费）

**内部事件**：任务完成、节点推进、任务号清除，均为流程引擎内部状态机流转，**不上消息队列、不发子系统**。子系统不感知流程走到哪一步。

**治理事件（旁路）**：`GOVERN_TOPIC`（人工／自动兜底消息），不新增完成语义，走与回执相同的 `complete(taskId, msgId)` 入口。详见[第九章 9.5、9.6](#95-dlq-治理govern_topic交警式前置补位)。

> 完整的 8 类消息契约、字段约定与联调对照，见 [《03 附录与补充骨架》附录 A](./03-附录与补充骨架.md#附录-a关键信息契约清单联调对照表)。

## 四、一次任务节点的完整链路

```
节点激活
  → ITSM 发处理事件到 MQ
  → 子系统订阅消费，执行业务（无状态）
  → 子系统发回执事件到 MQ（带 msgId）
  → ITSM 消费回执，触发 complete(taskId, msgId)
  → getVariablesByMessageId(msgId, varnames)  按配置收集变量（远程读失败写 NULL）
  → 写入流程上下文
  → UEL 表达式求值
       true  → 原子完成：标记完成 + 清除任务号 + 推进下一节点（内部事件）
       false → 不动，等下次回执再触发
```

## 五、complete(taskId, msgId) 的职责

1. 按 taskId 查任务文档，**查不到直接返回**（任务已完成，天然幂等）；
2. 按节点配置的 **varnames 列表 + msgId** 取变量：`getVariablesByMessageId(msgId, varnames)`，远程变量读失败写 **NULL**；
3. 变量写入流程上下文；
4. 交 UEL 求值；
5. `true` → 原子完成并清任务号；`false` → 等待。

**原则**：ITSM 不区分"未就绪"和"失败"——读不到即 NULL，UEL 为 false，节点不完成。失败即未完成，不额外处理，只留日志。

> **幂等与并发**：幂等由任务生命周期保证，且 `complete` 的"查询变量 + 求值 + 完成 + 清任务号 + 推进"处于 **Activiti 引擎命令事务**内，配合乐观锁（`ACT_RU_EXECUTION.REV_`），并发回执冲突方回滚重试，不存在双完成窗口。**无需应用层额外幂等键或状态位**。

## 六、幂等与并发

- **幂等由任务生命周期保证**：任务完成即清除任务号，后续回执再触发 `complete(taskId)` 时查不到任务，直接返回，不重复执行。
- **完成操作原子**：由引擎事务 + 乐观锁保证，"标记完成 + 清除任务号 + 推进状态"在同一命令事务内完成。
- **不需要额外设计幂等键**。

## 七、卡住即等待

- 子系统卡死、不订阅、不处理 → 回执不来 → 节点不推进。
- 这是**正常逻辑**，不是故障；责任在发事件的子系统侧，不在 ITSM。
- 事件持久化在 MQ，不丢；流程不动是等待，不是数据丢失。
- **但**等待不是无底洞：**SLA 内**是等待，**超 SLA** 按预置 `govern_strategy` 治理（见 [9.6](#96-sla-兜底formdata_ready-预登记-backup_plan--timer)）。

## 八、存储建模：照抄纸质单据

- Mongo 文档按**纸质单据结构**建模：表头（单号、日期、供应商、经办人）+ 明细行（物料、数量、金额）+ 签字栏（各节点完成记录：谁、何时、什么结果）。
- `taskId` 直接索引文档，一次读取拿到整个任务上下文。
- 流程状态与业务数据可在同文档内分 `flowState` / `businessData` 两个子文档，或分集合用单号关联。
- 修改留痕靠版本字段或变更历史集合，保证审计可追溯。
- **边界**：Mongo 只存任务号 + 流程变量运行时上下文，不落回执消息存档；已完成节点与变量快照由引擎历史表承担。
- **SSR 对齐（见《04》）**：上述 Mongo 内容是 **SSR 运行时工作区**的当前态（可丢、可重建）；**不可丢的现场历史在 git**——每 Task 一个分支（锚定 `executionId`），`complete` 时 merge 回 main 并产出 commitId，成果以 `git_url+commitId` 入 CMDB。Mongo 工作区失效清理走独立运维流程，不在本内核契约内。

## 九、跨部门流程示例与表单／治理规范

### 9.1 流程示例（入库）

```
采购验收 → 财务系统记存货 → ITSM 推送请领待办给业务部门
 → 业务登记请领 → ITSM 向运维下工单 → 运维领料、装系统（财务挂在建工程）
 → 三方验收 → ITSM 发转资产确认信号 → 财务确认固定资产并登记业务部门归属
```

- ITSM 编排流程节点、分发待办；财务科目流转由财务系统执行，ITSM **只触发不记账**。
- 有独立系统的职能（财务）用嵌入／跳转执行；无独立系统的职能（仓库、采购）由 ITSM 承载界面。
- 业务字段与校验规则由各职能部门定义，ITSM 只承载流程维护与管理。

### 9.2 表单渲染：facet_schema 与节点渲染策略分离

登录者兼任多职时，TASKUI 按角色向各微服务发 `FORMSCHEMA_REQUEST{userid, pdfkey, pdfid, activityid}`；各微服务返回**纯业务描述**的 `facet_schema`（不含渲染／优先级）：

```
facet_schema 条目：{id, name, type, sysid, required, readable, writable, expression, details}
```

**渲染与冲突裁决不放在 facet 里，而挂在 task 节点定义（activityId / defkey）上**，与 facet_schema 解耦：

```json
{
  "activityId": "act_asset_register",
  "renderPolicy": {
    "defaultStrategy": "override",
    "sysidOrder": ["fin-system", "wh-system"],
    "priorityGroups": { "core": 900, "primary": 500, "auxiliary": 100, "default": 0 },
    "fields": {
      "assets.amount":  { "widget":"money-input","order":20,"group":"finance","strategy":"override","visibleWhen":"category=='固定资产'","readonlyWhen":"status!='DRAFT'" },
      "assets.remark":  { "widget":"textarea","order":90,"strategy":"combine" },
      "assets.subject": { "strategy":"strict" }
    },
    "groups": [
      { "id":"finance", "name":"财务信息", "order":10 },
      { "id":"base",    "name":"基本信息", "order":1  }
    ]
  }
}
```

- **取数优先级（最终渲染属性）**：节点 `renderPolicy.fields[id]` > facet 自描述 render > 平台默认。
- **裁决优先级**：节点 `sysidOrder` 插队 > 节点 `priorityGroups` 段位 > 全局组表 > default 组。

> sysid 优先级采用**类 Linux 权限组**模型：先分组、组间定段位、组内定顺序；跨组只比段位，组内比声明序。段位建议 core(900–999) / primary(500–899) / auxiliary(100–499) / default(0–99)。

### 9.3 合并策略：接口化策略库 + Collectors.toMap

合并策略做成可插拔接口，SPI/Spring 注册，新增策略不改主流程：

```java
public interface MergeStrategy {
    String name();
    FormschemaEntry merge(FormschemaEntry hi, FormschemaEntry lo, MergeContext ctx);
}
```

**内置策略分组**

| 类别 | 策略 |
|---|---|
| 覆盖类 | `override` / `first-wins` / `coalesce` |
| 合并类 | `combine` / `union` / `concat` |
| 极值类 | `max` / `min` / `sum` |
| 交叉类 | `intersect` / `strict` |
| 逃生舱 | `spel:` / `bean:` |

合并用 `Collectors.toMap` 的 mergeFunction 承载策略。**先按 priority 降序（同值按 sysid 字典序）排序，再 collect**，保证 `hi` 恒为高优先级：

```java
Map<String,FormschemaEntry> merged = sorted.stream().collect(Collectors.toMap(
    FormschemaEntry::getId,
    e -> e,
    (hi, lo) -> registry.get(policy.strategyOf(hi.getId())).merge(hi, lo, ctx),
    LinkedHashMap::new
));
```

合并结果随 `formdataid` 固化存档（含 `mergeAudit`），保证线上可复现。

> 视图资产层（spa_template / spatask / CI-CD）如何在 `renderPolicy` 与 `SchemaAST` 之上工作，见 [《02 完整架构・表单与 DevOps》](./02-完整架构-表单与DevOps.md)。

### 9.4 表单提交与流程触发

用户填写提交 → formdata 托管 Mongo 得 `formdataid` → 发 `FORMDATA_READY{userid, pdfkey, pdfid, activityid, formdataid}` → MQ 转发触发各子系统生成业务并二次发处理消息 → ITSM 订阅触发流程流转。

**FORMDATA_READY 同时是兜底登记的锚点**（见 [9.6](#96-sla-兜底formdata_ready-预登记-backup_plan--timer)）。

### 9.5 DLQ 治理：GOVERN_TOPIC（交警式前置补位）

DLQ 治理针对**子系统业务上完不成、回执永远不来**的情形（非传输失败——传输失败重投即可）。做法：由外部（人工／运维台）**前置补一条消息**，走与回执相同的 `complete(taskId, msgId)` 入口，把流程推过节点。类比：红绿灯坏了，交警手动放行——不修灯，只放行。

```json
{
  "type": "GOVERN_COMPLETE",
  "taskId": "...",
  "msgId": "govern-msg-xxx",
  "activityId": "...",
  "vars": { "assets.amount": 99900 },
  "operator": "ops-01",
  "reason": "...",
  "source": "GOVERN_TOPIC"
}
```

- **语义**：对"继续／不继续"做裁决，不替子系统做业务；业务欠账另行补。
- **留痕**：`operator + reason + source=GOVERN` 进引擎历史表；权限收口 `GOVERN_ADMIN` + 必填 reason。
- **幂等**：复用 taskId 清除语义，重复提交安全。

### 9.6 SLA 兜底：FORMDATA_READY 预登记 BACKUP_PLAN + Timer

FORMDATA_READY 触发时，**不等出事先按 SLA 登记兜底方案并挂 Timer**；到点未收到回执则按 `govern_strategy` 自动触发。Timer 用引擎 Job（边界定时事件／JobService），任务完成即随生命周期清除，不悬空。

```json
{
  "activityId": "act_finance_post",
  "sla": { "deadline": "PT2H", "warnAt": "PT1H30M", "escalateAt": "PT2H" },
  "governStrategy": "AUTO_COMPLETE",
  "governVars": { "finance.posted": true, "finance.remark": "SLA超时自动放行" },
  "notify": { "warn": ["fin-ops"], "escalate": ["fin-manager","itops"] }
}
```

`govern_strategy` 同策略库思路可插拔：

`AUTO_COMPLETE` / `AUTO_COMPLETE_WITH_FLAG` / `NOTIFY_ONLY` / `ESCALATE` / `ROLLBACK` / `RETRY_THEN_COMPLETE`

**ROLLBACK 补偿边界（重要）**：`ROLLBACK` 不表示 ITSM 自己执行反向操作。ITSM 只**发补偿事件**，具体补偿动作（冲正、撤销、释放占用等）由**对应子系统**实现并执行。与"ITSM 只触发不记账"的边界一致：

- **ITSM 侧**：SLA 到点 → 发 `COMPENSATE_EVENT{taskId, activityId, bizRef, reason, source:"GOVERN_TIMER"}`，并推进流程到补偿等待／终止节点；
- **子系统侧**：订阅 `COMPENSATE_EVENT`，按 `bizRef` 找到原业务做反向操作，完成后发**回执事件**（`compensated:true`）；
- **补偿本身**也走 `complete(taskId, msgId)` 链路，幂等同样由引擎事务 + 任务号清除保证；
- **补偿失败** → 不掩盖，进 DLQ，转人工 GOVERN_TOPIC 兜底（人工裁决是否强行终止流程）。

> 即：正向"记账"在子系统，反向"冲正"也在子系统；ITSM 只负责"何时补偿、补偿到哪一步"的编排。
>
> **版本层对应（见《04》）**：补偿在 git 模型下＝**从被补偿节点的上游 commit 开出 `govern/compensate` 分支**，跑完 merge 回 main 一条"补偿结论"；**不改写 main 历史、不 revert**，历史如实记录"发生过补偿"。补偿可精确定位到触发它的那次子系统 commit（`bizRef + commitId`）。本条仅为上述补偿契约赋予版本语义，不改变补偿的触发与执行边界。

**自动（Timer）与人工（GOVERN_TOPIC）共用同一完成链路**，仅触发源不同：`operator=SYSTEM, reason=SLA_TIMEOUT` vs `operator=人工`。

闭环：

```
FORMDATA_READY → 分发处理事件 + 登记 BACKUP_PLAN + 挂 Timer
 ├ 回执按时到 → complete → 任务完成 → Timer 清除 ✅
 └ 超时未到 → warnAt 催办 → escalateAt 按 govern_strategy 触发
       AUTO_COMPLETE* → 自动 complete 放行
       NOTIFY/ESCALATE → 等人 → 人工 GOVERN_TOPIC 兜底
       ROLLBACK → 补偿
```

## 十、职责边界总结

| 事项 | 归属 |
|---|---|
| 流程定义、发单、任务分发、完成判定 | ITSM 流程引擎（引擎事务 + 乐观锁保证原子／幂等） |
| 业务执行、回执发布 | 子系统（无状态微服务） |
| 事件持久化与等待、DLQ 转储 | 消息队列 |
| 任务号 + 流程变量上下文（运行时） | Mongo/Redis（ITSM 侧持有，不存回执存档） |
| SSR 运行时工作区 / 版本真相源 | Mongo 工作区（缓存，Task 完成即归档删除）＋ git 分支（按 executionId，merge 回 main，commitId 入 CMDB）→《04》 |
| 表单字段契约（字段／类型／读写／表达式） | 各微服务（facet_schema） |
| 表单渲染与冲突裁决（priority／策略／分组） | task 节点定义（activityId 挂 renderPolicy） |
| 合并策略与 sysid 优先级组 | 可插拔策略库 + 权限组表 |
| SLA 兜底（Timer + govern_strategy）／人工兜底（GOVERN_TOPIC） | ITSM（复用 complete 链路） |
| 补偿事件发布（何时补偿、推进到哪） | ITSM（只发 COMPENSATE_EVENT，不执行冲正） |
| 补偿动作执行（冲正／撤销／释放占用） | 对应子系统（订阅 COMPENSATE_EVENT，回执 compensated） |
| 存货、在建工程、固定资产等科目 | 财务系统 |
| 配置关系、CI 依赖、视图资产（spa_template）主本与配置审计 | CMDB（spa_template 作为 CI 纳管；Mongo/Redis 仅缓存渲染副本，见《02 完整架构・表单与 DevOps》3.2.2） |
| 卡住是否处理 | SLA 内属子系统责任；超 SLA 按预置策略治理 |

## 相关附录（见 03 文件）

- **附录 A　关键信息契约清单（联调对照表）**：8 类跨系统消息、字段约定、幂等与事务 → [《03 附录与补充骨架・附录 A》](./03-附录与补充骨架.md#附录-a关键信息契约清单联调对照表)
- **架构风险清单**（内核相关：AI 模板幻觉、SchemaAST 升级、spatask 绕过、容灾降级等） → [《03 附录与补充骨架・架构风险清单》](./03-附录与补充骨架.md#架构风险清单)
- **整理者补充骨架**（时序／部署视图／契约版本演进） → [《03 附录与补充骨架・补充小节》](./03-附录与补充骨架.md#附整理者补充的骨架小节待设计评审填充)


---

# 02　完整架构（表单渲染 + DevOps CI/CD）

> **所属**：ITSM 企业服务集成架构设计 · 第二部分
> **返回**：[README 索引](./README.md)
> **配套**：[01 流程内核契约](./01-流程内核契约.md)｜[03 附录与补充骨架](./03-附录与补充骨架.md)｜[04 SSR 运行时与 git 版本模型](./04-SSR运行时与git版本模型.md)
> **继承基线**：[01 流程内核契约](./01-流程内核契约.md)。FormRenderModule、SchemaAST、spa_template 资产库、spatask 环境绑定、AIRender、完整 DevOps CI/CD 流水线均为**架构原生模块，非外挂补丁**。

---

## 目录

- [核心架构原则](#核心架构原则)
- [1　整体架构全景图](#1整体架构全景图)
- [2　DevOps CI/CD 子流水线图](#2devops-cicd-子流水线图)
- [3　领域模型完整定义](#3领域模型完整定义)
- [4　完整端到端业务与 DevOps 全流程](#4完整端到端业务与-devops-全流程)
- [5　关键 API 定义](#5关键-api-定义)
- [6　角色完整权责矩阵](#6角色完整权责矩阵)
- [7　架构约束与禁止项](#7架构约束与禁止项)
- [8　外部系统对接扩展](#8外部系统对接扩展)
- [9　非功能需求（NFR）](#9非功能需求nfr)
- [10　风险清单（见 03 文件）](#10风险清单见-03-文件)

---

## 核心架构原则

1. **ITSM 管"事怎么走，不管数据归谁"**，各业务子系统持有业务数据主权。
2. **业务元数据与视图表现严格分离**：SchemaAST 是业务事实基线；spaTemplate 仅视图资产；spatask 仅环境绑定指针。
3. **资产入库不等于上线**，所有视图资产上线必须经过"CI 门禁 → 测试 → 候选发布 → 运维调度 → 业务验收"完整流水线。
4. 原有内核事件模型、`complete(taskId, msgId)`、SLA Timer、GOVERN_TOPIC、COMPENSATE_EVENT **完全保留**，视图与 DevOps 模块不修改业务流转逻辑。
5. **故障二分原则**：切换 default 默认模板，即可区分「业务元基线故障」和「视图资产故障」。

## 1　整体架构全景图

```mermaid
flowchart TB
    subgraph UI["🔹 接入与前端层"]
        direction LR
        DevWorkbench["运维/设计工作台<br/>资产库｜基线对比预览｜候选发布池｜工单工作台"]
        TASKUI["TASKUI-SPA 通用 Vue 运行时<br/>渲染 spaTemplate｜formdata 提交｜不做 schema 合并"]
    end

    subgraph ORCH["🔹 ITSM 编排层（内核+表单+DevOps，原生内置）"]
        subgraph ACT["Activiti BPMN 流程引擎"]
            Core["原有业务内核<br/>complete(taskId,msgId)｜引擎事务&乐观锁<br/>SLA-Timer｜GOVERN_TOPIC｜COMPENSATE_EVENT"]
            ProcessSpa["Process_SpaTemplateChange<br/>SpaTaskUI CI/CD 变更工单<br/>内嵌 DevOps 子流水线"]
        end

        subgraph FRS["FormRenderService 表单渲染子模块"]
            SchemaGen["SchemaAST 生成单元<br/>消费 FORMSCHEMA_REQUEST｜MergeStrategy SPI<br/>生成版本化 SchemaAST 业务基线"]
            DefGen["DefaultTemplateGenerator<br/>产出 default 基线 spaTemplate（故障参照）"]
            AIRender["AIRender AI 视图生成单元<br/>只读 SchemaAST + prompt + 草图 → spaTemplate"]
            AssetMgr["SpaAssetManager<br/>spa_template 资产 CRUD（主本在 CMDB）<br/>状态流转 draft/reviewed/archived｜Mongo 仅缓存"]
            BindMgr["SpataskBindManager<br/>spatask 环境绑定管理<br/>仅 BPMN 服务账号允许写"]
            Checker["BaselineUiCheck CI 自动门禁<br/>待测模板 vs default 基线契约比对"]
            Api["对外 API 集合<br/>资产生成｜预览｜候选查询｜模板下发"]
        end

        ACT -. 内部 Bean/SPI 调用 .-> FRS
    end

    subgraph MQ["🔹 消息中间件｜RabbitMQ / Kafka"]
        MQBus["消息总线<br/>复用原有信封 msgId/taskId/activityId/bizRef/source<br/>事件：PROCESS_TASK, TASK_CALLBACK, FORMSCHEMA_REQUEST,<br/>FORMDATA_READY, GOVERN_COMPLETE, COMPENSATE_EVENT<br/>❗ 无新增业务事件"]
    end

    subgraph STORAGE["🔹 持久化存储层"]
        MySQL["MySQL-Activiti 库<br/>流程实例｜任务历史｜工单流转｜审计记录"]
        subgraph MONGO["MongoDB"]
            MongoOld["原有集合<br/>runtime_task_doc｜itsm_form_render｜itsm_form_bizdata"]
            MongoNew["新增架构集合<br/>spa_template 渲染缓存（回源 CMDB）｜spatask 环境绑定表｜spa_audit_log 审计流水"]
        end
        Redis["Redis 缓存<br/>SchemaAST 缓存｜spaTemplate 缓存（回源 CMDB）｜候选发布池看板数据"]
    end

    subgraph CMDB["🔹 配置治理域｜CMDB（视图资产主本）"]
        CIOwn["spa_template CI 配置项<br/>版本/状态/依赖 fieldId/绑定关系/变更记录<br/>资产主本｜配置审计｜依赖追溯"]
    end

    subgraph BUSINESS["🔹 业务子系统层｜财务/仓库/采购 等"]
        SubSys["业务微服务集群<br/>输出纯业务 facet_schema（禁止渲染属性）<br/>消费事件、执行业务、回执、补偿冲正<br/>完全不感知 AIRender/spa_template/spatask/CI-CD"]
    end

    subgraph OBSERVE["🔹 运维与可观测域（架构组成部分）"]
        DashBoard["候选发布池看板"]
        Monitor["监控告警｜基线校验失败｜回滚计数｜版本不兼容告警"]
        Log["全链路日志埋点 msgId/taskId/templateId/workOrderId"]
        ScheduledTask["定时扫描任务<br/>SchemaAST 升级后检测 spa_template 版本兼容性"]
    end

    UI -- HTTP/JSON API --> ORCH
    ORCH -. 异步事件 .-> MQ
    MQ -. 事件投递 .-> BUSINESS
    ORCH --> STORAGE
    ORCH <-->|"资产主本读写<br/>CRUD/版本/状态"| CMDB
    ORCH -. 缓存回源 .-> CMDB
    OBSERVE -. 读取指标/日志 .-> ORCH
    OBSERVE -. 读取指标 .-> STORAGE
    OBSERVE -. 配置审计/依赖 .-> CMDB
```

**三条关键标注**

- 业务元与视图严格分离：`SchemaAST`（业务基线）≠ `spaTemplate`（视图资产）≠ `spatask`（绑定指针）
- **视图资产主本归 CMDB**：`spa_template` 作为 CI 配置项纳入 CMDB 资产管理（版本／状态／依赖／绑定／变更审计）；Mongo/Redis 仅持运行时渲染缓存，失效回源 CMDB。
- 约束：**资产入库 ≠ 上线**；生产绑定必须走 `Process_SpaTemplateChange` 工单流水线

## 2　DevOps CI/CD 子流水线图

```mermaid
flowchart TD
    A["表单设计师发起 ITSM 变更工单<br/>Process_SpaTemplateChange"] --> B["CheckTemplateValid<br/>资产合法性 & 版本兼容校验"]
    B -->|校验失败| Z1["工单驳回，通知表单设计师"]
    B -->|校验通过| C{"riskLevel 风险网关"}
    C -->|high：ai/manual 模板| D["架构师人工复核"]
    C -->|low：use_default 基线回滚| E["配置工程师审批"]
    D -->|驳回| Z1
    D -->|同意| E

    E --> F["启动 DevOps 内嵌子流水线"]
    subgraph DevOps["DevOps 子流水线"]
        F --> G["Bind_TestEnv<br/>绑定 test 环境 spatask"]
        G --> H["BaselineUiCheck CI 自动门禁<br/>待测模板 ↔ default 基线契约比对"]
        H -->|校验失败| Z2["退回设计师修改 spa_template 资产，工单驳回"]
        H -->|校验通过| I["测试工程师｜test 环境完整功能测试"]
        I -->|测试失败| Z2
        I -->|测试通过| J["进入候选发布池，等待运维调度"]
        J --> K["运维项目组｜发布排期调度"]
        K --> L["可选：Bind_Staging 预发环境绑定验收"]
        L --> M["Bind_ProdEnv 绑定生产环境 spatask"]
        M --> N["业务验收验证"]
        N -->|业务验证通过| O["SaveChangeAudit 归档审计｜工单闭环"]
        N -->|业务验证不通过| P["触发独立回滚子流程<br/>绑定 default 基线模板"]
    end
    P --> O
```

> **回滚语义**：发起独立 `Process_SpaTemplateChange` 工单，`changeType=use_default`；**仅修改 spatask 指针，不删除 spa_template 资产**。

## 3　领域模型完整定义

### 3.1　原有核心领域对象（继承基线文档）

| 对象 | 说明 |
|---|---|
| `facet_schema` | 子系统输出业务字段契约，只描述字段业务属性，不含渲染信息 |
| `renderPolicy` | 绑定在 BPMN activityId 节点，定义字段合并策略、分组、组件、显隐只读条件 |
| `MergeStrategy` SPI | 可插拔字段合并策略库 |
| `taskId` / `msgId` | 任务唯一标识 / 消息与变量快照键 |
| 消息信封 | 统一字段：`msgId / taskId / activityId / bizRef / pdfid / pdfkey / timestamp / source` |

> `facet_schema` / `renderPolicy` / `MergeStrategy` 的字段与用法详见 [《01 流程内核契约》第九章](./01-流程内核契约.md#九跨部门流程示例与表单治理规范)。

### 3.2　新增领域对象（表单 + DevOps，架构原生实体）

#### 3.2.1　SchemaAST（版本化业务元基线）

> FormRenderService 输出；流程定义发布自动升级 `schemaAstVersion`；AIRender **仅可读，不可修改**。

```json
{
  "schemaAstVersion": "1.2.0",
  "activityId": "act_asset_register",
  "fields": [],
  "groups": [],
  "renderPolicy": {},
  "mergeAudit": {}
}
```

| 字段 | 约束 |
|---|---|
| `fields[]` | `fieldId` 作为唯一主键；仅含 type / required / readable / writable 等业务属性 |
| `renderPolicy` | 节点 renderPolicy 完整副本 |
| `mergeAudit` | 多源 schema 合并审计记录 |

#### 3.2.2　spa_template 视图资产（CI 产出物，主本存 CMDB）

> `templateId` 全局唯一；**资产入库 ≠ 上线**；状态 `draft / reviewed / archived`；**仅 `reviewed` 允许进入 CI/CD 流水线**。

> **存储归属（重要）**：`spa_template` 是配置项（CI），**资产主本纳入 CMDB 统一管理**——由其承担版本、状态、依赖关系（`usedFieldIds` → SchemaAST 字段、`activityId` → 流程节点）、绑定关系与变更审计；Mongo/Redis 只保存**按 templateId+版本缓存的渲染副本**，供 TASKUI 高并发读取，缓存失效回源 CMDB。**CMDB 只做配置存储与治理，不参与渲染、不感知流程流转**。
>
> **版本坐标统一（见《04》SSR 运行时与 git 版本模型）**：CMDB 以 `git_url+commitId` 作为**统一版本坐标**索引 SSR 快照与视图资产版本——`complete` 即 commit，commitId 是不可变的版本标识；"成果进 CMDB"即存该指针，不另设资产版本字段；SSR 快照 CI（`SSR_SNAPSHOT`）与 `spa_template` CI 共用同一套坐标。本条不改变上述"资产主本归 CMDB、缓存可重建"的归属约束。

```json
{
  "templateId": "tpl-ai-008",
  "activityId": "act_asset_register",
  "schemaAstVersion": "1.2.0",
  "templateKind": "default|ai|manual",
  "status": "draft|reviewed|archived",
  "spaTemplate": "<template>...</template>\n<script setup>...</script>",
  "usedFieldIds": ["assets.amount", "assets.remark"],
  "excludedFieldIds": [],
  "excludeReason": "",
  "prompt": "设计师提示词（ai 类型有效）",
  "sketchRef": "img-sketch-001",
  "createdBy": "",
  "auditSnapshot": { "schemaAst": "完整快照" },
  "cmdb": {
    "ciId": "CI-SPA-TPL-0001",
    "ciType": "spa_template",
    "version": 3,
    "relations": [
      { "type": "DEPENDS_ON", "target": "SchemaAST:1.2.0" },
      { "type": "BOUND_TO",   "target": "activity:act_asset_register" }
    ],
    "owner": "form-design-team",
    "storePolicy": "master-in-cmdb / cache-in-mongo-redis"
  },
  "createdAt": "",
  "updatedAt": ""
}
```

> `cmdb` 块为资产在 CMDB 中的配置项映射：`ciId/ciType/version` 定位配置版本，`relations` 承载依赖与绑定关系，`storePolicy` 声明主本/缓存归属。缓存副本不写此块，仅主本持有。

#### 3.2.3　spatask 环境绑定（CD 部署载体）

> 复合主键 `activityId + envTag`；`envTag = test / staging / prod`；同一环境同一 activityId **只允许一条 active 绑定**；写操作仅 BPMN 流程服务账号。

```json
{
  "spataskId": "sp-001",
  "activityId": "act_asset_register",
  "envTag": "prod",
  "templateId": "tpl-ai-008",
  "bindStatus": "active|disabled",
  "effectiveStart": "2026-12-14T10:00:00",
  "effectiveEnd": null,
  "bindBy": "配置工程师",
  "bindAt": "",
  "source": "itsm-process",
  "workOrderId": "Process_SpaTemplateChange-WO00123",
  "remark": "变更备注"
}
```

#### 3.2.4　Process_SpaTemplateChange 流程变量

```json
{
  "activityId": "act_asset_register",
  "targetTemplateId": "tpl-ai-008",
  "schemaAstVersion": "1.2.0",
  "changeType": "use_default / ai_template / manual_custom",
  "changeReason": "",
  "riskLevel": "low / high",
  "effectiveStart": "",
  "effectiveEnd": "",
  "previewUrl": "/spa/preview?templateId=tpl-ai-008",
  "submitter": "表单设计师账号"
}
```

## 4　完整端到端业务与 DevOps 全流程

### 4.1　业务基线构建阶段

1. **系统分析师**：定义各业务子系统 `facet_schema` 业务字段契约。
2. **系统架构师**：维护 BPMN 流程定义，在 activityId 挂载 `renderPolicy`，发布流程定义。
3. 流程定义发布触发 FormRenderService：
   - 发送 `FORMSCHEMA_REQUEST` 聚合子系统 `facet_schema`；
   - 通过 `MergeStrategy` SPI 执行字段合并，生成版本化 `SchemaAST`；
   - `DefaultTemplateGenerator` 自动生成 `templateKind=default` 基线模板，作为 CI 主本登记入 CMDB（Mongo/Redis 仅缓存渲染副本）。

### 4.2　CI 阶段：视图资产构建（可选分支）

> 普通流程直接使用 default 模板，**无需此步骤**；只有需要自定义 UI 才执行。

1. **表单设计师**选定 `activityId` 与对应 `schemaAstVersion`，录入 prompt、上传草图。
2. 调用 AIRender，输入：只读 SchemaAST + prompt + 草图 + 组件白名单，输出 spaTemplate。
3. 执行基础校验：禁止幻觉 fieldId、非法组件、危险表达式；在 CMDB 登记为 CI（`status=draft`），不进缓存、不上线。
4. 设计师预览、迭代调优；确认完成标记资产状态 = `reviewed`。

> 此时仅**资产入库**，不修改任何 spatask 绑定，不影响任何环境页面。

### 4.3　CD 阶段：ITSM 工单驱动 DevOps 流水线（BPMN 内置子流程）

1. 表单设计师发起 `Process_SpaTemplateChange` 变更工单，传入 `reviewed` 状态的 `targetTemplateId`。
2. 服务任务 `CheckTemplateValid`：校验 spa_template 合法性、`schemaAstVersion` 版本兼容；校验失败驳回工单。
3. 排他网关风险判断：
   - `riskLevel=low`（切回 default 基线）→ 直接流转配置工程师审批；
   - `riskLevel=high`（ai / manual 模板）→ 流转【架构师复核】人工任务；驳回则工单结束。
4. 人工任务【配置工程师审批】：核对变更参数，启动内嵌 DevOps 子流水线。
5. DevOps 子流水线：

   | 步骤 | 类型 | 动作 | 失败出口 |
   |---|---|---|---|
   | 1 | 服务任务 `Bind_TestEnv` | 流程服务账号写入 `envTag=test` 的 spatask 绑定 | — |
   | 2 | 服务任务 `BaselineUiCheck` | CI 门禁：待测模板与 default 基线契约比对 | 退回设计师修改资产 |
   | 3 | 人工任务【测试工程师验证】 | test 环境完整测试表单渲染、提交交互 | 退回设计师 |
   | 4 | — | 测试通过，进入**候选发布池**，等待运维调度 | — |
   | 5 | 人工任务【运维项目组调度发布】 | 排期，可选绑定 staging 预发验收；执行 `Bind_ProdEnv` 生产绑定 | — |
   | 6 | 人工任务【业务验收验证】 | 生产环境视图业务效果验收 | 触发独立回滚子流程，绑定 default 基线模板 |

6. **回滚**：发起一条独立 `Process_SpaTemplateChange` 工单，`changeType=use_default` 走低风险审批；**不删除旧 spa_template 资产，仅修改 spatask 绑定指针**。

### 4.4　业务运行时完整链路（复用原有 ITSM 内核）

1. 业务用户打开待办，TASKUI 调用 `GET /render/spa/template?activityId=xxx&envTag=prod`。
2. FormRenderService 查询 `spatask[activityId + prod]` 获取 templateId；**若无有效绑定自动 fallback 到 default 模板**。
3. 返回 spaTemplate，Vue SPA 运行时渲染表单页面。
4. 用户填写提交，formdata 托管 Mongo 生成 `formdataid`；发送 `FORMDATA_READY` MQ 事件。
5. 各业务子系统消费 `FORMDATA_READY` 执行业务；ITSM 登记 BACKUP_PLAN，挂载 SLA Timer Job。
6. 子系统业务处理完成发送 `TASK_CALLBACK` 回执；ITSM 消费回执，调用统一 `complete(taskId, msgId)` 收敛入口。
7. UEL 表达式求值；条件满足，引擎事务原子完成任务、推进流程。
8. SLA 超时、`GOVERN_TOPIC` 人工治理、`COMPENSATE_EVENT` 补偿事件全部沿用原有实现；**视图层完全不干涉业务流转**。

> 第 4~8 步的内核语义（complete / SLA / GOVERN / COMPENSATE）以 [《01 流程内核契约》](./01-流程内核契约.md) 为准，本文不重复定义。

## 5　关键 API 定义

> **鉴权约束**：写 spatask 接口仅允许 BPMN 流程内部服务账号调用，普通业务账号禁止调用。

| # | 方法 & 路径 | 输入 | 输出 / 行为 |
|---|---|---|---|
| 1 | `POST /render/ai/generate` | activityId、schemaAstVersion、prompt、sketchRef | 生成 `draft` 状态 spa_template，返回 templateId |
| 2 | `PUT /render/spa/template/{templateId}/reviewed` | templateId | 设计师标记资产为 reviewed |
| 3 | `GET /render/spa/candidates?activityId=xxx` | activityId | 查询可用于流水线的候选模板资产列表 |
| 4 | `GET /render/spa/template?activityId=xxx&envTag=xxx` | activityId、envTag | 运行时获取 spaTemplate；优先 spatask 绑定，无绑定返回 default |
| 5 | `POST /render/spatask/bind` *(仅流程服务账号)* | spatask 绑定参数 | 执行 spatask 环境绑定 |
| 6 | `POST /render/spa/baseline-check` | 待测 templateId | CI 门禁校验，输出基线比对报告；仅 BPMN 服务任务可调用 |

## 6　角色完整权责矩阵

| 角色 | 职责域 | 关键禁止项 |
|---|---|---|
| 系统分析师 | 定义 `facet_schema` 业务字段；业务元基线故障排查 | 不参与视图模板开发 |
| 系统架构师 | BPMN 流程定义、维护 renderPolicy；流程发布生成 SchemaAST；高风险 AI/manual 模板复核；基线质量管控 | — |
| 表单设计师 | 生成 AI／人工 spa_template 资产；迭代预览；标记 reviewed；发起 ITSM 变更工单；接收流水线缺陷退回修改视图资产 | **无上线绑定权限** |
| 配置工程师 | 初审工单参数、豁免字段合理性；审批工单，启动 DevOps 子流水线 | — |
| 测试工程师 | test 环境表单功能、交互测试；核对 BaselineUiCheck 基线报告，输出测试结论 | — |
| 运维项目组 | 候选发布池管理；发布排期调度；执行预发、生产绑定；执行回滚；处理监控告警 | — |
| 业务验收人 | 生产环境视图业务效果验收 | — |

## 7　架构约束与禁止项

1. 禁止绕过 `Process_SpaTemplateChange` ITSM 工单直接调用 `/render/spatask/bind` 接口。
2. AIRender 只可读 SchemaAST，spaTemplate **不允许篡改** `fieldId`、type、required、readable/writable 等业务属性。
3. 业务子系统输出 `facet_schema` **禁止携带** widget / order / group 渲染属性；渲染规则归属于 renderPolicy 与 spaTemplate。
4. 已经线上使用过的 `spa_template` 资产**禁止物理删除**，仅允许状态置为 `archived` 归档（CMDB 内同样只归档不删 CI）。
4.1 **spa_template 资产主本必须存 CMDB**，Mongo/Redis 仅持可重建的渲染缓存副本；禁止把 Mongo 缓存当资产主本，禁止绕过 CMDB 直接对缓存做资产 CRUD。CMDB 只做配置治理，不参与渲染、不感知流程流转。
5. spaTemplate 视图代码**禁止硬编码后端业务接口**；业务交互统一通过 formData + `FORMDATA_READY` 事件模型。
6. **不修改**原有 `complete(taskId, msgId)`、SLA Timer、GOVERN_TOPIC、COMPENSATE_EVENT 补偿的业务内核逻辑。

## 8　外部系统对接扩展

**1. 对接外部 CI 工具（Jenkins / GitLab CI）**

外部 CI 产出 `manual` 类型 Vue 模板代码 → 调用 FormRenderService 接口导入为 `spa_template` 资产，标记 `reviewed` → 调用 API 启动 `Process_SpaTemplateChange` 工单 → 后续完整复用内部 DevOps 流水线。

**2. 预览工作台**

输入 templateId，并排对比 default 基线与待测模板渲染结果，用于设计师、架构师、测试审核。

## 9　非功能需求（NFR）

### 9.1　性能需求

#### 9.1.1　业务运行时性能

| 项 | 指标 |
|---|---|
| TASKUI 表单页面打开（请求 → 返回完整 spaTemplate） | P95 ≤ **200ms**；Redis 命中 P95 ≤ **80ms** |
| SchemaAST 合并计算（字段 ≤ 200，单 activity 多子系统） | 单次合并 P95 ≤ **150ms**；流程定义发布场景可放宽至 500ms |
| `complete(taskId, msgId)` 收敛入口 | 单条回执 P95 ≤ **100ms**；高峰 ≥ **200 TPS** |
| MQ 事件处理（PROCESS_TASK / FORMDATA_READY / TASK_CALLBACK） | 消费延迟 P95 ≤ **200ms** |

#### 9.1.2　DevOps & AI 生成链路性能（后台流水线）

| 项 | 指标 |
|---|---|
| AIRender 大模型生成 spaTemplate | 同步调用最大超时 **30s**；支持异步任务模式 |
| BaselineUiCheck 基线契约校验 | 单模板 P95 ≤ **300ms**；最大不超过 800ms |
| 候选发布池看板查询 | 分页列表 P95 ≤ **150ms**；Redis 缓存热点数据 |

#### 9.1.3　缓存策略

1. Redis/Mongo 缓存：SchemaAST、default 模板、高频访问 spaTemplate（**均为 CMDB 主本的渲染副本**）；**流程定义发布自动失效**对应 activity 缓存。
2. 缓存未命中或版本低于 CMDB 当前版本时，**回源 CMDB** 拉取对应 `templateId+version` 重建缓存。
3. spatask 绑定配置缓存；环境绑定变更主动清除缓存。
4. **禁止缓存** `status=draft` 的草稿资产（草稿仅存在于 CMDB，不进缓存层）。

### 9.2　并发与限流

1. 用户端模板下发接口：按用户账号限流，防止刷预览。
2. `/render/ai/generate`：每用户每分钟最多 **3 次**生成。
3. BaselineUiCheck 校验接口：仅 BPMN 内部服务任务调用，**对外关闭访问**。
4. MQ 各 topic 设置合理并发消费者；`FORMDATA_READY` 弹性扩缩。
5. spatask 绑定：唯一索引 `activityId + envTag + bindStatus=active`，保证同一环境同一 activity 仅一条生效绑定。
6. spa_template：`templateId` 唯一主键，**资产主本存 CMDB**（Mongo/Redis 只持缓存副本）；reviewed 之后**不允许覆盖**，只能新增 templateId（CMDB 内体现为新版本 CI）。
7. Activiti 依靠乐观锁 `REV_` 处理 complete 并发冲突，冲突自动重试。

### 9.3　安全需求

#### 9.3.1　API 访问控制

1. `/render/spatask/bind`：**仅 BPMN 流程内部服务账号**可调用；普通账号直接拒绝。
2. AIRender 生成接口：仅限表单设计师角色。
3. 预览接口校验用户 activity 访问权限。

#### 9.3.2　模板安全

1. spaTemplate 执行组件白名单；表达式沙箱隔离，禁止 DOM、fetch、window 等对象；禁止 `v-html` 危险指令。
2. AIRender 输出必须经过校验器，非法内容直接拒绝入库。
3. spaTemplate **禁止硬编码**后端业务 URL。

#### 9.3.3　审计安全

1. spa_template、spatask 变更写入 `spa_audit_log`，记录操作人、时间、工单 ID、变更快照；同时由 CMDB 侧保留配置变更审计（二者互补：`spa_audit_log` 面向流程/工单追溯，CMDB 审计面向配置项版本与依赖追溯）。
2. Activiti 历史记录完整保存工单流转；GOVERN_TOPIC、COMPENSATE_EVENT 全部留痕并区分 source 来源。
3. 已上线资产禁止物理删除，仅归档。

### 9.4　可靠性 & 容灾

1. MQ 消息持久化，失败进入 DLQ 人工介入；`complete(taskId, msgId)` 天然幂等。
2. SLA Timer 由 Activiti JobService 持久化，重启不丢失任务。
3. AIRender 故障**只影响新模板生成**，default 基线完全不受影响。
4. FormRenderService 故障降级：流程内核不受影响，仅表单页面无法渲染；可切回 default 模板应急。
5. 存储：Mongo 副本集、MySQL 主从、Redis 高可用。
6. SchemaAST 升级定时扫描；存量旧模板允许继续运行，**禁止新绑定**。

### 9.5　可维护性 & 可观测性

#### 9.5.1　日志埋点关键字段

`msgId`、`taskId`、`activityId`、`templateId`、`workOrderId`、`envTag`、`source`

#### 9.5.2　监控指标

- **内核**：MQ 堆积、Activiti Job、complete 统计、SLA、GOVERN_TOPIC 计数。
- **表单 DevOps**：BaselineUiCheck 失败数、AIRender 成功／失败计数、候选池工单数量、spatask 变更次数、回滚次数、版本不兼容告警、模板接口响应分位。

#### 9.5.3　告警策略

| 级别 | 触发条件 |
|---|---|
| **P1** | FormRender 服务整体不可用 |
| **P2** | 候选池大量堆积、大量校验失败、大量模板版本不兼容 |
| **P3** | 通知类：AIRender 大模型调用失败 |

#### 9.5.4　故障二分法

业务 UI 异常 → ITSM 工单切换 spatask 绑定为 default 模板：

- **default 也异常** → 业务元基线故障（分析师、架构师介入）。
- **default 正常** → 视图资产故障，设计师修改资产重跑流水线。

> spatask 只是绑定指针，本身不会产生 UI 缺陷。

### 9.6　扩展性需求

1. MergeStrategy SPI 可新增策略。
2. AIRender 配置化切换大模型供应商。
3. 支持外部 CI 导入 manual 模板。
4. envTag 可扩展。
5. 组件白名单配置化。

### 9.7　约束

视图模块故障**不能破坏 ITSM 核心流程流转**；不新增跨系统业务 MQ 事件；子系统不感知视图层。

## 10　风险清单（见 03 文件）

架构风险清单（AI 模板幻觉、SchemaAST 升级致旧模板失效、spatask 被绕过、AIRender 不可用、资产膨胀）已聚合到附录文件统一维护 → [《03 附录与补充骨架・架构风险清单》](./03-附录与补充骨架.md#架构风险清单)。


---

# 03　附录与补充骨架

> **所属**：ITSM 企业服务集成架构设计 · 附录
> **返回**：[README 索引](./README.md)
> **配套**：[01 流程内核契约](./01-流程内核契约.md)｜[02 完整架构・表单与DevOps](./02-完整架构-表单与DevOps.md)｜[04 SSR 运行时与 git 版本模型](./04-SSR运行时与git版本模型.md)｜[05 TaskIDE 子模块设计](./05-TaskIDE子模块设计.md)
> **说明**：本文件聚合跨文件共用的**消息契约清单**与**架构风险清单**，并集中放置整理者补充的**骨架小节**（仅在原文有目录标题、无正文处补写，显式标注，不含虚构字段或量化指标）。

---

## 目录

- [附录 A　关键信息契约清单（联调对照表）](#附录-a关键信息契约清单联调对照表)
- [架构风险清单](#架构风险清单)
- [附：整理者补充的骨架小节（待设计评审填充）](#附整理者补充的骨架小节待设计评审填充)

---

## 附录 A　关键信息契约清单（联调对照表）

> 所有跨系统消息统一信封：`msgId`（全局唯一，变量快照键）/ `taskId` / `activityId` / `pdfid` / `pdfkey` / `timestamp` / `source`。
> **SSR 版本坐标（v1.3 增补）**：`executionId`（git 分支键，持久）/ `taskTag`（taskId，分支标签，指向某 commit）。`taskId` 保留为对外别名，语义上等价于 `taskTag`；`executionId` 是分支级持久键。详见 [04 §3.1](./04-SSR运行时与git版本模型.md)。
> `msgId` 是 `getVariablesByMessageId(msgId, varnames)` 的取值键，随消息在途存在，**不长期存档**。

| # | 消息／事件 | 方向 | 触发时机 | 关键字段 | 消费方动作 |
|---|---|---|---|---|---|
| 1 | 处理事件（PROCESS_TASK） | ITSM → 子系统 | 节点激活 | executionId, taskId(=taskTag), activityId, bizRef, varnames | 订阅执行业务，完成后发回执 |
| 2 | 回执事件（TASK_CALLBACK） | 子系统 → ITSM | 业务处理完 | msgId, executionId, taskId(=taskTag), activityId, vars{} | 触发 `complete(taskId, msgId)` |
| 3 | FORMSCHEMA_REQUEST | ITSM → 子系统 | TASKUI 渲染 | userid, pdfkey, pdfid, activityid | 返回本系统 facet_schema[] |
| 4 | facet_schema（响应） | 子系统 → ITSM | 收到 REQUEST | id,name,type,sysid,required,readable,writable,expression,details | 按 activityId 的 renderPolicy 合并 |
| 5 | FORMDATA_READY | ITSM → 各子系统 | 表单提交、formdata 托管后 | userid, pdfkey, pdfid, activityid, formdataid | 生成业务 + 发二次处理消息；ITSM 同时登记 BACKUP_PLAN + 挂 Timer |
| 6 | GOVERN_TOPIC（人工兜底） | 运维台 → ITSM | 人工判定放行 | executionId, taskId(=taskTag), msgId, activityId, vars{}, operator, reason, source=GOVERN_TOPIC | 复用 `complete(taskId, msgId)`，留痕 operator+reason |
| 7 | COMPENSATE_EVENT（补偿） | ITSM → 子系统 | govern_strategy=ROLLBACK | executionId, taskId(=taskTag), activityId, bizRef, reason, source=GOVERN_TIMER | 执行冲正／撤销／释放占用，回执 compensated:true |
| 8 | 内部事件（完成／推进／清任务号） | 引擎内部 | complete 成功 | — | 不上 MQ、不发子系统 |

**字段约定**

- `bizRef`：业务单据号，补偿／冲正的定位依据，与 taskId 并列传递。
> - `executionId` / `taskTag`：分支级持久键 / 分支标签（见 04 §3.1）。消息同时带二者，消费方按 `executionId` 定位分支、`taskTag` 定位刻度；`taskId` 作为 `taskTag` 的对外别名保留，兼容既有契约。
- `vars` vs `varnames`：处理事件带 `varnames`（要什么），回执带 `vars`（给到什么）；缺失或读失败写 NULL。
- `source` 取值：`SUBSYSTEM`（自动回执）/ `GOVERN_TOPIC`（人工）/ `GOVERN_TIMER`（SLA 自动），用于审计区分"这单是系统回的还是人工放的"。
- `formdataid`：托管到 Mongo 的表单数据主键，固化合并后的 formschema + mergeAudit。

**幂等与事务**：#2 / #6 / #7 全部收敛到同一个 `complete(taskId, msgId)` 入口，幂等由引擎事务 + 任务号清除保证，无需各消息单独设计幂等键；`msgId` 同时作为 git commit trailer 的幂等/审计键（见 04 §5）。

> 事件模型语义与 complete 链路详见 [《01 流程内核契约》第三~五章](./01-流程内核契约.md#三事件模型)。

---

## 架构风险清单

| 风险点 | 风险描述 | 缓解措施 |
|---|---|---|
| AI 模板幻觉 | AIRender 生成不存在的 fieldId、非法组件、危险表达式 | BaselineUiCheck 强制校验；必须走完整 CI-CD 流水线；default 模板兜底回滚 |
| SchemaAST 升级致旧 AI 模板失效 | 流程定义发布升级 SchemaAST，存量 spaTemplate 版本不兼容 | 定时扫描标记 pending_review；禁止新绑定；告警通知改造；存量允许继续运行 |
| spatask 被绕过流程修改 | 人为绕过工单直接修改绑定配置 | 接口鉴权，仅 BPMN 服务账号写；审计日志；禁止普通账号调用 bind 接口 |
| AIRender 大模型服务不可用 | 无法生成新 AI 模板 | AI 生成为可选功能；default 模板完全不受影响；可切换备用大模型供应商 |
| 模板资产数量持续膨胀 | spa_template 草稿、历史模板不断累积 | 后台定期归档无用草稿；只归档不删除；CMDB 内按 CI 生命周期归档 |
| CMDB 缓存与主本不一致 | Mongo/Redis 渲染副本版本落后于 CMDB 主本，下发旧模板 | 缓存带 version，回源比对；流程定义发布/绑定变更主动失效；禁止写缓存当主本 |
| CMDB 不可用 | 资产主本不可读，新模板下发/缓存回源受阻 | 缓存副本可继续服务已缓存 templateId；default 基线模板兜底；CMDB 高可用 |

> 该清单同时服务内核容灾（complete 幂等、SLA Timer 持久化、Mongo/MySQL/Redis 高可用等，见 [《02 完整架构・表单与DevOps》9.4](./02-完整架构-表单与DevOps.md#94可靠性--容灾)）与视图资产治理。

---

## 附：整理者补充的骨架小节（待设计评审填充）

> 以下三节原文仅存在目录标题而无正文，按文档已确立的架构原则给出**骨架级条目**，用于后续评审补全。**不含虚构字段、参数或量化指标**，正式内容需由架构师确认后写入正文。

### 补充 A　跨系统交互时序（对应"端到端流程"的时序视角）

- **A.1 正常回执时序**：节点激活 → PROCESS_TASK → 子系统业务 → TASK_CALLBACK → complete → 推进。
- **A.2 表单提交时序**：TASKUI 提交 → formdata 托管 → FORMDATA_READY → 子系统生成业务 + 二次处理消息 → ITSM 流转。
- **A.3 SLA 超时时序**：Timer 到点 → warnAt 催办 → escalateAt → govern_strategy 分支（自动放行／等人／补偿）。
- **A.4 人工兜底时序**：运维台 GOVERN_TOPIC → 复用 complete → 引擎历史留痕。
- **A.5 补偿时序**：COMPENSATE_EVENT → 子系统冲正 → 回执 compensated → 补偿失败进 DLQ。
- **A.6 视图资产上线时序**：资产 reviewed → 变更工单 → 风险网关 → CI 门禁 → 测试 → 候选池 → 生产绑定 → 业务验收／回滚。

> 绘制约束：时序图仅使用附录 A 已定义的 8 类消息，不新增跨系统事件。

### 补充 B　部署视图（对应"整体架构全景图"的落地视角）

- **B.1 部署单元清单**：ITSM 编排层（Activiti + FormRenderService）、MQ 集群、MySQL、Mongo 副本集、Redis 高可用、业务子系统集群、可观测域组件。
- **B.2 网络与鉴权边界**：前端仅可达编排层 HTTP API；`/render/spatask/bind`、`/baseline-check` 仅对内（BPMN 服务账号）；子系统仅通过 MQ 与编排层交互。
- **B.3 环境划分**：test / staging / prod，由 spatask `envTag` 承载，绑定变更走工单。
- **B.4 容量与扩缩**：无状态节点可水平扩；MQ 消费者并发按 topic 配置；`FORMDATA_READY` 弹性扩缩。
- **B.5 容灾与降级**：FormRender 故障可切 default；AIRender 故障不影响新模板以外的能力；SLA Timer 由 JobService 持久化，重启不丢。

### 补充 C　消息契约版本与兼容策略（对应"关键消息契约清单"的演进视角）

- **C.1 版本字段**：统一信封是否引入 `schemaVersion`，及其与 `schemaAstVersion` 的关系（待定）。
- **C.2 兼容原则**：新增字段可选、不删改既有字段语义；消费方对未知字段忽略。
- **C.3 演进流程**：契约变更需同步更新附录 A 联调对照表，并评估对存量 spatask 绑定与 SchemaAST 版本的影响。
- **C.4 与 SchemaAST 升级的联动**：契约变更触发版本兼容扫描，参照 NFR 9.4 与风险清单"SchemaAST 升级致旧模板失效"。


---

# SSR 运行时与 git 版本模型

> **所属**：ITSM 企业服务集成架构设计 · 运行时实现模型
> **返回**：[README 索引](./README.md)
> **配套**：[01 流程内核契约](./01-流程内核契约.md)｜[02 完整架构・表单与DevOps](./02-完整架构-表单与DevOps.md)｜[03 附录与补充骨架](./03-附录与补充骨架.md)｜[05 TaskIDE 子模块设计](./05-TaskIDE子模块设计.md)
> **定位**：本文是 `01`／`02`／`03` 的**运行时实现模型**（架构基线，已拍板）。它对既有契约做**解释性升维，不改任何语义**——`complete(taskId,msgId)`、SLA Timer、GOVERN_TOPIC、COMPENSATE_EVENT 等契约原样保留，只是被赋予统一的容器／版本语义外壳。
> **状态**：11 项决策已全部拍板（见末章决策记录表）。本文从"探索性思考稿"转正为架构基线。

---

## 一、一句话钉死模型

> **Activiti 激活一个 UserTask = 构造一个 SSR 容器实例。流程引擎的"任务实例化"，就是"运行时容器编排"。**

- **SSR（SubSystemRuntime）**：流程实例在某时刻的"业务现场"运行时容器。由 SpaTask 拥有生命周期，管理 Context 的生命周期、可见性、版本；**不解释业务数据含义**。
- **BizInfoScope**：SSR 持有的卷宗（工作区内容），各子系统 Context 切片共存的容器。
- **BizContext**：各子系统的主权数据切片，地方自己那栏。
- **facet_schema**：描述 Scope 有哪些字段、类型、读写权（契约层）。
- **renderPolicy**：挂 activityId，描述本 Task 怎么渲染（表现层），与契约解耦。

**引擎变量 vs 挂载卷**：`ACT_RU_VARIABLE` 扁平 KV = 容器启动参数（引擎可见、用于路由判定）；BizInfoScope = 挂载卷（引擎不解析内容，只按 taskId 挂载）。

---

## 二、四喻 + 一等式（正交叠合）

| 视角 | 说法 | 管的边界 |
|---|---|---|
| 权力 | **中央—地方** | 中央(SSR)管议事规则，地方(BizContext)管自己的账 |
| 生命周期 | **SpaTask 封卷** | 一个现场一卷宗，完成即封 |
| 值继承 | **overlay 层 FS** | 只读下层 + 本层写时复制 + whiteout 遮蔽 |
| 版本/归档 | **git** | commitId 坐标、分支隔离、天然审计 |
| 编排 | **Activiti = 容器编排器** | Task 生老病死；不边干边改自己 |

"递归自循环"被明确**否掉**：不追求系统自举演化，只追求**配置全纳管 + 统一坐标 + 有向派生**。每一层只管下一层，元治理层走带外流程。

---

## 三、git 分支 = Task（核心落地模型）

### 3.1 物理形态（分支锚定 execution）

> **关键决策**：分支锚定 Activiti **executionId**，不是 taskId。Activiti 的 execution 是一棵树（并行网关分叉子 execution、会签多 execution、子流程嵌套 execution），**分支树同构于执行树**。execution 的继承关系(`parentId_`)直接锚定到分支，天然适配流程演化。

```
repo(bizRef)                              # 一个业务单据 = 一个仓库
├─ main                                   # 已封卷确定历史,只进不退
├─ exec/<executionId>                     # 分支 = execution(非 taskId)
│    └─ (属性: activityId / taskId / sysid…)
├─ exec/<childExecutionId>                # 子 execution = 子分支(并行/会签/子流程)
├─ govern/compensate/<id>                 # 补偿分支
└─ HEAD -> 当前生效 commitId
```

- **derive 父子关系 = execution.parentId_**，无需额外维护；
- 流程演化(加节点/改网关) → 执行树变化 → 分支拓扑跟着变；
- **executionId = 分支；taskId = 分支上的标签(tag)**，不是分支。tag 指向分支上某个 commit(该 Task 被处理的刻度)，一个 execution 生命周期内可串多个 Task = 一条分支上顺序打多个 tag；Task 重试 = tag 挪到新 commit(历史 tag 可留 `task/<id>@retry-n`)。tag 是稳定名，commitId 是它指向的不可变坐标——Dones 绑 tag、读时解成 commitId。
- **会签/多实例**：派生多个子 execution = 多条子分支(真分叉)，tag 打在各子分支上；join 时子分支 merge 回父分支。taskId 对外的稳定别名仍可用，但持久键是 executionId。

### 3.2 概念 → git 实体 全映射

| 概念 | git 实体 |
|---|---|
| 流程 | repo(bizRef) |
| 封卷历史 | main |
| **执行/任务上下文** | **分支 exec/&lt;executionId&gt;**（锚定 execution，非 taskId） |
| **taskId** | **分支标签(tag)**，指向分支上某 commit；非分支本身 |
| derive 继承 | checkout -b <基线commitId>（父子=execution.parentId_） |
| 用户点待办 | 定位/建 execution 分支 + RenderService 铺 schema |
| RenderService | 分支初始化器；**schema 写入 Mongo(缓存)，页面读 Mongo** |
| 子系统回执 | **框架自动**写入对应 execution 分支的独立 commit |
| 主权校验 | commit 时校验 sysid 路径权限 |
| blame/审计 | git log / blame（schema 每 Task 一份，审计直读） |
| 幂等 | msgId → commit 去重 |
| complete | merge --no-ff 回父分支/main |
| **并行合并** | **多子 execution 分支按 complete 完成时间顺序串行 merge** |
| commitId | CMDB 坐标（git_url + commitId） |
| 合并裁决 | MergeStrategy SPI（override/combine/strict…） |
| 补偿 | 从旧 commit 开 govern 分支，定位到具体提交反做 |
| 重试 | 丢弃分支 → 从同一基线重切 |
| 工作区清理 | Mongo 文档 TTL=SLA，到期走运维审计审批，serviceTask 归档 |
| 审计 | git 历史本身 |

### 3.3 完整链路

```
流程启动 → 建 repo(bizRef), main 初始 commit(空基线)
点待办   → Activiti 激活 UserTask(建/定位 execution)
        → git checkout -b exec/<executionId> <父execution基线commit>  # derive,父子=parentId_
        → RenderService 异步把 schema 写入 Mongo(缓存),页面读 Mongo 渲染
        → 分支先建先返回可进页面,schema 铺完推送刷新
共奏     → 子系统回执由框架自动写入对应 execution 分支 = 独立 commit
complete → merge --no-ff 回父分支(顶层回 main) → 新 commitId → 入 CMDB CI
        → 删 execution 分支;Mongo 工作区设 TTL=SLA 待清理
并行     → 各子 execution 各写各分支 → join 按 complete 完成时间顺序串行 merge(冲突走 MergeStrategy)
串行     → 单 execution 线性 commit
补偿     → 从旧 commit 开 govern 分支 → merge 补偿结论
重试     → 丢弃旧分支 → 从同一基线重切
 Mongo清理 → 文档 TTL=SLA 到期 → 运维审计审批 → serviceTask 归档深处(git 已封卷,Mongo 可回收)
```

### 3.4 并行/串行的统一处理（因绑定 execution 而消解）

因分支锚定 execution，并行不再是特例：
- **串行**：单 execution，线性 commit，complete 时 merge 回父/main；
- **并行网关/会签/多实例**：Activiti 分叉多个子 execution → 多个子分支各写各的；join 时**按各分支 complete 完成时间先后串行 merge 回父分支**，后 merge 者遇冲突交 MergeStrategy 裁决；
- 子流程：嵌套 execution → 嵌套分支，结束 merge 回父。

"是否含并行节点"不再是需要纠结的开放问题——执行树怎么长，分支树就怎么长。

---

## 四、要害约束（照搬 git 会翻车处）

1. **commit ≠ complete（两层提交）**
   - 子系统写切片 commit = 分支内中间态草稿落笔，不进 main，不判定 Task 完成；
   - complete = 整条分支 merge 回 main = 定稿盖章，才产生入 CMDB 的 commitId；
   - Task 丢弃/重试 → 整条分支连同其上的子系统 commit 一起扔。

2. **schema ≠ data**
   - RenderService 写的是表单骨架(schema+renderPolicy 合成)，只读基线；
   - 用户/子系统填的是值(slices/<sysid>)，主权切片；
   - 揉进一个大 JSON 会毁掉 blame —— 必须一字段/一切片一文件、一 Task 一目录/分支。

3. **main 只进不退**
   - 禁 force push、禁改写历史；已入 CMDB 的 commitId 永远有效；
   - merge 走 --no-ff 保留 Task 边界；
   - 改的是"绑定指针"(如 spatask 绑定指向哪个 commitId)，不是历史。

4. **git 是归档/版本原语，不是在线库**
   - 运行中高频读写走 Mongo 工作区（只存当前活 Task）；
   - git 只在 complete 封卷、derive 物化、审计重放三个时刻碰；
   - 别把 git 当运行时数据库（无行锁、无查询、无部分写）。

5. **主权 git 不管，SSR 层管**
   - git 认路径不认归属；越权写(改别人 sysid 切片)在 SSR commit 时校验拦截；
   - 层模型管"值怎么继承"，主权模型管"谁能写哪"，两者正交。

6. **大对象不进 git**
   - 附件/影像/大报文走对象存储，git 只存引用+hash（git-lfs 思路）。

7. **封卷异步**
   - commit/merge 挂在 complete 成功之后，不进引擎命令事务；
   - git 慢/可失败，失败进 DLQ 重试，不回滚已推进的流程。

---

## 五、审计 = git 历史本身（最天然的审计）

审计不是旁路加出来的功能，是模型跑起来的**副产品**——凡发生过的写入就在历史里，没在历史里就是没发生过。

### 5.1 六套散落口径收敛成一套

| 原审计来源 | git 对应 |
|---|---|
| 引擎历史表(节点轨迹) | main merge 历史(--no-ff 保留 Task 边界) |
| Mongo version(留痕) | commit 链 |
| msgId 日志(回执追溯) | commit 元数据 msgId |
| mergeAudit(合并审计) | merge commit + 冲突裁决 |
| GOVERN operator+reason | source=GOVERN_TOPIC 的 commit |
| 补偿留痕 | 补偿分支 commit |

### 5.2 天然获得的三能力

- **可重放**：任意 commitId 原样重建当时现场(schema+值)；
- **可证明**：commit hash 密码学指纹，对接财务/法务/外部审计是硬通货；
- **可问责**：source 区分 SUBSYSTEM/AI_AGENT/GOVERN_TOPIC/GOVERN_TIMER，AI 参与决策合规性站得住。

### 5.3 审计查询规约：结构化 commit + git log 过滤（不建旁路索引）

commit message 用 git 原生 trailer 块，正文给人、trailer 给机器过滤：

```
finance: update amount

来自财务子系统回执, 调整存货金额

Task-Id: act_finance_post-8f2a1c
Biz-Ref: PO-2024-001
Activity-Id: act_finance_post
Sys-Id: fin-system
Msg-Id: cb-7c1e9a2b
Source: SUBSYSTEM
Operator: fin-system
Confidence: -
Change: slices/fin/amount.json 95000 -> 99900
```

常用查询：

```bash
git log --grep='^Biz-Ref: PO-2024-001'              # 这单全程
git log --grep='^Task-Id: act_finance_post-8f2a'    # 某 Task 所有写入
git log --grep='^Sys-Id: fin-system' --patch -- slices/   # 某系统改过的字段
git log --grep='^Source: GOVERN_TOPIC'              # 只看人工放行
git log --follow -- slices/fin/amount.json          # 某字段完整变更史
git log --grep='^Source: AI_AGENT'                  # AI 参与的决策
```

**投影层边界**：结构化 commit 覆盖 ~90% 查询；跨 bizRef 聚合统计/全文模糊/大范围扫才挂只读投影(从 commit log 解析、可随时丢弃重建)。git 是真相源，投影是可选加速器，别反过来。

**三条规约钉死**：
1. trailer 键固定：Task-Id / Biz-Ref / Activity-Id / Sys-Id / Msg-Id / Source / Operator / Confidence / Reason / Compensates-Commit，不自由新增；
2. Msg-Id 必填且唯一（同时是幂等键+审计键）；
3. commit message 由框架生成，子系统只提供 {sysid,msgId,changes[]}，不手写。

---

## 六、CMDB 坐标（"成果进 CMDB"的正解）

不用另设资产版本字段，git commit hash 天生是版本标识。

```
CI: itsm_ssr_snapshot
  ciId: ssr-<taskId>
  type: SSR_SNAPSHOT
  attrs:
    git_url / commitId          # 统一坐标
    bizRef / taskId / activityId
    parent: {git_url, commitId} # derive 来源
    source / operator / reason
  relations:
    belongsTo: bizRef 单据
    derivedFrom: 上游 CI
    producedBy: activityId
```

spa_template、流程定义、CI/CD 流水线定义等其它 CI 挂同一套 git_url+commitId —— "ITSM-DEVOPS 全部成果"用一种坐标统一索引，即最早想要的闭环，但**无递归自修改**。

- snapshot CI 一旦写入不可变(对应不可变 commit)；可变的是"绑定指针"，不是历史。

---

## 七、与既有架构的兼容（不改契约）

| 既有契约 | 本模型中的语义 |
|---|---|
| complete(taskId,msgId) | 不变；封卷 merge 挂其后异步触发 |
| 幂等(任务号清除) | 不变；叠加 msgId→commit 去重 |
| SLA Timer / GOVERN_TIMER | 不变；超时动作产生 source=TIMER 的 commit |
| GOVERN_TOPIC 人工兜底 | 不变；人工放行产生 source=GOVERN_TOPIC 的 commit |
| COMPENSATE_EVENT | 不变；补偿=从旧 commit 开 govern 分支 |
| MergeStrategy SPI | 不变；下沉为 git merge 冲突裁决器 |
| renderPolicy(挂 activityId) | 不变；RenderService 铺 schema 时合成 |

**结论**：本模型是**解释性升维**，只加运行时层(SSR)+版本层(git)，不改任何已有契约与事件模型。

---

## 八、决策记录（已拍板）

1. **SSR 粒度 = Task 级独立，分支锚定 execution**：每 Task(execution) 一分支，流程级不设可变大 Scope；跨任务靠 bizRef 串链 + derive 切分支。**分支层级绑定 Activiti execution，execution 继承关系(parentId_)直接锚定到分支**，天然适配流程演化。分支命名 `exec/<executionId>`；**taskId = 分支标签(tag)，非分支**——tag 指向分支上某 commit，一 execution 多 Task=一分支多 tag，重试=tag 挪新 commit；Dones 绑 tag 读时解 commitId。会签多子 execution=多子分支、tag 打在子分支、join 时 merge 回父。
2. **schema 每 Task 一份，不共享**：每 Task 分支自包含一份 schema，任务上下文更清晰；审计时直接读取本分支 schema，不回源拼装。
3. **RenderService 写 Mongo，页面读 Mongo**：分支先建先返回可进页面；RenderService 把 schema 异步写入 Mongo(缓存层)，页面读 Mongo 渲染，schema 铺完推送刷新。数据可缓存。
4. **子系统回执自动写入 task 分支**：回执字段由框架自动写入对应 execution 分支(独立 commit)，子系统不手写 commit message。
5. **并行问题因绑定 execution 而消解**：串行=单 execution 线性 commit；并行=多子 execution 多分支，join **按 complete 完成时间顺序串行 merge**，冲突走 MergeStrategy。无需再纠结"是否含并行节点"。
6. **Mongo 工作区清理 = TTL + SLA + 运维审批归档**：Mongo 文档设失效时间 TTL=SLA，到期走运维审计审批流程，审批后由 serviceTask 归档深处。git 已封卷，Mongo 只是可回收缓存。

### 衍生问题·已拍板（第二轮）

- **A. schema 在 execution 分支内不建子目录**：**git 天然按提交时间组织成时间线**，无需人为按 taskId 分子目录/子路径。同一 execution 生命周期内的多份 schema，就是分支时间线上的顺序 commit；需要区分时靠 commit trailer 的 `Task-Id` 过滤，而非目录结构。目录是静态分区，与"Task 是有生命周期的线索"相悖。
- **B. Mongo TTL 清理不在本系统核心范围**：清理流程已**单独成流程**处理，不是 ITSM-DEVOPS 的任务核心。本系统只负责"Task 完成 → 工作区可清"，具体保留期/重试豁免/清理调度由独立清理流程拥有。
- **C. merge 时序锚定 Activiti execution 生命周期（不用物理时钟）**：绑定 `ExecutionListener`，以 **execution 的 `EVENT_DESTROY` 销毁时刻作为该分支合并处理、打 merge_commit 的依据**。即 merge 顺序由 Activiti 引擎的执行生命周期事件决定，而非跨节点物理时间，天然规避时钟偏差；并行 join 的合并由引擎销毁事件驱动，而非墙钟排序。
- **D. D 为笔误**："归档深处"实为**"归档删除"**。serviceTask 做的是归档后删除 Mongo 工作区（git 已封卷，Mongo 缓存可删），不涉及另建冷存储/归档仓库形态。
- **E. schema 未就绪的页面态 = task description + 流程图状态 + 加载态**：分支已建、schema 未铺完时，页面先展示 **task 描述(description) + 流程图当前节点状态**，配加载态；schema 铺完推送后刷新出表单。不显示空白或骨架屏。

---

## 九、术语映射（旧概念 → SSR/git 概念）

| 旧说法 | SSR 模型说法 |
|---|---|
| 流程变量 / 任务上下文 | BizInfoScope（挂载卷） |
| 任务号索引的 Mongo 文档 | Task 分支的工作区 |
| 表单字段 | facet_schema 描述的切片字段 |
| 表单渲染 | renderPolicy 合成 + RenderService 铺 schema |
| 回执 | 子系统写入的独立 commit |
| 单据归档 | merge 回 main + commitId 入 CMDB |
| 补偿/冲正 | 从旧 commit 开 govern 分支 |
| 审计日志 | git log / blame（结构化 trailer 过滤） |


---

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
