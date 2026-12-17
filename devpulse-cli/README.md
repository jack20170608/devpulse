# devpulse CLI 使用说明 / devpulse CLI usage

[中文](#中文) | [English](#english)

## 中文

[项目首页](../readme.MD)

### 项目简介

devpulse 是一个面向开发者和运维工程师的个人执行工作台：单用户、本地优先，使用项目或用户级 YAML 工作流描述脚本、CLI 任务及其依赖，无需搭建远程 CI/CD 平台。产品定位见 [产品定位：个人执行工作台](../docs/design/product-positioning.md)。

**当前状态**：`devpulse` 按 `workflow`、`run`、`daemon`、`server` 分组，支持批任务、本地长驻进程和本地 Web 服务端。Jira CLI 已迁移至独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli)。不内置模型调用或 Agent 循环；ACP 宿主与 MCP 端点是规划中的接入方式，当前尚未实现。仅执行显式配置的长驻进程就绪检查，不自动探测 Docker 等工具的守护进程。

### 环境与构建

开发、构建和运行均需要 JDK 21 或更高版本，构建使用 Maven。运行任务与环境诊断需要可用的 Bash；Windows 使用 Git Bash，不使用 CMD、PowerShell 或 WSL 替代 Bash。工作流静态操作、历史列表和日志读取不需要 Bash。长驻进程的就绪检查及自定义停止命令使用启动时记录的 Bash 路径。

运行和长驻进程命令需要先执行 `devpulse server start`；CLI 不会自动启动服务端。工作流文件的创建和静态校验可离线使用。

在仓库根目录构建并查看帮助：

```powershell
bash build.sh --clean
java -jar devpulse-cli\target\devpulse.jar --help
```

CLI 产物为 `devpulse-cli\target\devpulse.jar`，它是发行包使用的唯一入口。模块组织见 [架构导航](../docs/architecture.md)，安装说明见 [发行与安装](../devpulse-dist/README.md)。Git Bash 中 `bash run.sh --help` 构建并运行 CLI；脚本仅在其子进程中移除 `JAVA_TOOL_OPTIONS`。

### 原生可执行文件（推迟）

阶段一只发 JVM JAR，原生镜像推迟到产品形态稳定之后再启用。`native.sh` 仍在仓库里，但不在发布路径上，`--verify` 目前也不会通过。

已经验证过的结论（恢复这项工作时从这里开始）：

| 环节 | 状态 |
|---|---|
| 编译 | 需要 `--initialize-at-build-time=ch.qos.logback`；写在 jar 内的 `native-image.properties` 在 `-jar` 模式下不生效 |
| 运行 | logback 通过反射加载 `DefaultJoranConfigurator` 与 XML 里声明的 appender，缺反射元数据时服务端启动即 `ClassNotFoundException` |

### 命令概览与帮助

| 命令 | 用途 | 当前状态 |
|------|------|----------|
| `workflow` | `create`、`list`、`show`、`validate`：管理工作流定义 | 已实现 |
| `run` | `start`、`list`、`show`、`logs`、`cancel`、`retry`：管理单次运行 | 已实现 |
| `daemon` | `list`、`stop`：查看和停止长驻进程 | 已实现 |
| `server` | `start`、`run`、`status`、`stop`、`config`、`doctor`：维护服务端 | 已实现 |

不指定子命令时显示主命令帮助。用 `--help` 查看各命令选项，用 `devpulse --version` 查看版本。

```powershell
java -jar devpulse-cli\target\devpulse.jar
java -jar devpulse-cli\target\devpulse.jar --version
```

### 项目与个人工作流

按名称运行时，先查找工作区 `.workflow/<名称>.yaml`，再查找用户主目录的 `.devpulse/workflows/<名称>.yaml`；同名时项目优先。带路径或 `.yaml`、`.yml` 后缀的参数直接按路径查找，不回退。若要执行被遮蔽的个人流程，请传其完整路径。

```bash
devpulse workflow create morning --source user
devpulse workflow validate morning
devpulse run start morning --workspace /path/to/workspace
devpulse run start "$HOME/.devpulse/workflows/morning.yaml" --detach
```

`workflow create` 默认创建项目定义；`--source user` 创建个人定义。`--workspace` 只选择工作区，不改变服务器配置。运行一旦取得 ID，查询、取消和日志操作无需重复指定工作区。`run retry --dry-run` 使用原运行记录的文件路径，不切换到同名文件。

`POST /api/runs` 可指定工作流名称与来源，以及服务端本机的执行目录；`/api/workflows` 读取和修改工作流文件。设计见[用户级工作流目录](../docs/design/user-workflows.md)。

### 各命令使用说明

