# devpulse-execution 使用说明 / devpulse-execution usage

[中文](#中文) | [English](#english)

## 中文

### 这个模块是什么

Pulse 的执行内核：把 `.workflow/<id>.yaml` 变成可执行计划，并把一次执行完整记录下来。

它不注册命令，也不做终端渲染。CLI 静态校验与服务端执行共用解析和规划；实际运行由服务端发起。

### 内容

| 类型 | 职责 |
|------|------|
| `WorkflowConfiguration` / `YamlConfiguration` | 读取并校验 YAML，转换为 Typesafe Config |
| `WorkflowPlan` | 校验任务图和祖先注册结果的可见性 |
| `TaskRuntime` / `RunRecorder` | 在单节点内执行条件、循环和重试，记录真实结果与跳过原因 |
| `TaskFingerprints` | 计算逐节点执行指纹 |
| `RetryPlan` | 依据父运行与指纹计算重跑/复用集合 |
| `RunService` | 执行一次运行：绑定动作、记录历史、写入复用索引 |

### 使用

```java
var plan = WorkflowConfiguration.load(directory, file).plan();
var outcome =
        RunService.execute(shell, directory, target, workflowRef, plan, concurrency,
                console, id -> {}, runsDirectory, store, RunService.Reuse.NONE);
```

调用方保留三件事，模块不替它决定：

1. **Bash 发现与错误分类**——缺少 Bash 是环境问题，不是执行失败。
2. **计划构建**——配置无效与目标不存在属于不同的错误类别。
3. **结果呈现**——文本、JSON 或 HTTP 响应由调用方决定。

`RunService.execute` 抛出的 `IOException` 与 `InterruptedException` 保持原语义：前者是基础设施故障，后者是取消。

### 组件集成测试

`src/test/java/io/github/devpulse/execution/workflow/integration/` 为每种 `TaskAction` 保留独立的集成测试：`ShellComponentIntegrationTest`、`CommandComponentIntegrationTest`、`DaemonComponentIntegrationTest`、`DebugComponentIntegrationTest`、`AssertComponentIntegrationTest`、`FailComponentIntegrationTest`、`MetaComponentIntegrationTest`。共用的 YAML 用例放在 `src/test/resources/workflow-components/<component>/`，测试通过真实 Bash 与运行记录执行。`ComponentIntegrationCoverageTest` 会检查每个动作类型都有对应测试类；新增动作时必须同时新增 `<动作名>ComponentIntegrationTest` 及其组件用例。

## English

### What this module is

The Pulse execution kernel: it turns `.workflow/<id>.yaml` into an executable plan and records a run completely.

It registers no commands and renders nothing. CLI validation and server execution share parsing and planning; the server starts actual runs.

### Contents

| Type | Responsibility |
|------|----------------|
| `WorkflowConfiguration` / `YamlConfiguration` | Read and validate YAML, converting it to Typesafe Config |
| `WorkflowPlan` | Validate the graph and visibility of ancestor registers |
| `TaskRuntime` / `RunRecorder` | Handle conditions, loops, and retries inside a node and record actual outcomes and skip reasons |
| `TaskFingerprints` | Compute per-node execution fingerprints |
| `RetryPlan` | Decide what to rerun or reuse from a parent run and its fingerprints |
| `RunService` | Execute one run: bind actions, record history, publish the reuse index |

### Usage

```java
var plan = WorkflowConfiguration.load(directory, file).plan();
var outcome =
        RunService.execute(shell, directory, target, workflowRef, plan, concurrency,
                console, id -> {}, runsDirectory, store, RunService.Reuse.NONE);
```

The caller keeps three decisions:

1. **Bash discovery and error classification** — a missing Bash is an environment problem, not a failed run.
2. **Plan construction** — an invalid configuration and a missing target are different error classes.
3. **Result rendering** — text, JSON, or an HTTP response belongs to the caller.

`RunService.execute` keeps its exceptions honest: `IOException` means infrastructure, `InterruptedException` means cancellation.

### Component integration tests

`src/test/java/io/github/devpulse/execution/workflow/integration/` keeps one dedicated integration test per `TaskAction`: `ShellComponentIntegrationTest`, `CommandComponentIntegrationTest`, `DaemonComponentIntegrationTest`, `DebugComponentIntegrationTest`, `AssertComponentIntegrationTest`, `FailComponentIntegrationTest`, and `MetaComponentIntegrationTest`. Shared YAML cases live in `src/test/resources/workflow-components/<component>/` and execute through real Bash and run records. `ComponentIntegrationCoverageTest` checks that every action type has its test class; adding an action requires adding its `<Action>ComponentIntegrationTest` and component cases too.
