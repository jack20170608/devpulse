# 模块架构导航 / Module architecture index

[中文](#中文) | [English](#english)

## 中文

[项目首页](../readme.MD)

原集中式架构正文已按 Maven 模块拆分，本文仅保留导航。使用说明位于各模块根目录的 `README.md`；构建与 JAR 示例均以仓库根目录为工作目录。

### 模块架构

| 模块 | 职责 |
|------|------|
| [`devpulse-common`](devpulse-common/architecture.md) | 跨模块共享通用代码 |
| [`devpulse-core`](devpulse-core/architecture.md) | 纯 DAG 调度：图校验、就绪队列、虚拟线程调度与协作取消（零依赖） |
| [`devpulse-plugin`](devpulse-plugin/architecture.md) | 执行插件聚合：每个插件独立成模块，只依赖 `devpulse-core` |
| [`devpulse-plugin/bash`](devpulse-plugin/bash/architecture.md) | Bash 执行插件：进程执行、Daemon 管理、环境采集与 `TaskHistory` 接缝 |
| [`devpulse-storage`](design/relational-storage.md) | 运行状态的关系型存储、schema 迁移与复用索引 |
| [`devpulse-execution`](devpulse-execution/architecture.md) | 执行内核：配置解析、计划、指纹、运行编排与运行记录 |
| [`devpulse-opencode`](devpulse-opencode/architecture.md) | opencode 桥接：append-only 文件通道、宿主/sandbox 角色与 opencode HTTP 客户端；另见[审查意见](devpulse-opencode/review.md) |
| [`devpulse-server`](devpulse-server/architecture.md) | 本地服务端：回环 HTTP、JAX-RS + Jackson、工作流文件与健康/环境端点 |
| [`devpulse-cli`](devpulse-cli/architecture.md) | 统一 CLI：入口装配、workflow 命令与呈现 |
| [`devpulse-dist`](devpulse-dist/architecture.md) | devpulse 归档、校验与安装 |
| [`devpulse-dependencies`](devpulse-dependencies/architecture.md) | 外部依赖与构建版本继承 |
| [`devpulse-bom`](devpulse-bom/architecture.md) | 内部可消费模块版本 |

### 专题文档

| 文档 | 内容 |
|------|------|
| [GraalVM 原生镜像踩坑清单](research/native-image-pitfalls.md) | 打包原生可执行文件时的元数据、资源、构建期初始化与平台差异 |
| [数据库层资料汇编](research/database-layer-research.md) | 持久层设计与实现的外部资料索引 |
| [core + plugin 演进预研](research/core-plugin-evolution.md) | 何时引入执行器 SPI、三条路线对比与反模式清单 |
| [MCP 接入预研](research/mcp-integration.md) | stdio MCP server、协议版本、工具面、长任务与安全边界 |
| [Freehand 研究](research/freehand-agent-harness.md) | 微软的极简 agent harness：一个 bash 工具、模型自管上下文、meter，以及对 devpulse 的边界与借鉴 |
| [Orca 研究](research/orca-agent-ide.md) | Stably 的 agent IDE：worktree 隔离、ACP 结构化聊天、编排协议、远程 runtime，以及对 devpulse 的可借鉴点与不采纳项 |
| [YAML 还是专用 DSL](research/yaml-vs-dsl-workflow.md) | 任务流描述方式对比：YAML schema + 受限表达式、外部 DSL、宿主语言 SDK 的取舍 |
| [产品定位：个人执行工作台](design/product-positioning.md) | 产品定位与边界的唯一权威 |
| [REST API 风格规范](design/rest-api-style.md) | URL/方法/状态码、并发、错误、分页、版本与现状差距 |

### 依赖与文档边界

Jira CLI 已迁移至独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli)，不再属于本 Maven reactor。执行链路是 CLI → 本地服务端 → `devpulse-execution` → `devpulse-core` / `devpulse-plugin/bash` / `devpulse-storage`；CLI 把 workflow 命令与服务端子命令装配成一个可执行文件，发行模块只打包 CLI。core 不注册命令或动态加载工具。Bash 插件负责进程、日志和历史；Daemon 支持就绪及健康监测，由用户管理停止。产品定位见[个人执行工作台](design/product-positioning.md)。

