# 用户级工作流目录设计 / User-level workflow directory design

[中文](#中文) | [English](#english)

## 中文

**状态：文件发现规则已实施。** 本文保留最初的命令设计作为历史记录。现行命令、选项及配置见 [CLI 使用指南](../../devpulse-cli/README.md)和[服务端使用指南](../../devpulse-server/README.md)。产品方向见[个人工作台提案](workbench-proposal.md)。

### 目标与边界

个人流程可以放在 `~/.devpulse/workflows/`，从任意工作目录按名字调用；项目专属流程仍放在工作区的 `.workflow/`。工作流文件的位置与任务的执行目录是两个独立概念。

不引入集中部署、账号、权限系统或自动同步；不改变现有 API 接收服务端本地文件路径的契约。

### 目录与查找

默认的用户级目录是 Java 用户主目录下的 `.devpulse/workflows/`，与 `~/.devpulse/server.mv.db` 等生成状态分开。文件可以自行编辑或通过 Git 管理，但凭证不应写入文件。

当命令接收不带路径和扩展名的工作流名称时，按以下顺序查找：

1. 当前工作区的 `.workflow/<名称>.yaml`。
2. 用户级目录的 `<名称>.yaml`。
3. 都不存在时，报错并列出可用名称及其来源；缺失目录视为空目录。

**同名时项目优先**，用户级作为回退。这保留现有项目命令的含义；使用者可通过显式文件路径选择用户级同名流程。例如：

```bash
devpulse run build
devpulse run "$HOME/.devpulse/workflows/build.yaml"
devpulse run "$HOME/.devpulse/workflows/morning.yaml" --directory /path/to/project
```

带路径分隔符或 `.yaml`、`.yml` 后缀的参数仍按现有规则视为路径，不进行名称回退；相对路径相对于所选工作区解析。首版名称查找沿用现有的 `.yaml` 规则，`.yml` 文件仍可用显式路径运行，避免改变已有查找语义。

无论选中哪个来源，执行前的 `review`、`--dry-run` 和交互式输出应明确展示解析后的文件路径及来源；JSON 输出提供等价信息。同名候选应在列表或提示中可见，避免用户误以为执行的是另一个文件。普通执行不因只找到用户级文件而静默隐藏路径。

### 执行目录与状态

**默认执行目录是调用时的当前目录**；`--directory` 指定其他工作区。用户级工作流中的相对路径、Bash 进程工作目录、工作区身份及运行记录均以所选工作区为准，**不以工作流文件所在目录为准**。例如在项目目录运行用户级 `morning`，任务仍在该项目目录执行；与项目无关的工作也可在任意已有目录运行。

所选目录必须存在。运行记录同时保留工作区和实际工作流文件路径及内容标识；用户级目录只存定义，不作为共享的运行目录。界面应区分流程来源与工作区，不能把同名流程混为一谈。

### 命令与接口

| 入口 | 设计行为 |
|---|---|
| `run`、`review`、`run --dry-run`、服务提交命令 | 共用同一名称解析规则；提交给服务端前解析为明确的文件路径和工作区。 |
| `init` | 默认仍创建项目级文件；使用 `--user` 创建用户级文件。文件已存在时沿用现有覆盖保护。 |
| 查找失败提示 | 分别显示项目级与用户级候选，并标出同名项；显式路径不存在时报告该路径，不回退到同名文件。 |
| `retry` | 使用原运行记录的实际文件路径和工作区，不按名称重新回退到另一来源；文件缺失或内容变化时按重试设计校验，不能静默切换同名流程。 |
| `POST /api/runs` | 使用 `execution.directory` 指定服务端本机目录，使用 `workflow.source` 和 `workflow.name` 选择流程；提交时固定内容快照。 |
| `GET/PUT /api/workflows` | 直接读取或写入项目、用户工作流文件；不维护独立编辑历史。 |

用户级目录目前不可配置，只有显式初始化用户级工作流时才创建。已有的服务端 `workflows.dir` 配置不适用于 CLI；项目级查找位置固定为 `.workflow`。

### 实施与验收

1. 在 CLI 提取统一解析逻辑，覆盖 `run`、`review`、服务提交和重试调用点；保留显式路径行为。
2. 增加用户级初始化、来源展示与中英文使用说明；服务端运行仍接收解析后的文件路径。
3. 增加测试：仅项目、仅用户级、同名项目优先、显式选择用户级、两个目录都不存在、显式路径不存在、`--directory` 改变执行目录但不改变用户目录，以及重试不会意外切换同名来源。
4. 验证在非项目目录按名称运行个人流程、在项目目录运行项目流程，以及输出中能辨认实际执行的文件。现有工作流无需迁移。

### 风险

- **同名遮蔽**：项目文件可以遮蔽个人文件，因此必须展示来源；运行前审阅文件，不把目录搜索当作信任或沙箱边界。
- **路径与机器差异**：CLI 与服务端必须能访问解析后的同一文件；Windows 和 Bash 环境使用正确的本机路径，不假定两端路径可互换。
- **工作流包含敏感信息**：凭证继续由环境变量注入；不要默认同步用户级目录，也不要声称文件本身提供隔离。

## English

**Status: file discovery rules are implemented.** This document preserves the original command design as a historical record. For current commands, options, and settings, see the [CLI guide](../../devpulse-cli/README.md) and [server guide](../../devpulse-server/README.md). See the [personal workbench proposal](workbench-proposal.md) for product direction.

### Goals and boundaries

Personal workflows can live in `~/.devpulse/workflows/` and be invoked by name from any working directory; project-specific workflows remain in the workspace's `.workflow/`. The workflow file location and the task execution directory are independent concepts.

Do not introduce centralized deployment, accounts, a permission system, or automatic synchronization. Do not change the existing API contract that accepts a server-local file path.

### Directories and lookup

The default user-level directory is `.devpulse/workflows/` under the Java user home, separate from generated state such as `~/.devpulse/server.mv.db`. Files can be edited directly or managed with Git, but credentials must not be written into them.

When a command receives a workflow name without a path or extension, search in this order:

1. The workspace's `.workflow/<name>.yaml`.
2. `<name>.yaml` in the user-level directory.
3. If neither exists, report an error and list available names with their sources; a missing directory counts as empty.

**A project workflow wins a name collision**, with the user-level workflow as fallback. This preserves existing project command behavior; users can select a same-named user workflow with its explicit file path. For example:

```bash
devpulse run build
devpulse run "$HOME/.devpulse/workflows/build.yaml"
devpulse run "$HOME/.devpulse/workflows/morning.yaml" --directory /path/to/project
```

An argument with a path separator or a `.yaml` or `.yml` suffix remains a path under existing rules; name fallback does not apply. Relative paths resolve against the selected workspace. Initially, name lookup retains the existing `.yaml` rule; `.yml` files remain runnable by explicit path, avoiding a change to existing lookup semantics.

Regardless of source, pre-execution `review`, `--dry-run`, and interactive output should show the resolved file path and source; JSON output should provide equivalent information. Same-named candidates should be visible in listings or messages so users do not mistake one file for another. Ordinary execution must not silently hide the path when only a user-level file is found.

### Execution directory and state

**The default execution directory is the current directory at invocation**; `--directory` selects another workspace. Relative paths in a user-level workflow, the Bash process working directory, workspace identity, and run records all use the selected workspace, **not the workflow file's directory**. For example, running a user-level `morning` from a project executes its tasks in that project; work unrelated to a project can run in any existing directory.

The selected directory must exist. Run records retain both the workspace and the actual workflow file path and content identity. The user-level directory contains definitions only; it is not a shared run directory. The UI should distinguish workflow source from workspace and must not conflate same-named workflows.

### Commands and APIs

| Entry point | Designed behavior |
|---|---|
| `run`, `review`, `run --dry-run`, server submission command | Share the same name resolution; resolve to an explicit file path and workspace before submitting to the server. |
| `init` | Continue creating project files by default; use `--user` to create a user-level file. Keep existing overwrite protection. |
| Lookup failure messages | Show project and user candidates separately, including collisions. If an explicit path does not exist, report that path without falling back to a same-named file. |
| `retry` | Use the actual file path and workspace recorded by the original run; do not resolve the name again and fall back to another source. If the file is missing or changed, validate under the retry design rather than silently switching to a same-named workflow. |
| `POST /api/runs` | Select a server-local execution directory with `execution.directory` and a workflow with `workflow.source` and `workflow.name`; submission freezes a content snapshot. |
| `GET/PUT /api/workflows` | Read or write project and user workflow files directly; no separate edit history is maintained. |

The user-level directory is not currently configurable and is created only when explicitly initializing a user-level workflow. The existing server `workflows.dir` setting does not apply to the CLI; the project lookup location is fixed at `.workflow`.

### Implementation and acceptance

1. Extract shared CLI resolution for `run`, `review`, server submission, and retry call sites; preserve explicit-path behavior.
2. Add user-level initialization, source display, and bilingual usage documentation; server execution continues to receive the resolved file path.
3. Test: project only, user only, project wins a collision, explicit user selection, both directories missing, missing explicit path, `--directory` changing execution directory without changing the user directory, and retry not accidentally switching to a same-named source.
4. Verify that a personal workflow runs by name outside a project, a project workflow runs in its project, and the output identifies the actual file executed. Existing workflows require no migration.

### Risks

- **Name shadowing**: a project file can shadow a personal file, so display the source. Review files before execution; directory lookup is not a trust or sandbox boundary.
- **Path and machine differences**: CLI and server must both be able to access the resolved file. Use the correct local paths for Windows and Bash; do not assume paths are interchangeable.
- **Sensitive data in workflows**: continue injecting credentials through environment variables. Do not sync the user-level directory by default or claim that files provide isolation.
