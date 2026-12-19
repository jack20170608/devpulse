# Devpulse 工作流命令 / Devpulse workflow commands

[中文](#中文) | [English](#english)

## 中文

[CLI 使用说明](../../devpulse-cli/README.md) | [服务端维护](../../devpulse-server/README.md) | [架构](pulse-commands-architecture.md) | [Showcase](workflow-showcase.md)

### 工作流定义

```bash
devpulse workflow create build --workspace /path/to/project
devpulse workflow list --workspace /path/to/project
devpulse workflow show build --workspace /path/to/project
devpulse workflow validate build --workspace /path/to/project
```

工作区默认是当前目录。项目定义保存在 `.workflow/<名称>.yaml`，个人定义保存在
`~/.devpulse/workflows/<名称>.yaml`；按名称自动查找时项目优先。也可明确选择
`--source project`、`--source user` 或文件路径。`workflow create` 默认生成项目模板，
可指定 `--source user`；模板只包含占位命令。`workflow validate` 静态检查 YAML 和依赖图，
不启动任务，不保证本机工具可用。
在交互终端中打开 DAG 审阅界面；可用 `--plain` 直接输出文本计划，
或用 `--format json` 输出单个 JSON 文档。

### 运行与长驻进程

```bash
devpulse server start
devpulse run start build --workspace /path/to/project
devpulse run start build --workspace /path/to/project --detach
devpulse run list --workspace /path/to/project
devpulse run show RUN_ID
devpulse run logs RUN_ID --task build --tail 100
devpulse run cancel RUN_ID
devpulse run retry RUN_ID --dry-run
devpulse run retry RUN_ID
devpulse daemon list --run RUN_ID
devpulse daemon stop --run RUN_ID --task service
```

- `run start` 默认跟随控制台输出；`--detach` 只等待服务端返回运行 ID。中断跟随不会取消运行，
  取消请使用 `run cancel`。`--jobs` 只影响本次运行，不能超过服务端设定的上限。
  `run start --dry-run` 可离线预览计划，不与 `--detach` 同用。
  `--tags` 只运行带有任一指定 tag 的任务及其依赖；`--skip-tags` 排除带指定 tag 的任务及下游。
- `run show`、`run logs`、`run cancel`、`run retry` 和 daemon 命令使用明确的运行 ID，
  无需指定工作区。`run logs` 按任务读取，可用 `--tail`、`--grep` 筛选。
  `--tail 0` 不限制行数；文本模式默认不限，JSON 模式默认最后 200 行。
- 重试按原记录路径重新读取当前工作流，创建新的运行 ID。未变更的成功批任务可复用其记录输出，
  失败、变更、长驻节点及其后继会重跑。重试不会追踪脚本之外的文件或环境变化，
  不会恢复构建产物；不确定时用 `--from-scratch`。重试前先停止父运行残留的长驻进程。
- 长驻节点就绪后可释放并发名额并让后继开始。运行完成或被取消不会自动停止已启动的长驻进程，
  请用 `daemon stop`。任务失败跳过依赖该任务的节点，独立分支可继续。

### YAML 示例

```yaml
name: Build and verify
tasks:
  - id: prepare
    register: prep
    outputs: [version]
    shell: printf 'version=1.2.3\n' >> "$DEVPULSE_OUTPUT"
  - id: build
    needs: [prepare]
    environment:
      VERSION: "{{ prep.outputs.version }}"
    retries: 2
    delay: 1s
    timeout: 30s
    shell: printf 'Building %s\n' "$VERSION"
```

每个文件定义一个 DAG。保留 `id` 与 `needs`，去掉 `kind`，把 `spec.run` 改为
`shell`，长驻节点则把 `spec` 改为 `daemon`。也可用 `debug`、`assert` 或 `fail`。
每个任务只能有一个动作。`register` 把结果提供给直接或间接依赖它的任务。
输出通过 `$DEVPULSE_OUTPUT` 写入 `key=value`；
输出键匹配 `[a-z][a-z0-9_]*`，每个任务最多声明 32 个，键最长 64 个字符，
值为单行且最多 4096 字节。同一键以最后一次写入为准。成功脚本缺少声明输出、
写入未声明输出或格式无效时，任务失败。输出会保存在服务端，不能写入凭证。
`env` 改为 `environment`。模板不做 Bash 转义，请用环境变量传递外部值并引用 `"$VAR"`。
`retry.attempts` 改为 `retries`（总尝试次数 1–10，默认 1），`delay` 移到同级。
`timeout` 约束单次 shell 尝试。取消不会重试；有副作用的命令应保证幂等。
`daemon.run` 必须在前台持续运行，`daemon.ready.cmd` 必填；可配置 `ready.interval`、
`ready.timeout`、`ready.checkTimeout`、`stop` 和 `stopTimeout`，不支持循环或重试。
`result` 分别保留 stdout/stderr 的前 64 KiB 和截断标记；完整输出见 `run logs`。
条件、循环和失败判定见[工作流语言](../design/workflow-language.md)。

## English

[CLI usage](../../devpulse-cli/README.md) | [Server administration](../../devpulse-server/README.md) | [Architecture](pulse-commands-architecture.md)

### Workflow definitions

```bash
devpulse workflow create build --workspace /path/to/project
devpulse workflow list --workspace /path/to/project
devpulse workflow show build --workspace /path/to/project
devpulse workflow validate build --workspace /path/to/project
```

The workspace defaults to the current directory. Project definitions live in `.workflow/<name>.yaml`
and personal definitions in `~/.devpulse/workflows/<name>.yaml`; project definitions win automatic
name lookup. Select `--source project`, `--source user`, or a file path explicitly when needed.
`workflow create` writes a project template by default; `--source user` creates a personal template.
The template contains placeholder commands. `workflow validate` checks the YAML and dependency graph
without running tasks or confirming tool availability.
It opens an interactive DAG review in a terminal; use `--plain` for the text plan
or `--format json` for a single JSON document.

### Runs and daemons

```bash
devpulse server start
devpulse run start build --workspace /path/to/project
devpulse run start build --workspace /path/to/project --detach
devpulse run list --workspace /path/to/project
devpulse run show RUN_ID
devpulse run logs RUN_ID --task build --tail 100
devpulse run cancel RUN_ID
devpulse run retry RUN_ID --dry-run
devpulse run retry RUN_ID
devpulse daemon list --run RUN_ID
devpulse daemon stop --run RUN_ID --task service
```

- `run start` follows console output by default. `--detach` returns once the server supplies a run ID.
  Interrupting the follow does not cancel the run; use `run cancel`. `--jobs` applies to this run only
  and cannot exceed the server limit.
  `run start --dry-run` previews the plan offline and cannot be combined with `--detach`.
- `run show`, `run logs`, `run cancel`, `run retry`, and daemon commands take an explicit run ID
  without a workspace. `run logs` selects a task and supports `--tail` and `--grep`.
  `--tail 0` returns all lines; text output defaults to all lines and JSON defaults to the last 200.
- A retry reads the current workflow at the original recorded path and creates a new run ID.
  It can reuse recorded outputs of unchanged successful batch tasks. Failed or changed tasks,
  daemons, and their descendants rerun. Retry does not track external file or environment changes
  or restore build artifacts; use `--from-scratch` when uncertain. Stop any daemons left by the parent first.
- Once ready, a daemon frees its startup slot and enables its dependents. Completing or cancelling
  a run does not automatically stop its started daemons; use `daemon stop`. A failed task skips its
  dependents while independent branches can continue.

### YAML example

```yaml
name: Build and verify
tasks:
  - id: prepare
    register: prep
    outputs: [version]
    shell: printf 'version=1.2.3\n' >> "$DEVPULSE_OUTPUT"
  - id: build
    needs: [prepare]
    environment:
      VERSION: "{{ prep.outputs.version }}"
    retries: 2
    delay: 1s
    timeout: 30s
    shell: printf 'Building %s\n' "$VERSION"
```

Each file defines one DAG. Keep `id` and `needs`, remove `kind`, and replace `spec.run` with
`shell` or rename `spec` to `daemon` for long-running processes. Other actions are `debug`,
`assert`, and `fail`. Pick exactly one action per task. `register` publishes a result to direct
and transitive dependents. Write outputs as `key=value` to `$DEVPULSE_OUTPUT`.
Output keys match `[a-z][a-z0-9_]*`: a task can declare up to 32 keys of at most 64 characters
each, and values are single-line and at most 4096 bytes. The last write wins for repeated keys.
After a script exits successfully, missing or undeclared outputs and invalid format fail the task.
Outputs are stored on the server, so do not put credentials in them. Replace `env` with `environment`.
Templates do not escape Bash syntax; pass external values through the environment and quote `"$VAR"`.
Replace `retry.attempts` with `retries` (total attempts, 1–10, default 1) and move `delay` alongside it.
`timeout` bounds a single shell attempt. Cancellation never retries. Keep side effects idempotent.
Keep `daemon.run` in the foreground and supply `daemon.ready.cmd`. Optional settings are
`ready.interval`, `ready.timeout`, `ready.checkTimeout`, `stop`, and `stopTimeout`. Daemons cannot loop or retry.
`result` keeps up to 64 KiB each of stdout and stderr with truncation flags. Use `run logs` for full output.
See the [workflow language](../design/workflow-language.md) for conditions, loops, and failure rules.
