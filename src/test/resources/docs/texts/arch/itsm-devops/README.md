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
