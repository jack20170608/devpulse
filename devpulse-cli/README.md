# devpulse CLI 使用说明 / devpulse CLI usage

[中文](#中文) | [English](#english)

## 中文

[项目首页](../readme.MD)

### 项目简介

devpulse 是一个面向开发者和运维工程师的本地 DevOps 工具箱，使用项目或用户级 YAML 工作流描述脚本、CLI 任务及其依赖，无需搭建远程 CI/CD 平台。

**当前状态**：`devpulse` 提供 `init`、`run`、`review`、`status`、`stop`、`doctor` 与 `server` 七个命令，支持普通任务、本地长驻进程和本地 Web 服务端。Jira 是独立工具。工具之间不相互依赖，也不内置 AI 调用；仅执行显式配置的长驻进程就绪检查，不自动探测 Docker 等工具的守护进程。

### 环境与构建

开发、构建和运行均需要 JDK 21 或更高版本，构建使用 Maven。实际执行的 `run` 和 `doctor` 还需要可用的 Bash；Windows 使用 Git Bash，不使用 CMD、PowerShell 或 WSL 替代 Bash。`init`、`review`、`run --dry-run`、历史列表和日志读取不需要 Bash。长驻进程的就绪检查及自定义停止命令使用启动时记录的 Bash 路径，不重新加载项目配置。

`run`、`status`、`stop` 和 `retry` 需要先执行 `devpulse server start`；服务端未启动时命令报错，不会自动启动。`run --dry-run` 仍可离线使用。

在仓库根目录构建并查看帮助：

```powershell
bash build.sh --clean
java -jar devpulse-cli\target\devpulse.jar --help
```

CLI 产物为 `devpulse-cli\target\devpulse.jar`，它是发行包使用的唯一入口。模块组织见 [架构导航](../docs/architecture.md)，安装说明见 [发行与安装](../devpulse-dist/README.md)。Git Bash 中 `bash run.sh --help` 构建并运行 CLI，`bash integration-test/jira/run-jira.sh --help` 只运行已构建的 Jira；脚本仅在其子进程中移除 `JAVA_TOOL_OPTIONS`。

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
| `init` | 写入固定的配置模板，供你手动修改 | 已实现 |
| `run` | 按依赖和并发上限执行任务或流水线 | 已实现 |
| `review` | 静态校验并审阅执行计划，不运行任务 | 已实现 |
| `status` | 查询运行历史、日志及长驻进程的存活与就绪状态 | 已实现 |
| `server` | 本地 Web 服务端：`start`\|`run`\|`status`\|`stop`，默认 12580 | 已实现 |
| `stop` | 手动停止指定运行中的长驻进程 | 已实现 |
| 独立的 `devpulse-jira` | 从 HOCON/Markdown 模板创建 Jira Issue、导出与更新、流转、评论和附件；详见 [Jira CLI](../devpulse-tools/jira/README.md) | 已实现 |

不指定子命令时显示主命令帮助。主命令和所有子命令均支持 `-h` / `--help` 和 `-V` / `--version`。

```powershell
java -jar devpulse-cli\target\devpulse.jar
java -jar devpulse-cli\target\devpulse.jar --version
```

### 项目与个人工作流

按名称运行时，先查找工作区 `.workflow/<名称>.yaml`，再查找用户主目录的 `.devpulse/workflows/<名称>.yaml`；同名时项目优先。带路径或 `.yaml`、`.yml` 后缀的参数直接按路径查找，不回退。若要执行被遮蔽的个人流程，请传其完整路径。

```bash
devpulse init morning --user
devpulse review morning --plain
devpulse run morning --directory /path/to/workspace
devpulse run "$HOME/.devpulse/workflows/morning.yaml"
```

`init --user` 创建个人工作流；已有文件不会覆盖，除非指定 `--force`。任务默认在当前目录执行，`--directory` 指定工作区，和工作流文件所在目录无关。运行及审阅时显示文件路径和来源；JSON 使用 `workflowPath` 和 `workflowSource`。`retry --dry-run` 使用原运行记录的文件路径，不切换到同名文件。

`POST /api/runs` 仍接收服务端本地文件路径，不按名称搜索；`/api/workflows` 管理数据库中的版本，与文件目录不是同一来源。设计见[用户级工作流目录](../docs/design/user-workflows.md)。

### 各命令使用说明

工作流命令与 YAML 配置见 [Pulse 命令层](../docs/devpulse-cli/pulse-commands.md)。Jira 不在 CLI 中，请参阅 [Jira](../devpulse-tools/jira/README.md)。

[架构设计](../docs/devpulse-cli/architecture.md)

## English

[Project home](../readme.MD)

### Overview

devpulse is a local DevOps toolbox for developers and operations engineers. It describes scripts, CLI tasks, and their dependencies using project or user-level YAML workflows, without requiring a remote CI/CD platform.

**Current status**: `devpulse` provides seven commands: `init`, `run`, `review`, `status`, `stop`, `doctor`, and `server`, supporting batch tasks, local long-running processes, and the local web server. Jira is an independent tool. The tools do not depend on one another and have no built-in AI calls. Pulse runs explicitly configured daemon readiness checks, not automatic health checks for tool daemons such as Docker.

### Requirements and build

Development, builds, and runtime require JDK 21 or later. Builds use Maven. actual `run` execution, and `doctor` also require working Bash; on Windows, use Git Bash rather than CMD, PowerShell, or WSL as a Bash replacement. `init`, `review`, `run --dry-run`, history lists, and log reads do not require Bash. Daemon readiness checks and custom stop commands use the Bash path recorded at startup without reloading project configuration.

Run `devpulse server start` before `run`, `status`, `stop`, or `retry`; these commands report an error rather than starting the server automatically. `run --dry-run` remains available offline.

Build and view help from the repository root:

```powershell
bash build.sh --clean
java -jar devpulse-cli\target\devpulse.jar --help
```

The CLI artifact is `devpulse-cli\target\devpulse.jar`; it is the single entry point used by release archives. See the [architecture index](../docs/architecture.md) for modules and [distribution and installation](../devpulse-dist/README.md) for installation. In Git Bash, `bash run.sh --help` builds and runs the CLI, while `bash integration-test/jira/run-jira.sh --help` runs the built Jira JAR. Scripts remove `JAVA_TOOL_OPTIONS` only in their child processes.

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
| `init` | Write a fixed configuration template for manual editing | Implemented |
| `run` | Run tasks or pipelines with dependencies and a concurrency limit | Implemented |
| `review` | Validate and review execution plans without running tasks | Implemented |
| `status` | Query history, logs, and daemon liveness/readiness | Implemented |
| `stop` | Manually stop daemons in a selected run | Implemented |
| `server` | Local web server: `start`\|`run`\|`status`\|`stop`, port 12580 by default | Implemented |
| Standalone `devpulse-jira` | Create Jira issues from HOCON/Markdown templates, export and update, transition, comment, and attach files; see [Jira CLI](../devpulse-tools/jira/README.md) | Implemented |

Running without a subcommand displays the main command help. The main command and all subcommands support `-h` / `--help` and `-V` / `--version`.

```powershell
java -jar devpulse-cli\target\devpulse.jar
java -jar devpulse-cli\target\devpulse.jar --version
```

### Project and personal workflows

When running by name, the CLI first looks for `.workflow/<name>.yaml` in the workspace, then `.devpulse/workflows/<name>.yaml` under the user's home; the project wins a collision. Arguments with a path or a `.yaml` or `.yml` suffix are treated as paths without fallback. Pass the full path to run a shadowed personal workflow.

```bash
devpulse init morning --user
devpulse review morning --plain
devpulse run morning --directory /path/to/workspace
devpulse run "$HOME/.devpulse/workflows/morning.yaml"
```

`init --user` creates a personal workflow; an existing file is not overwritten unless `--force` is supplied. Tasks run in the current directory by default; `--directory` selects the workspace independently of the workflow file location. Runs and reviews show the file path and source; JSON uses `workflowPath` and `workflowSource`. `retry --dry-run` uses the original run's recorded file path and does not switch to a same-named file.

`POST /api/runs` still accepts server-local file paths and does not search by name; `/api/workflows` manages database revisions and is not the file directory. See the [user-level workflow directory design](../docs/design/user-workflows.md).

### Command guides

See the [Pulse command layer](../docs/devpulse-cli/pulse-commands.md) for workflow commands and YAML configuration. Jira is not part of the CLI; see [Jira](../devpulse-tools/jira/README.md).

[Architecture](../docs/devpulse-cli/architecture.md)
