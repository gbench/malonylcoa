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
