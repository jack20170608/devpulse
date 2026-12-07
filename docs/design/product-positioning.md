# 产品定位：个人执行工作台 / Product positioning: personal execution workbench

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

**状态 / Status**：权威定位（2026-12-07）/ Authoritative positioning (2026-12-07)

本文是产品定位的唯一权威来源。其他文档与本文冲突时，以本文为准；与执行引擎有关的定位见 [产品定位与竞品分析](positioning.md)，问题研究见 [个人工作台：痛点与产品方向](personal-workbench.md)，实施计划见 [个人 DevOps 工作台：产品提案与实施计划](workbench-proposal.md)，打包形态见 [产品形态](product-shape.md)。

## 中文

### 1. 一句话

devpulse 是**单用户、本地优先的个人执行工作台**：把项目、workflow、运行记录、产物和失败原因放在同一个界面里，能启动、跟随、对比、回放和排障。

### 2. 用户与问题

目标用户是负责内部系统的软件开发者或 DevOps 工程师，通常在自己的机器上工作。真实痛点是：

- 工作分散在仓库、脚本、CI、Jira、扫描和监控系统之间；
- 重复操作多，参数、环境、顺序容易出错；
- 跑完才知道结果，失败后要来回翻日志；
- 远程 CI 太重、太远，本地脚本又不可视、不可回查。

工作台不替代原系统，也不接管团队审批；它让**执行、证据和下一步**在一个地方可见、可操作。

### 3. 产品形态

| 界面 | 责任 |
|---|---|
| Workspace | 项目/工作区列表、Today（在跑、失败、待处理）、workflow 与 run 入口 |
| Workflow | DAG 预览、参数、最近运行、直接发起 |
| Run | DAG / Timeline / Tasks / Logs / Artifacts；启动、取消、重试；两次运行对比；静态导出 |

原则：

- **Run 是核心对象**，不是流水线、构建或聊天会话；
- 默认只读展示；启动、取消、重试等动作要确认并留记录；
- 人看工作台，agent 通过接口使用同一份执行事实；
- 工作台不是大屏：首页回答“现在、接下来、哪里坏了”，不做通用 BI。

### 4. 能力边界

**做**

- 本地 DAG 执行、长驻进程、事件流、历史、产物；
- 工作台：发起、跟随、对比、回放、排障；
- 单用户本机认证、审批与审计；
- Jira/git 等集成按真实使用逐步接入。

**不做**

- 多用户、账号与权限体系、集中部署、组织级管理后台；
- 远程执行、容器隔离、沙箱；
- 通用 BI、趋势大屏、插件市场；
- 完整 CI DSL、表达式语言、拖拽式流程编辑器；
- 自研 Agent 循环、工具调用框架或模型路由；
- 把模型当成执行事实源，或让模型绕过审批调用 shell。

### 5. LLM 接口

工作台和 LLM 的关系是“宿主 + 执行接口”，不是把产品变成 agent harness。以下是接口方向；截至本文，ACP 宿主与 MCP server 尚未实现。三种接入共用同一份 `RunService`、事件日志和审批：

| 接入 | 方向 | 用途 |
|---|---|---|
| ACP 客户端 | 工作台 → 本地 agent | 在工作台内开会话，agent 负责探索和起草，工作台负责展示、权限和回放 |
| MCP server | 外部 agent → 工作台 | 列 workflow、发起运行、查询状态、读日志与产物；只暴露已登记流程 |
| 直接模型 API | 工作台 → 模型 | 只读解释/总结/起草，不进入 agent 循环 |

规则：

- **不做自研 agent loop**；允许工作台作为 ACP 客户端宿主外部 agent；
- MCP 工具少而语义化，不提供任意命令执行；
- 默认只读或只提案；启动、取消、重试等动作需要确认；
- 记录 `actor=human|agent`；凭证不进入日志、MCP 返回或模型上下文；
- ACP 与 MCP 默认只绑定回环；不给模型直接 shell。

ACP 管“模型怎么进来”，MCP 管“模型怎么碰执行”；两者可以同时存在，不互为替代。

### 6. 与执行引擎的关系

| 层 | 模块 | 职责 |
|---|---|---|
| 调度 | `devpulse-core` | 纯 DAG：校验、就绪队列、取消 |
| 执行 | `devpulse-execution` | 配置、计划、指纹、运行编排 |
| 进程 | `devpulse-plugin/bash` | Bash、daemon、环境采集 |
| 持久化 | `devpulse-storage` | 运行、事件、历史、产物 |
| 服务 | `devpulse-server` | 回环 HTTP/SSE、工作流文件、看板 |
| 客户端 | `devpulse-cli` | 命令入口、提交与跟随 |
| 界面 | `dashboard.html` | 工作台的三块界面 |

工作台只消费服务端事实，不新增第二套运行状态。

### 7. 判断标准

新增工作台功能时，三问都满足才做：

1. 是否让 run 更容易发起、理解或排障？
2. 是否保持单用户、本地优先，且没有外部服务也能工作？
3. 是否不引入新的执行事实源或第二套权限模型？

执行引擎自身的取舍仍按 [positioning.md](positioning.md) 的四条特征判断；该文档不再约束工作台层。

### 8. 文档分工

