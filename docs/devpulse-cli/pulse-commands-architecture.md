# Devpulse 命令架构 / Devpulse command architecture

[中文](#中文) | [English](#english)

## 中文

[架构导航](../architecture.md) | [使用说明](pulse-commands.md)

### 模块边界

- `devpulse-cli` 负责命令、参数和终端展示。`workflow` 操作 YAML 定义；`run` 与 `daemon`
  通过 HTTP 操作运行及进程；`server` 管理服务生命周期、配置和诊断。
- `devpulse-execution` 使用 SnakeYAML Engine 的 YAML 1.2 Core Schema 解析单个映射文档，
  将值转换成带位置的 Typesafe Config 值。`WorkflowPlan` 绑定任务定义与依赖；
  `TaskRuntime` 执行动作，`RunRecorder` 记录调度事件，`WorkflowRun` 汇总语言结果。
- `devpulse-core` 提供 JDK-only 的 `DagGraph`、`DagWorkflow` 和 `DagRun`。
  `devpulse-plugin/bash` 负责进程、节点输出、日志及 daemon 就绪、探测和停止。
- `devpulse-server` 解析权威工作流、固定运行快照并维护中央数据库和运行目录。
  执行工作区是节点的工作目录，不是运行数据的存放位置。

### 定义和执行

每个文件定义一个 DAG；`tasks` 是节点列表，`needs` 是依赖边。YAML 解析拒绝重复键、
非字符串键、未知字段、锚点和别名。图校验拒绝未知依赖与环；拓扑顺序不是固定执行批次。

`shell` 和 `daemon` 通过非交互 Bash 执行，不隐式开启 `errexit` 或 `pipefail`。进程以本机服务用户的权限执行，
不提供沙箱。普通失败影响依赖分支；长驻节点达到就绪后释放启动名额，失效时影响其后继。
进程身份及启动脚本由服务端保存，工作流完成不隐式停止已启动的长驻进程。

静态校验使用同一解析器和图模型，不执行任务或探测 Bash。交互式计划可展示分层 DAG、
任务列表和命令；非交互终端回退到文本或 JSON。服务端重新解析实际提交的工作流，
不会把客户端静态校验当作执行授权。

## English

[Architecture index](../architecture.md) | [Usage](pulse-commands.md)

### Module boundaries

- `devpulse-cli` owns commands, arguments, and terminal presentation. `workflow` works with YAML
  definitions, `run` and `daemon` access runs and processes over HTTP, and `server` manages server
  lifecycle, configuration, and diagnostics.
- `devpulse-execution` parses a single mapping using SnakeYAML Engine's YAML 1.2 Core Schema and
  converts values to Typesafe Config with source locations. `WorkflowPlan` binds task definitions and
  dependencies. `TaskRuntime` runs actions, `RunRecorder` records scheduler events, and `WorkflowRun` summarizes language outcomes.
- `devpulse-core` provides the JDK-only `DagGraph`, `DagWorkflow`, and `DagRun`.
  `devpulse-plugin/bash` owns processes, node outputs, logs, and daemon readiness, probes, and stops.
- `devpulse-server` resolves the authoritative workflow, freezes a run snapshot, and maintains
  the central database and run directory. The execution workspace is the node's working directory,
  not the location of runtime data.

### Definitions and execution

Each file defines one DAG: `tasks` is the node list and `needs` names dependency edges. YAML parsing
rejects duplicate or non-string keys, unknown fields, anchors, and aliases. Graph validation rejects
unknown dependencies and cycles; topological order is not a fixed sequence of execution batches.

`shell` and `daemon` use non-interactive Bash without enabling `errexit` or `pipefail`. Processes use the
local server user's permissions and are not sandboxed. Batch failures affect dependent branches.
Daemons release their startup slots once ready and affect their dependents if they lose readiness.
The server stores process identity and scripts; completion does not implicitly stop running daemons.

Static validation uses the same parser and graph without running tasks or probing Bash. Interactive
plan views can show the layered DAG, task list, and commands; non-interactive use falls back to
text or JSON. The server parses the actual submission again and does not treat local validation
as authorization to execute.