旧 YAML 需手动迁移，见[配置示例](../docs/devpulse-cli/pulse-commands.md#yaml-示例)。先执行 `devpulse workflow validate NAME` 或 `devpulse run start NAME --dry-run`，不会创建运行记录。`run show RUN_ID --format json` 查看动作、跳过原因、尝试次数和循环项。升级前请查看[旧库处理](../devpulse-storage/README.md)。

工作流命令与 YAML 配置见 [Workflow 命令层](../docs/devpulse-cli/pulse-commands.md)。Jira CLI 已独立迁移，详见 [jira-cli 项目](https://github.com/jack20170608/jira-cli)。

[架构设计](../docs/devpulse-cli/architecture.md)

## English

[Project home](../readme.MD)

### Overview

devpulse is a personal execution workbench for developers and operations engineers: single-user, local-first, describing scripts, CLI tasks, and their dependencies with project or user-level YAML workflows, without requiring a remote CI/CD platform. For product positioning, see [product positioning: personal execution workbench](../docs/design/product-positioning.md).

**Current status**: `devpulse` groups its commands into `workflow`, `run`, `daemon`, and `server`, supporting batch tasks, local long-running processes, and the local web server. The Jira CLI has moved to the standalone [jira-cli project](https://github.com/jack20170608/jira-cli). It has no built-in model calls or agent loop; ACP hosting and MCP endpoints are planned integrations, not implemented yet. It runs explicitly configured daemon readiness checks, not automatic health checks for tool daemons such as Docker.

### Requirements and build

Development, builds, and runtime require JDK 21 or later. Builds use Maven. Task execution and environment diagnostics require working Bash; on Windows, use Git Bash rather than CMD, PowerShell, or WSL as a Bash replacement. Static workflow operations, history lists, and log reads do not require Bash. Daemon readiness checks and custom stop commands use the Bash path recorded at startup.

Run `devpulse server start` before using execution and daemon commands; the CLI does not start the server automatically. Creating and statically validating workflow files works offline.

Build and view help from the repository root:

```powershell
bash build.sh --clean
java -jar devpulse-cli\target\devpulse.jar --help
```

The CLI artifact is `devpulse-cli\target\devpulse.jar`; it is the single entry point used by release archives. See the [architecture index](../docs/architecture.md) for modules and [distribution and installation](../devpulse-dist/README.md) for installation. In Git Bash, `bash run.sh --help` builds and runs the CLI. Scripts remove `JAVA_TOOL_OPTIONS` only in their child processes.

### Native executable (deferred)

The product ships the JVM JAR only until its shape settles. `native.sh` stays in the repository but is not on the release path, and `--verify` does not pass today.

What the investigation already established, so the work resumes in the right place:

| Step | Status |
|---|---|
| Compile | needs `--initialize-at-build-time=ch.qos.logback`; a `native-image.properties` inside the jar is not read in `-jar` mode |
| Runtime | logback loads `DefaultJoranConfigurator` and the appenders named in the XML reflectively, so without reflection metadata the server fails at startup |

### Command overview and help

| Command | Purpose | Current status |
|---------|---------|----------------|
| `workflow` | `create`, `list`, `show`, `validate`: manage workflow definitions | Implemented |
| `run` | `start`, `list`, `show`, `logs`, `cancel`, `retry`: manage executions | Implemented |
| `daemon` | `list`, `stop`: inspect and stop long-running task processes | Implemented |
| `server` | `start`, `run`, `status`, `stop`, `config`, `doctor`: administer the server | Implemented |

Running without a subcommand displays the main command help. Use `--help` for command options and `devpulse --version` for the version.

```powershell
java -jar devpulse-cli\target\devpulse.jar
java -jar devpulse-cli\target\devpulse.jar --version
```

### Project and personal workflows

When running by name, the CLI first looks for `.workflow/<name>.yaml` in the workspace, then `.devpulse/workflows/<name>.yaml` under the user's home; the project wins a collision. Arguments with a path or a `.yaml` or `.yml` suffix are treated as paths without fallback. Pass the full path to run a shadowed personal workflow.

```bash
devpulse workflow create morning --source user
devpulse workflow validate morning
devpulse run start morning --workspace /path/to/workspace
devpulse run start "$HOME/.devpulse/workflows/morning.yaml" --detach
```

`workflow create` writes a project definition by default; `--source user` writes a personal definition. `--workspace` selects a workspace without changing server settings. After obtaining a run ID, inspection, cancellation, and log reads do not need a workspace. `run retry --dry-run` uses the original run's recorded file path and does not switch to a same-named file.

`POST /api/runs` accepts a workflow name and source plus a server-local execution directory; `/api/workflows` reads and edits workflow files. See the [user-level workflow directory design](../docs/design/user-workflows.md).

### Command guides

Migrate older YAML manually using the [configuration example](../docs/devpulse-cli/pulse-commands.md#yaml-example). Check with `devpulse workflow validate NAME` or `devpulse run start NAME --dry-run` without creating a run. Use `run show RUN_ID --format json` to inspect actions, skip reasons, attempts, and loop items. Review [old store handling](../devpulse-storage/README.md) before upgrading.

See the [workflow command layer](../docs/devpulse-cli/pulse-commands.md) for workflow commands and YAML configuration. The Jira CLI has moved to the standalone [jira-cli project](https://github.com/jack20170608/jira-cli).

[Architecture](../docs/devpulse-cli/architecture.md)