技术栈及仓库约束见 [Copilot 仓库指令](../.github/copilot-instructions.md)。原使用说明路径保留双语迁移页，不重复维护正文。

## English

[Project home](../readme.MD)

The former monolithic architecture document has been split by Maven module; this page retains navigation only. Usage guides live in each module root as `README.md`; build and JAR examples use the repository root as their working directory.

### Module architecture

| Module | Responsibility |
|--------|----------------|
| [`devpulse-common`](devpulse-common/architecture.md) | Shared common code |
| [`devpulse-core`](devpulse-core/architecture.md) | Pure DAG scheduling: graph validation, ready queue, virtual-thread dispatch, cooperative cancellation (zero dependencies) |
| [`devpulse-plugin`](devpulse-plugin/architecture.md) | Execution plugin aggregation: each plugin is its own module and depends only on `devpulse-core` |
| [`devpulse-plugin/bash`](devpulse-plugin/bash/architecture.md) | Bash execution plugin: process execution, daemons, environment collection, and the `TaskHistory` seam |
| [`devpulse-storage`](design/relational-storage.md) | Relational run state, schema migrations, and the reuse index |
| [`devpulse-execution`](devpulse-execution/architecture.md) | Execution kernel: configuration, plan, fingerprints, run orchestration, and run records |
| [`devpulse-opencode`](devpulse-opencode/architecture.md) | opencode bridge: append-only file channel, host/sandbox roles, and the opencode HTTP client; see also the [review](devpulse-opencode/review.md) |
| [`devpulse-server`](devpulse-server/architecture.md) | Local server: loopback HTTP, JAX-RS + Jackson, workflow files, health and environment endpoints |
| [`devpulse-cli`](devpulse-cli/architecture.md) | Unified CLI: entry assembly, workflow commands, and presentation |
| [`devpulse-dist`](devpulse-dist/architecture.md) | devpulse archive, checksums, and installation |
| [`devpulse-dependencies`](devpulse-dependencies/architecture.md) | External dependencies and inherited build versions |
| [`devpulse-bom`](devpulse-bom/architecture.md) | Consumable internal module versions |

### Topic guides

| Document | Subject |
|----------|---------|
| [GraalVM native image pitfalls](research/native-image-pitfalls.md) | Metadata, resources, build-time initialization, and platform differences when packaging a native executable |
| [Database layer resources](research/database-layer-research.md) | External reading list for persistence design and implementation |
| [Evolving core into a plugin host](research/core-plugin-evolution.md) | When to introduce an executor SPI, three options compared, and anti-patterns |
| [MCP integration research](research/mcp-integration.md) | stdio MCP server, protocol generations, tool surface, long tasks, and security boundaries |
| [Freehand research](research/freehand-agent-harness.md) | Microsoft's minimal agent harness: one bash tool, model-managed context, a meter, and the boundary and lessons for devpulse |
| [Orca research](research/orca-agent-ide.md) | Stably's agent IDE: worktree isolation, ACP structured chat, an orchestration protocol and remote runtimes, with the lessons and non-goals for devpulse |
| [YAML or a dedicated DSL](research/yaml-vs-dsl-workflow.md) | Comparing workflow authoring: YAML schema plus restricted expressions, external DSLs, and host-language SDKs |
| [Product positioning: personal execution workbench](design/product-positioning.md) | The only authority on product positioning and boundaries |
| [REST API style guide](design/rest-api-style.md) | URLs, methods, status codes, concurrency, errors, paging, versioning, and current gaps |

### Dependency and documentation boundaries

The Jira CLI has moved to the standalone [jira-cli project](https://github.com/jack20170608/jira-cli) and is no longer part of this Maven reactor. The execution path is CLI → local server → `devpulse-execution` → `devpulse-core` / `devpulse-plugin/bash` / `devpulse-storage`. The CLI assembles workflow commands and the server subcommand into one executable; distribution packages only the CLI. Core neither registers commands nor dynamically loads tools. The Bash plugin handles processes, logs, and history; daemons support readiness/health monitoring and user-managed stopping. For product positioning, see [personal execution workbench](design/product-positioning.md).

See the [Copilot repository instructions](../.github/copilot-instructions.md) for the technology stack and repository constraints. Former usage paths retain bilingual migration pages rather than duplicate content.
