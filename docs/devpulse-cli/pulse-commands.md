# Devpulse 工作流命令 / Devpulse workflow commands

[中文](#中文) | [English](#english)

## 中文

[CLI 使用说明](../../devpulse-cli/README.md) | [服务端维护](../../devpulse-server/README.md) | [架构](pulse-commands-architecture.md)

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
    outputs: [version]
    shell: printf 'version=1.2.3\n' >> "$DEVPULSE_OUTPUT"
    register: prep
  - id: build
    needs: [prepare]
    environment:
      VERSION: "{{ prep.outputs.version }}"
    retries: 2
    delay: 1s
    timeout: 30s
    shell: printf 'Building %s\n' "$VERSION"
```

每个文件定义一个 DAG，任务使用 L2 的 `shell`、`daemon`、`debug`、`assert` 或 `fail` 动作之一。
输出通过 `$DEVPULSE_OUTPUT` 写入 `key=value`；输出键匹配 `[a-z][a-z0-9_]*`，
每个任务最多声明 32 个，键最长 64 个字符，值为单行且最多 4096 字节。同一键以最后一次写入为准。
成功脚本缺少声明输出、写入未声明输出或格式无效时，任务失败。输出会保存在服务端，不能写入凭证。
`environment` 支持字面值或模板引用；`when`、`loop`、`register`、`retries`、`delay`、`until`
和 `failed_when` 的完整语义见 `docs/design/workflow-language.md`。`retries` 是总尝试次数（1–10，默认 1）；
`timeout` 约束单次尝试，取消不会触发节点重试。`daemon` 动作的 `run` 命令必须以前台方式持续运行，
其 `ready`、`stop` 和 `stopTimeout` 配置生命周期；长驻节点不支持批任务的 `outputs`、`environment`、
`retries`、`delay`、`until`、`failed_when`、`when`、`loop` 和 `register`。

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
    outputs: [version]
    shell: printf 'version=1.2.3\n' >> "$DEVPULSE_OUTPUT"
    register: prep
  - id: build
    needs: [prepare]
    environment:
      VERSION: "{{ prep.outputs.version }}"
    retries: 2
    delay: 1s
    timeout: 30s
    shell: printf 'Building %s\n' "$VERSION"
```

Each file defines one DAG. Tasks use one L2 action: `shell`, `daemon`, `debug`, `assert`, or `fail`.
Write outputs as `key=value` to `$DEVPULSE_OUTPUT`. Output keys match `[a-z][a-z0-9_]*`: a task can
declare up to 32 keys of at most 64 characters each, and values are single-line and at most 4096 bytes.
The last write wins for repeated keys. After a script exits successfully, missing or undeclared outputs
and invalid format fail the task. Outputs are stored on the server, so do not put credentials in them.
`environment` accepts literals or template references. Full semantics for `when`, `loop`, `register`,
`retries`, `delay`, `until`, and `failed_when` are in `docs/design/workflow-language.md`. `retries` is
the total number of attempts (1–10, default 1), and `timeout` applies per attempt. Cancellation does
not trigger a task retry. A `daemon` action keeps its `run` command in the foreground and configures
lifecycle behavior with `ready`, `stop`, and `stopTimeout`. Daemons do not support batch task
`outputs`, `environment`, `retries`, `delay`, `until`, `failed_when`, `when`, `loop`, or `register`.
