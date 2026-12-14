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
