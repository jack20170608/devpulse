# devpulse

[中文](#中文) | [English](#english)

## 中文

devpulse 是基于 Java 21 和 Maven 的**个人执行工作台**：单用户、本地优先，围绕项目、workflow 和运行记录工作。`devpulse` 是唯一入口，读取 `.workflow/<id>.yaml`，通过 Bash 执行 DAG，并提供本地看板；MCP 执行接口规划中。Jira CLI 已迁移至独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli)。安装与升级见 [发行与安装](devpulse-dist/README.md)。

### 快速开始

在仓库根目录运行（Windows 使用 Git Bash）：

```bash
bash build.sh cli
bash run.sh --help
java -jar devpulse-cli/target/devpulse.jar --help
bash run.sh server start          # 本地看板：http://127.0.0.1:18080
```

`build.sh` 默认构建全部模块，也支持 `bash build.sh cli|dist` 按需构建，`--clean` 可清理所选模块的旧产物；`dist` 目标始终先清理再打包。`run.sh` 构建并运行统一入口，不会修改父终端的环境变量。安装与发行包见 [发行与安装](devpulse-dist/README.md)。运行 JAR 需要 Java 21 或更高版本；实际执行 `run` 和 `doctor` 还需要 Bash。

### 产品定位

devpulse 当前是**单用户、本地优先的个人执行工作台**：围绕项目、workflow、运行记录、产物和失败原因工作，能启动、跟随、对比、回放和排障。执行引擎本身坚持"本地、无容器、Bash 原生、有状态"：YAML 描述 DAG，调度器决定顺序与并发，长驻进程按就绪状态放行后继，每次执行留下可回查的记录。产品定位与边界见 [产品定位：个人执行工作台](docs/design/product-positioning.md)；执行引擎的竞品边界见 [产品定位与竞品分析](docs/design/positioning.md)。

### 文档导航

