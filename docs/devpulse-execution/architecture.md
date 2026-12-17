# devpulse-execution 架构 / devpulse-execution architecture

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

### 位置

```
devpulse-core    ──┐
devpulse-plugin/bash    ──┼─→ devpulse-execution ──→ devpulse-cli
devpulse-storage ──┘                       └─→ devpulse-server
```

`devpulse-execution` 依赖 `devpulse-core`（调度）、`devpulse-plugin/bash`（执行器）与 `devpulse-storage`（持久化），被 CLI 与服务端复用。它不依赖任何 CLI 模块。运行记录相关类型（`RunHistory`、`PlanManifest`、`WorkflowRun`）在本模块，因为它们是"运行如何被记录与汇总"，不是 Bash 特有行为。

### 分工

| 层 | 负责 | 不负责 |
|----|------|--------|
| core | 纯 DAG 调度：图校验、就绪队列、协作取消 | YAML、进程、持久化 |
| bash | Bash 进程、Daemon、环境事实，`TaskHistory` 接缝 | YAML、退出码、渲染 |
| storage | 运行记录的持久化 | 业务语义、状态机 |
| **execution** | YAML → 计划 → 执行 → 记录与汇总 | 参数解析、输出渲染、退出码 |
| devpulse-cli | picocli 参数、呈现、退出码 | 执行细节 |

### 关键类型

- `WorkflowConfiguration` 只做"读取与校验"，不执行；`WorkflowPlan` 只做"解析与闭包"，不调度。
- `RunService.execute` 为每次运行创建 `RegisterStore` 和 `TaskRuntime`。`needs` 是唯一调度边；任务只能读取祖先的注册结果。`TaskRuntime` 在单个节点内执行条件、循环和重试，`RunRecorder` 将结果写入历史，`WorkflowRun` 按实际 outcome 汇总。
- `RunHistory` 是运行记录的唯一写入者，并实现 `devpulse-plugin/bash` 的 `TaskHistory` 接缝；这样执行器不必依赖本模块。`TaskLogSink` 把一个任务的原始 transcript 与事件流分成两个文件：`logs/<task>.log` 和 `logs/<task>.events.log`。
- `PlanManifest` 记录一次运行不可变的输入与指纹，`WorkflowRun` 只消费 `DagRun` 事件并汇总结果。
- 取消语义由 `RunService` 内的 shutdown hook 维护；调用方无需关心。

### 刻意不做的事

- 不渲染终端输出：`PrintWriter` 由调用方传入，可以指向空流。
- 不决定退出码：`Outcome` 返回结果，分类留给 CLI 与服务端各自定义。
- 不发现 Bash：`BashShell` 由调用方传入，这样"缺少 Bash"能保持独立的环境错误分类。

## English

### Position

```
devpulse-core    ──┐
devpulse-plugin/bash    ──┼─→ devpulse-execution ──→ devpulse-cli
devpulse-storage ──┘                       └─→ devpulse-server
```

`devpulse-execution` depends on `devpulse-core` (scheduling), `devpulse-plugin/bash` (executor), and `devpulse-storage` (persistence), and is reused by both the CLI and the server. It depends on no CLI module. The run-record types (`RunHistory`, `PlanManifest`, `WorkflowRun`) live here because they describe how a run is recorded and summarised, not how Bash behaves.

### Division of labour

| Layer | Owns | Does not own |
|-------|------|--------------|
| core | Pure DAG scheduling: graph validation, ready queue, cooperative cancellation | YAML, processes, persistence |
| bash | Bash processes, daemons, environment facts, the `TaskHistory` seam | YAML, exit codes, rendering |
| storage | Persistence of run records | Business semantics, state machines |
| **execution** | YAML → plan → execution → recording and summary | Argument parsing, rendering, exit codes |
| devpulse-cli | picocli arguments, presentation, exit codes | Execution details |

### Key types

- `WorkflowConfiguration` reads and validates only; `WorkflowPlan` resolves and computes closure only.
- `RunService.execute` creates a `RegisterStore` and `TaskRuntime` per run. Only `needs` defines scheduling edges; tasks can read only ancestor registers. `TaskRuntime` handles conditions, loops, and retries inside one node. `RunRecorder` persists results and `WorkflowRun` counts actual outcomes.
- `RunHistory` is the only writer of run records and implements the `TaskHistory` seam from `devpulse-plugin/bash`, so the executor never depends on this module. `TaskLogSink` keeps a task's raw transcript and event stream in separate files: `logs/<task>.log` and `logs/<task>.events.log`.
- `PlanManifest` records a run's immutable inputs and fingerprints, and `WorkflowRun` only consumes `DagRun` events and summarises the result.
- Cancellation semantics live inside `RunService`; callers do not manage the hook.

### Deliberate omissions

- No terminal rendering: the caller passes the `PrintWriter`, possibly over a null stream.
- No exit codes: `Outcome` returns the result; classification belongs to each front end.
- No Bash discovery: the caller passes `BashShell`, so a missing Bash keeps its own environment classification.