| 文档 | 角色 |
|---|---|
| 本文 | 产品定位与边界的唯一权威 |
| [positioning.md](positioning.md) | 执行引擎层定位与竞品边界 |
| [personal-workbench.md](personal-workbench.md) | 问题研究与长期企业场景，不是当前范围 |
| [workbench-proposal.md](workbench-proposal.md) | 实施计划、决定台账与阶段 |
| [product-shape.md](product-shape.md) | 单二进制、服务端/客户端分工 |
| [server-api.md](server-api.md) | 服务端接口与认证 |
| [client-server-model.md](client-server-model.md) | 客户端/服务端模型与存储 |

## English

### 1. One sentence

devpulse is a **single-user, local-first personal execution workbench**: it keeps projects, workflows, runs, artifacts, and failure reasons in one place, and lets you start, follow, compare, replay, and debug runs.

### 2. Users and problems

The target user is a software developer or DevOps engineer responsible for internal systems, usually working on their own machine. The real problems:

- work is spread across repositories, scripts, CI, Jira, scanners, and monitoring;
- repetitive operations are error-prone in parameters, environment, and ordering;
- results arrive only at the end, and failures require digging through logs;
- remote CI is heavy and distant, while local scripts are opaque and leave no history.

The workbench does not replace source systems or take over team approvals. It makes **execution, evidence, and next steps** visible and actionable in one place.

### 3. Product shape

| Surface | Responsibility |
|---|---|
| Workspace | Projects/workspaces, Today (running, failed, waiting), workflow and run entry points |
| Workflow | DAG preview, parameters, recent runs, start |
| Run | DAG / Timeline / Tasks / Logs / Artifacts; start, cancel, retry; compare two runs; static export |

Principles:

- **The run is the core object**, not a pipeline, build, or chat session;
- read-only by default; start/cancel/retry require confirmation and leave a record;
- humans use the workbench, agents use the same execution facts through interfaces;
- the workbench is not a wallboard: the home view answers "now, next, what broke", not general BI.

### 4. Boundaries

**In scope**

- local DAG execution, long-running processes, event stream, history, artifacts;
- workbench: start, follow, compare, replay, debug;
- single-user local authentication, approval, and audit;
- Jira/git and similar integrations as real usage requires them.

**Out of scope**

- multi-user accounts and permissions, central deployment, organization admin;
- remote execution, container isolation, sandboxes;
- general BI, trend dashboards, plugin marketplaces;
- a full CI DSL, expression language, or drag-and-drop editor;
- a self-built agent loop, tool-calling framework, or model router;
- treating a model as the execution source of truth, or letting it bypass approvals to run shell.

### 5. LLM interface

The relationship is "host + execution interface", not turning the product into an agent harness. The integrations below are the direction; as of this document, ACP hosting and the MCP server are not implemented. Three integrations share one `RunService`, event log, and approval path:

| Integration | Direction | Purpose |
|---|---|---|
| ACP client | workbench → local agent | host a session in the workbench; the agent explores and drafts, the workbench shows, gates, and replays |
| MCP server | external agent → workbench | list workflows, start runs, query status, read logs and artifacts; only registered workflows |
| Direct model API | workbench → model | read-only explain/summarize/draft, outside the agent loop |

Rules:

- **do not build an agent loop**; the workbench may host an external agent as an ACP client;
- MCP tools stay few and semantic; no arbitrary command execution;
- read-only or propose-only by default; start/cancel/retry require confirmation;
- record `actor=human|agent`; credentials never enter logs, MCP responses, or model context;
- ACP and MCP bind to loopback by default; the model never gets a raw shell.

ACP is how a model enters the workbench; MCP is how a model touches execution. They coexist and are not alternatives.

### 6. Relationship to the execution engine

| Layer | Module | Responsibility |
|---|---|---|
| Scheduling | `devpulse-core` | pure DAG: validation, ready queue, cancellation |
| Execution | `devpulse-execution` | configuration, plan, fingerprints, run orchestration |
| Process | `devpulse-plugin/bash` | Bash, daemons, environment collection |
| Persistence | `devpulse-storage` | runs, events, history, artifacts |
| Service | `devpulse-server` | loopback HTTP/SSE, workflow files, dashboard |
| Client | `devpulse-cli` | command entry, submit and follow |
| UI | `dashboard.html` | the three workbench surfaces |

The workbench consumes server facts only; it adds no second execution-state model.

### 7. Decision test

A new workbench feature must pass all three:

1. Does it make a run easier to start, understand, or debug?
2. Does it stay single-user and local-first, and work without external services?
3. Does it avoid introducing a new execution source of truth or a second permission model?

Trade-offs inside the execution engine still follow the four traits in [positioning.md](positioning.md); that document no longer governs the workbench layer.

### 8. Document map

| Document | Role |
|---|---|
| This document | the only authority on product positioning and boundaries |
| [positioning.md](positioning.md) | execution-engine positioning and competitors |
| [personal-workbench.md](personal-workbench.md) | problem research and long-term enterprise context, not current scope |
| [workbench-proposal.md](workbench-proposal.md) | implementation plan, decisions, phases |
| [product-shape.md](product-shape.md) | one binary, server/client split |
| [server-api.md](server-api.md) | server API and authentication |
| [client-server-model.md](client-server-model.md) | client/server model and storage |