| 文档 | 内容 |
|------|------|
| [Workflow 命令说明](docs/devpulse-cli/pulse-commands.md) | 任务配置、执行、审阅、状态与长驻进程 |
| [三栏工作台与 AI 对话](docs/design/workbench-ui.md) | 界面草图、实现状态、运行历史、任务结果与对话引用 |
| [任务结果可视化](docs/design/task-result-visualization.md) | Result 面板、循环项、输出与数据边界 |
| [Core 使用说明](devpulse-core/README.md) | 纯 DAG 调度：图定义、就绪队列与协作取消 |
| [Bash 插件使用说明](devpulse-plugin/bash/README.md) | Bash 执行、Daemon 管理与环境采集 |
| [devpulse CLI 使用说明](devpulse-cli/README.md) | 统一入口与命令导航 |
| [发行与安装](devpulse-dist/README.md) | 本地构建安装、升级与卸载 |
| [Jira CLI](https://github.com/jack20170608/jira-cli) | 独立项目的连接配置、Issue 操作与 Markdown 边界 |
| [模块架构导航](docs/architecture.md) | 按 Maven 模块组织的架构设计 |
| [产品定位：个人执行工作台](docs/design/product-positioning.md) | **产品定位与边界的唯一权威**：用户、形态、能力边界、LLM 接口 |
| [产品定位与竞品分析](docs/design/positioning.md) | 执行引擎与 shell 的边界、竞品对比与设计准则 |
| [个人工作台：痛点与产品方向](docs/design/personal-workbench.md) | 企业内部工作的长期研究，不是当前产品范围 |
| [个人 DevOps 工作台：产品提案与实施计划](docs/design/workbench-proposal.md) | 定位边界、决定台账、关键设计与分阶段计划 |
| [产品形态：一个二进制](docs/design/product-shape.md) | 服务端与客户端的分工、命名、YAML 数据化与实施顺序 |
| [服务端接口设计](docs/design/server-api.md) | 进程模型、认证、端点、错误码与事件流 |
| [Copilot 仓库指令](.github/copilot-instructions.md) | 技术栈、编码、文档及构建规范 |

### Maven 模块

```text
devpulse-dependencies/   外部依赖版本
devpulse-bom/            内部产物版本
devpulse-core/           纯 DAG 调度（零依赖）
devpulse-plugin/         执行插件聚合（POM）
  bash/                  Bash 执行插件：进程、Daemon 与环境采集
devpulse-storage/        运行状态持久化（H2 + JDBI）、schema 迁移与复用索引
devpulse-execution/      执行内核：配置解析、计划、指纹与运行编排
devpulse-server/         本地服务端：回环 HTTP/SSE、工作流文件与看板（MCP 端点规划中）
devpulse-cli/            统一 CLI：入口、Workflow 命令与服务端子命令
devpulse-dist/           发行包
```

前端工作台项目位于 `devpulse-workbench/`（Next.js + Tailwind CSS），可以导出为静态资源并打进 devpulse-server；当前是可交互的界面演示，数据为 mock，尚未连接服务端 API。详见 [DevPulse Workbench](devpulse-workbench/README.md)。

项目版本仅在根 `pom.xml` 的 `<revision>` 中定义；子模块的 `<parent><version>` 使用 `${revision}` 引用，不维护独立版本号。`devpulse-dependencies` 和 `devpulse-bom` 只生成 POM。工具输出和 AI 生成的命令应先审核；devpulse 不提供沙箱，不内置模型调用或 Agent 循环；ACP 宿主与 MCP 执行接口是规划中的接入方式，当前尚未实现。

## English

devpulse is a **personal execution workbench** built with Java 21 and Maven: single-user, local-first, organized around projects, workflows, and run records. `devpulse` is the single entry point: it reads `.workflow/<id>.yaml`, runs DAGs through Bash, and serves a local dashboard; the MCP execution interface is planned. The Jira CLI now lives in the standalone [jira-cli project](https://github.com/jack20170608/jira-cli). See [distribution and installation](devpulse-dist/README.md) for installing and upgrading.

### Quick start

From the repository root (use Git Bash on Windows):

```bash
bash build.sh cli
bash run.sh --help
java -jar devpulse-cli/target/devpulse.jar --help
bash run.sh server start          # local dashboard: http://127.0.0.1:18080
```

`build.sh` builds every module by default, or use `bash build.sh cli|dist` to build a selected target; `--clean` removes its previous output, while `dist` always cleans before packaging. `run.sh` builds and runs the unified entry point without modifying the parent shell's environment. See [distribution and installation](devpulse-dist/README.md) for installation. Running the JAR requires Java 21 or later; `run` and `doctor` also require Bash.

### Positioning

devpulse is currently a **single-user, local-first personal execution workbench**: it works around projects, workflows, run records, artifacts, and failure reasons, and lets you start, follow, compare, replay, and debug runs. The execution engine stays **local, container-free, native to Bash, and stateful**: YAML declares a DAG, the scheduler decides order and concurrency, long-running processes gate their dependents on readiness, and every execution leaves a queryable record. For product positioning and boundaries, see [product positioning: personal execution workbench](docs/design/product-positioning.md); for the execution-engine boundary, see [positioning and competitive landscape](docs/design/positioning.md).

### Documentation

| Document | Contents |
|----------|----------|
| [Workflow commands](docs/devpulse-cli/pulse-commands.md) | Task configuration, execution, review, status, and daemons |
| [Three-pane workbench and AI chat (proposal)](docs/design/workbench-ui.md#english) | UI sketch, run history, task results, and chat references |
| [Task result visualization](docs/design/task-result-visualization.md) | Result panel, loop items, outputs, and data boundaries |
| [Core guide](devpulse-core/README.md) | Pure DAG scheduling: graphs, ready queue, cooperative cancellation |
| [Bash plugin guide](devpulse-plugin/bash/README.md) | Bash execution, daemons, and environment collection |
| [devpulse CLI guide](devpulse-cli/README.md) | Unified entry point and command navigation |
| [Distribution and installation](devpulse-dist/README.md) | Local build installation, upgrades, and removal |
| [Jira CLI](https://github.com/jack20170608/jira-cli) | Connection configuration, issue operations, and Markdown boundaries in the standalone project |
| [Module architecture index](docs/architecture.md) | Architecture organized by Maven module |
| [Product positioning: personal execution workbench](docs/design/product-positioning.md) | **The only authority on product positioning and boundaries**: users, shape, scope, LLM interfaces |
| [Product positioning](docs/design/positioning.md) | Execution-engine boundaries, competitors, and design rules |
| [Personal workbench: problems and direction](docs/design/personal-workbench.md) | Longer-term enterprise research, not current product scope |
| [Personal DevOps workbench: proposal and plan](docs/design/workbench-proposal.md) | Boundaries, decision log, key designs, and phased plan |
| [Product shape](docs/design/product-shape.md) | Server/client split, naming, YAML as data, and the order of work |
| [Server API design](docs/design/server-api.md) | Process model, auth, endpoints, error codes, and events |
| [Copilot repository instructions](.github/copilot-instructions.md) | Technology stack, coding, documentation, and build conventions |

### Maven modules

```text
devpulse-dependencies/   External dependency versions
devpulse-bom/            Internal artifact versions
devpulse-core/           Pure DAG scheduling (zero dependencies)
devpulse-plugin/         Execution plugin aggregation (POM)
  bash/                  Bash execution plugin: processes, daemons, environment collection
devpulse-storage/        Run state persistence (H2 + JDBI), schema migrations, and the reuse index
devpulse-execution/      Execution kernel: configuration, plan, fingerprints, and run orchestration
devpulse-server/         Local server: loopback HTTP/SSE, workflow files, and dashboard (MCP endpoints planned)
devpulse-cli/            Unified CLI: entry point, workflow commands, server subcommand
devpulse-dist/           Release archive
```

The frontend workbench lives in `devpulse-workbench/` (Next.js + Tailwind CSS) and can be exported into devpulse-server's static resources. It is currently an interactive UI preview with mock data and is not connected to the server API yet. See [DevPulse Workbench](devpulse-workbench/README.md).

Define the project version only in the root `pom.xml`'s `<revision>` property; child `<parent><version>` fields reference `${revision}` instead of maintaining separate versions. `devpulse-dependencies` and `devpulse-bom` produce POMs only. Review tool output and AI-generated commands before using them; devpulse is not a sandbox, has no built-in model calls or agent loop, but ACP hosting and the MCP execution interface are planned integrations, not implemented yet.
