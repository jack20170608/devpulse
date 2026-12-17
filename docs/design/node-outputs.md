# 节点输出、引用与任务级重试 / Node outputs, references, and task-level retry

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

### 现行契约

生产者用 `outputs: [version]` 声明键，用 `register: prep` 发布结果，再由脚本向 `$DEVPULSE_OUTPUT` 追加 `version=1.2.3`。消费者必须通过 `needs` 直接或间接依赖生产者，用 `environment: {VERSION: "{{ prep.outputs.version }}"}` 传值，在脚本中引用 `"$VERSION"`。模板不做 Bash 转义，不要把外部值直接插进 `shell`。

每次尝试使用独立的输出文件。`retries` 含第一次尝试，`delay` 仅用于两次尝试之间，`timeout` 仅约束单次 shell。重复执行的副作用应由脚本保证幂等。循环的每项有独立的 `outputs`，见 `result.results`；完整示例和限制见[命令指南](../devpulse-cli/pulse-commands.md)与[工作流语言](workflow-language.md)。

以下第 1–14 节是阶段 1 的历史设计，不是现行语法；`${needs.…}`、`env`、`retry` 和 `spec` 已移除。

### 1. 范围

阶段 0 的验证结论是：**内部工具不稳定，任务经常需要手动干预**。因此阶段 1 除了提案原定的节点输出，还加入任务级重试与超时。

| 本阶段做 | 本阶段不做 |
|---|---|
| `outputs` 声明与 `$DEVPULSE_OUTPUT` | 运行参数 `params`（阶段 2，语法已预留） |
| `env` 输入：字面量与对上游输出的引用 | 字符串内插、表达式 |
| `review` 静态校验 | 整次运行的重试与复用（阶段 5） |
| 输出入库与展示 | 长驻进程的输出 |
| 运行时输入摘要 | `http`、`manual`、`llm` 节点 |
| 任务级 `retry` 与 `timeout` | 输出值的凭证掩码（阶段 7） |

### 2. 现状（已按代码核对）

- `PulseConfiguration` 只接受任务字段 `id`、`kind`、`needs`、`spec`，`spec` 只接受 `run`、`ready`、`stop`、`stopTimeout`；未知字段一律拒绝。
- `BashTaskAdapter.task(command)` 返回 `DagTask<Integer>`，结果是退出码；`PulsePlan` 用 `TaskKey.of(name, Integer.class)` 作为键。
- core 的 `TaskContext.result(key)` 只允许读取直接依赖的结果；`TaskOptions(maxAttempts, retryDelay, timeout)` 已存在，但执行层始终使用 `TaskOptions.DEFAULT`。
- `BashShell.script(directory)` 构造进程并继承当前进程的环境，仅移除 `BASH_ENV`、`ENV` 和 `BASH_FUNC_*`。
- 存储：`task` 表有 `fingerprint`、`state`（含 `RETRYING`、`TIMED_OUT`）等列；`task_result` 是以 `(workspace_id, name, fingerprint)` 为主键的复用索引，目前只写不读。
- `TaskFingerprints` 只覆盖命令、依赖和长驻进程设置，并明确排除调度类设置。
- `TaskHistory` 是 Bash 插件与运行记录之间的接缝。

### 3. 配置语法

```yaml
name: preflight

tasks:
  - id: scan
    kind: bash
    outputs: [scan_id]
    retry:
      attempts: 3
      delay: 10s
    timeout: 2m
    spec:
      run: |
        id=$(curl -fsS -H "Authorization: Bearer $SCAN_TOKEN" "$SCAN_URL/scans" | jq -r .id)
        echo "scan_id=$id" >> "$DEVPULSE_OUTPUT"

  - id: scan-result
    kind: bash
    needs: [scan]
    outputs: [verdict, report_path]
    env:
      SCAN_ID: ${needs.scan.outputs.scan_id}
      MIN_SEVERITY: high
    timeout: 30m
    spec:
      run: ./scripts/wait-scan.sh "$SCAN_ID" "$MIN_SEVERITY"
```

新增的四个字段都在任务层而不在 `spec` 内，因为它们属于平台，对将来所有节点类型含义相同。

| 字段 | 类型 | 说明 |
|---|---|---|
| `outputs` | 字符串列表 | 本任务承诺产出的键，匹配 `[a-z][a-z0-9_]*`，最长 64 个字符，不可重复 |
| `env` | 映射 | 变量名到字面量或引用；变量名匹配 `[A-Za-z_][A-Za-z0-9_]*` |
| `retry.attempts` | 整数 | 总尝试次数，1 到 10，默认 1 |
| `retry.delay` | 时长 | 两次尝试的间隔，默认 0 |
| `timeout` | 时长 | 单次尝试的上限，默认无 |

### 4. 引用规则

1. 值如果整体是 `${needs.<任务>.outputs.<键>}`，就是引用；否则是字面量。
2. 本阶段只支持**整值引用**。字面量中出现 `${` 一律拒绝，为将来的内插保留语法。需要拼接时在脚本里完成。
3. 被引用的任务必须出现在本任务的 `needs` 中（直接依赖），且该键在对方的 `outputs` 中声明。这与 core 的限制一致。
4. `${params.*}` 留给阶段 2；本阶段遇到时报“尚不支持”。
5. 变量名不得以 `DEVPULSE_` 开头，不得是 `BASH_ENV`、`ENV` 或以 `BASH_FUNC_` 开头。
6. 环境变量本就从服务进程继承，Bash 节点不需要 `${env.*}` 语法。

### 5. 输出的产出

- 每次尝试前创建一个空文件，路径通过 `DEVPULSE_OUTPUT` 传给进程，位于该次运行的目录下，按任务与尝试次数区分。每次尝试使用新文件，失败尝试的输出不会带入下一次。
- 格式：UTF-8，每行 `key=value`，以第一个 `=` 分隔；空行忽略；同一键多次出现取最后一次；值为单行。
- 只在退出码为 0 时读取。任务失败时输出丢弃。
- 以下情况任务失败，错误类别为输出错误：行格式不合法、键不合命名规则、键未声明、声明的键缺失、超出大小限制。
- 限制：每个任务最多 32 个键，单个值最多 4096 字节。更大的数据写入文件，输出只传路径。
- 长驻进程不支持 `outputs`、`env`、`retry` 和 `timeout`，声明时报错。

### 6. 输入的注入

- 解析后的输入通过 `ProcessBuilder.environment()` 设置为环境变量。**任何情况下都不把值拼入脚本文本**。
- 同名时任务声明的变量覆盖从服务进程继承的变量。
- 值来自外部系统，是不可信数据。作为环境变量时 Bash 不会对其求值；使用者在脚本中仍应加引号引用变量。

### 7. 静态校验

`review`、`--dry-run` 与执行前共用同一套校验，错误定位到 YAML 的具体位置。

| 检查 | 位置 |
|---|---|
| 字段类型、命名规则、重复键、保留变量名、字面量含 `${` | `PulseConfiguration` |
| 引用的任务不在 `needs` 中、键未声明、引用了长驻进程 | `PulsePlan` |
| `retry.attempts` 越界、时长非正、长驻进程上使用这四个字段 | `PulseConfiguration` |

### 8. 运行时数据流

- `BashTaskDefinition` 增加 `outputs`、`inputs` 和任务选项。输入用封闭类型表达：`Literal(value)` 与 `OutputRef(task, key)`。
- 任务结果类型由 `Integer` 改为记录 `BashResult(int exitCode, Map<String, String> outputs)`，`PulsePlan` 中的 `TaskKey` 随之修改。
- 适配器执行任务时，对每个 `OutputRef` 调用 `context.result(TaskKey.of(task, BashResult.class))` 取值，设置环境变量，运行，然后解析输出文件。
- `PulsePlan.workflow` 把 `retry` 和 `timeout` 转成 `TaskOptions` 传给 core。
- **`devpulse-core` 不修改。**

### 9. 持久化

| 变更 | 说明 |
|---|---|
| 新表 `task_output(run_id, name, output_key, output_value)` | 主键 `(run_id, name, output_key)`，随任务级联删除；列名避开保留字 |
| `task.input_digest` | 本次执行实际输入的摘要，无输入时为空 |
| `task.attempts` | 实际尝试次数，供界面显示“重试了几次” |
| `task_result` 主键加入 `input_digest` | 复用索引必须区分不同输入，否则阶段 5 会复用到错误的结果 |

- `TaskHistory` 增加记录输出与输入摘要的方法；`RunStore` 增加对应的读写。
- `PlanManifest.Node` 不增加 `outputs`：计划指纹已经覆盖输出声明，重试判断不需要重复记录。
- 运行详情读取输出；运行列表为保持开销不读取输出。
- 表结构变更按现行规则：直接编辑基线 `V1__central-store.sql`，不新增编号迁移，`VERSION` 保持为 1。已有的存储不会自动升级，使用者需要删除旧存储后重建；发布说明与使用说明必须写明这一步。

### 10. 指纹

- **计划指纹**（运行开始时确定，不可变）加入 `outputs` 列表和 `env` 的声明文本（变量名与字面量或引用表达式，按变量名排序）。
- `retry` 和 `timeout` 不计入指纹，沿用“调度类设置不改变节点结果”的现行口径。
- **运行时输入摘要**：对解析后的环境变量按名称排序，计算 `name\0value` 序列的 SHA-256。上游输出变化时摘要变化，下游不会被错误复用。
- 本阶段只负责把两者正确写入；读取复用索引仍属阶段 5。

### 11. 任务级重试与超时

- 直接映射到 core 已有的 `TaskOptions`，不新增调度逻辑。
- 默认不重试。重试会重新执行整个脚本，**只适用于可重复执行的命令**，例如查询和幂等的触发；使用说明必须写明这一点。
- 每次尝试使用新的输出文件；日志沿用现有行为，后续尝试追加到同一文件。
- 取消不触发重试。基础设施类失败（适配器调用 `failRun` 的情形，例如无法启动 Bash）会终止整次运行，不会重试；这是按 core 的现有行为核对后的结论。
- 这只解决“瞬时失败自动再试”。“失败后人工处理，再只重跑失败的部分”属于阶段 5，见第 13 节问题 6。

### 12. 展示、安全与测试

**展示**

- 运行详情接口的任务对象增加 `outputs` 映射与 `attempts`。
- 工作台的任务检查器显示输出键值与尝试次数；`status` 的文本与 JSON 输出同步增加。

**安全**

- 输出与字面量输入会入库并显示，**不得用于传递凭证**；凭证继续只从环境变量读取。使用说明必须写明。
- 输出文件位于运行目录内，由 devpulse 创建，任务只追加。
- 大小与数量限制防止单个任务撑大数据库。

**测试（按 test-on-touch，单文件不超过 150 行）**

| 模块 | 用例 |
|---|---|
| `devpulse-execution` | 引用语法解析；各类校验错误及其定位；指纹对 `outputs` 与 `env` 敏感、对 `retry` 不敏感；输入摘要随值变化 |
| `devpulse-plugin/bash` | 输出文件解析（合法、畸形、重复键、超限）；声明缺失与未声明键导致失败；含 `$(...)`、反引号、分号的值作为环境变量不被执行；重试时输出不串到下一次尝试 |
| `devpulse-storage` | 输出读写；级联删除；复用索引按输入摘要区分；表结构版本测试 |
| `devpulse-server`、`devpulse-cli` | 接口与 `status` 返回输出和尝试次数 |

### 13. 裁决记录

以下各项已由产品负责人于 2026-12-03 裁决，“推荐”列即最终结论。

| # | 问题 | 推荐 | 理由 |
|---|---|---|---|
| 1 | 只支持整值引用，还是支持字符串内插 | **已裁决：只支持整值** | 没有转义问题；拼接可在脚本内完成；语法已为内插预留 |
| 2 | 任务写出未声明的键：拒绝还是忽略 | **已裁决：拒绝** | 能立刻发现拼写错误；声明即契约 |
| 3 | 限制取值：32 个键、单值 4096 字节 | **已裁决：采用** | 足够传递编号、状态和路径；大数据走文件 |
| 4 | 表结构变更：编辑基线并删除旧库，还是新增 `V2` 迁移并升级版本 | **已裁决（2026-12-03）：按现行规则，编辑基线 `V1`，旧库删除重建** | 产品负责人决定；现有运行记录不需要保留 |
| 5 | 任务级 `retry` 与 `timeout` 是否并入本阶段 | **已裁决：并入** | core 已支持，成本低，直接对应阶段 0 的结论 |
| 6 | 是否把阶段 5（重试执行与复用）提前到阶段 1 之后、阶段 2 之前 | **已裁决：提前** | “手动干预后只重跑失败节点”是阶段 0 暴露的主要痛点，比运行参数更紧迫 |
| 7 | 任务失败时是否保留已写出的输出 | **已裁决：丢弃** | 失败任务的输出不可信，下游也不会运行 |

### 14. 实施切分

每一步单独通过 `bash verify.sh`，并同步中英文文档。全部五步已于 2026-12-03 完成。

1. **解析与校验**：`BashTaskDefinition`、`PulseConfiguration`、`PulsePlan`、`TaskFingerprints`。完成后 `review` 能报告全部新错误，但运行行为不变。
2. **执行**：`BashShell` 与 `BashTaskAdapter` 的输出文件、环境注入和结果类型；`TaskOptions` 接入。
3. **持久化**：表结构、`RunStore`、`TaskHistory`、`RunHistory`、`PlanManifest`。
4. **展示**：服务端 DTO、工作台页面、`status`。
5. **文档**：`docs/devpulse-cli/pulse-commands.md` 与相关模块的使用说明和架构文档；把阶段 0 的流程改写为示例。

## English

### Current contract

Declare `outputs: [version]` and `register: prep` on the producer, then append `version=1.2.3` to `$DEVPULSE_OUTPUT`. Consumers must depend on the producer directly or transitively via `needs`. Pass the value with `environment: {VERSION: "{{ prep.outputs.version }}"}` and quote `"$VERSION"` in the script. Templates do not escape Bash syntax; never interpolate external values directly into `shell`.

Each attempt gets a separate output file. `retries` includes the initial attempt, `delay` applies only between attempts, and `timeout` bounds one shell attempt. Make repeated side effects idempotent. Each loop item has its own `outputs` under `result.results`. See the [command guide](../devpulse-cli/pulse-commands.md) and [workflow language](workflow-language.md) for examples and limits.

Sections 1–14 preserve the phase 1 design, not the current syntax. `${needs.…}`, `env`, `retry`, and `spec` have been removed.

### 1. Scope

Phase 0 concluded that **internal tools are unstable and tasks often need manual intervention**. Phase 1 therefore adds task-level retry and timeout to the node outputs originally planned.

| In this phase | Not in this phase |
|---|---|
| `outputs` declaration and `$DEVPULSE_OUTPUT` | Run parameters `params` (phase 2; syntax reserved) |
| `env` inputs: literals and references to upstream outputs | String interpolation, expressions |
| Static validation in `review` | Whole-run retry and reuse (phase 5) |
| Persisted and displayed outputs | Daemon outputs |
| Runtime input digest | `http`, `manual`, and `llm` nodes |
| Task-level `retry` and `timeout` | Credential masking of output values (phase 7) |

### 2. Current state (verified against the code)

- `PulseConfiguration` accepts only the task fields `id`, `kind`, `needs`, and `spec`; `spec` accepts only `run`, `ready`, `stop`, and `stopTimeout`. Unknown fields are rejected.
- `BashTaskAdapter.task(command)` returns `DagTask<Integer>`, the exit code; `PulsePlan` keys tasks with `TaskKey.of(name, Integer.class)`.
- Core's `TaskContext.result(key)` only reads direct dependencies. `TaskOptions(maxAttempts, retryDelay, timeout)` exists, but the execution layer always uses `TaskOptions.DEFAULT`.
- `BashShell.script(directory)` builds the process and inherits the current environment, removing only `BASH_ENV`, `ENV`, and `BASH_FUNC_*`.
- Storage: the `task` table has `fingerprint`, `state` (including `RETRYING` and `TIMED_OUT`), and more; `task_result` is the reuse index keyed by `(workspace_id, name, fingerprint)` and is written but never read.
- `TaskFingerprints` covers only the command, dependencies, and daemon settings, and deliberately excludes scheduling settings.
- `TaskHistory` is the seam between the Bash plugin and run records.

### 3. Configuration syntax

```yaml
name: preflight

tasks:
  - id: scan
    kind: bash
    outputs: [scan_id]
    retry:
      attempts: 3
      delay: 10s
    timeout: 2m
    spec:
      run: |
        id=$(curl -fsS -H "Authorization: Bearer $SCAN_TOKEN" "$SCAN_URL/scans" | jq -r .id)
        echo "scan_id=$id" >> "$DEVPULSE_OUTPUT"

  - id: scan-result
    kind: bash
    needs: [scan]
    outputs: [verdict, report_path]
    env:
      SCAN_ID: ${needs.scan.outputs.scan_id}
      MIN_SEVERITY: high
    timeout: 30m
    spec:
      run: ./scripts/wait-scan.sh "$SCAN_ID" "$MIN_SEVERITY"
```

The four new fields sit at task level rather than inside `spec`, because they belong to the platform and mean the same for every future node kind.

| Field | Type | Description |
|---|---|---|
| `outputs` | List of strings | Keys this task promises to produce, matching `[a-z][a-z0-9_]*`, up to 64 characters, no duplicates |
| `env` | Mapping | Variable name to a literal or a reference; names match `[A-Za-z_][A-Za-z0-9_]*` |
| `retry.attempts` | Integer | Total attempts, 1 to 10, default 1 |
| `retry.delay` | Duration | Delay between attempts, default 0 |
| `timeout` | Duration | Limit for one attempt, default none |

### 4. Reference rules

1. A value that is entirely `${needs.<task>.outputs.<key>}` is a reference; anything else is a literal.
2. This phase supports **whole-value references** only. A literal containing `${` is rejected, reserving the syntax for future interpolation. Concatenate inside the script when needed.
3. The referenced task must appear in this task's `needs` (a direct dependency), and the key must be declared in its `outputs`. This matches core's restriction.
4. `${params.*}` is reserved for phase 2; in this phase it is reported as not yet supported.
5. Variable names must not start with `DEVPULSE_`, must not be `BASH_ENV` or `ENV`, and must not start with `BASH_FUNC_`.
6. Environment variables are already inherited from the server process, so Bash nodes need no `${env.*}` syntax.

### 5. Producing outputs

- Before each attempt an empty file is created and its path is passed to the process as `DEVPULSE_OUTPUT`. It lives in the run directory, distinguished by task and attempt. Each attempt gets a new file, so outputs from a failed attempt never carry into the next.
- Format: UTF-8, one `key=value` per line, split at the first `=`; blank lines are ignored; the last occurrence of a key wins; values are single-line.
- The file is read only when the exit code is 0. Outputs of a failed task are discarded.
- The task fails with an output error kind when a line is malformed, a key violates the naming rule, a key is undeclared, a declared key is missing, or a size limit is exceeded.
- Limits: at most 32 keys per task and 4096 bytes per value. Larger data goes to a file and the output carries only the path.
- Daemons do not support `outputs`, `env`, `retry`, or `timeout`; declaring them is an error.

### 6. Injecting inputs

- Resolved inputs are set as environment variables through `ProcessBuilder.environment()`. **Values are never spliced into script text under any circumstances.**
- A variable declared by the task overrides one inherited from the server process.
- Values come from external systems and are untrusted. As environment variables Bash does not evaluate them; users should still quote variables in scripts.

### 7. Static validation

`review`, `--dry-run`, and pre-execution checks share one validation path, and errors point to the exact YAML location.

| Check | Location |
|---|---|
| Field types, naming rules, duplicate keys, reserved variable names, literals containing `${` | `PulseConfiguration` |
| Referenced task not in `needs`, undeclared key, reference to a daemon | `PulsePlan` |
| `retry.attempts` out of range, non-positive durations, any of the four fields on a daemon | `PulseConfiguration` |

### 8. Runtime data flow

- `BashTaskDefinition` gains `outputs`, `inputs`, and task options. Inputs are a sealed type: `Literal(value)` and `OutputRef(task, key)`.
- The task result type changes from `Integer` to the record `BashResult(int exitCode, Map<String, String> outputs)`, and the `TaskKey` in `PulsePlan` changes with it.
- When running a task, the adapter resolves each `OutputRef` with `context.result(TaskKey.of(task, BashResult.class))`, sets environment variables, runs, and then parses the output file.
- `PulsePlan.workflow` turns `retry` and `timeout` into `TaskOptions` for core.
- **`devpulse-core` does not change.**

### 9. Persistence

| Change | Description |
|---|---|
| New table `task_output(run_id, name, output_key, output_value)` | Primary key `(run_id, name, output_key)`, cascading with the task; the column names avoid reserved words |
| `task.input_digest` | Digest of the actual inputs of this execution; empty with no inputs |
| `task.attempts` | Actual attempt count, so the UI can show how many retries happened |
| `input_digest` added to the `task_result` primary key | The reuse index must distinguish inputs, or phase 5 would reuse the wrong result |

- `TaskHistory` gains methods to record outputs and the input digest; `RunStore` gains the matching reads and writes.
- `PlanManifest.Node` does not gain `outputs`: the plan fingerprint already covers the declaration, so retry decisions need no second record.
- The run detail reads outputs; the run list skips them to stay cheap.
- The schema changes under the current rule: edit the `V1__central-store.sql` baseline directly, add no numbered migration, and keep `VERSION` at 1. Existing stores are not upgraded automatically; users must delete the old store and let it be rebuilt, and the release notes and usage guide must state this step.

### 10. Fingerprints

- The **plan fingerprint** (fixed when the run starts, immutable) adds the `outputs` list and the declared `env` text (variable names with their literal or reference expression, sorted by name).
- `retry` and `timeout` are excluded, following the existing rule that scheduling settings do not change a node's result.
- The **runtime input digest**: sort resolved environment variables by name and compute SHA-256 over the `name\0value` sequence. A changed upstream output changes the digest, so a downstream node is never reused wrongly.
- This phase only writes both correctly; reading the reuse index remains phase 5.

### 11. Task-level retry and timeout

- These map directly to core's existing `TaskOptions`; no new scheduling logic is added.
- No retry by default. A retry reruns the whole script, so it **only suits commands that are safe to repeat**, such as queries and idempotent triggers. The usage guide must say so.
- Each attempt uses a new output file; logs keep the existing behaviour of appending later attempts to the same file.
- Cancellation never triggers a retry. Infrastructure failures (where the adapter calls `failRun`, such as being unable to start Bash) end the whole run without retrying; this was verified against core's current behaviour.
- This only covers "retry a transient failure automatically". "Fix something by hand, then rerun only what failed" belongs to phase 5; see question 6 in section 13.

### 12. Display, security, and tests

**Display**

- The task object in the run detail API gains an `outputs` map and `attempts`.
- The workbench task inspector shows output keys and values and the attempt count; `status` text and JSON output gain the same.

**Security**

- Outputs and literal inputs are stored and displayed, so they **must not carry credentials**; credentials still come only from environment variables. The usage guide must say so.
- The output file lives in the run directory, is created by devpulse, and is only appended to by the task.
- Size and count limits stop one task from bloating the database.

**Tests (test-on-touch, each file under 150 lines)**

| Module | Cases |
|---|---|
| `devpulse-execution` | Reference parsing; each validation error and its location; fingerprints sensitive to `outputs` and `env` and insensitive to `retry`; the input digest changes with values |
| `devpulse-plugin/bash` | Output file parsing (valid, malformed, duplicate keys, over limit); missing declared keys and undeclared keys fail the task; values containing `$(...)`, backticks, or semicolons are not executed when passed as environment variables; outputs do not leak across attempts |
| `devpulse-storage` | Output reads and writes; cascade deletion; the reuse index distinguishes input digests; schema version test |
| `devpulse-server`, `devpulse-cli` | The API and `status` return outputs and attempts |

### 13. Decisions

The product owner decided every item below on 2026-12-03; the recommendation column is the final answer.

| # | Question | Recommendation | Rationale |
|---|---|---|---|
| 1 | Whole-value references only, or string interpolation too | **Decided: Whole-value only** | No escaping problem; concatenation can happen in the script; the syntax is reserved for interpolation |
| 2 | A task writes an undeclared key: reject or ignore | **Decided: Reject** | Typos surface immediately; a declaration is a contract |
| 3 | Limits: 32 keys and 4096 bytes per value | **Decided: Adopt** | Enough for identifiers, statuses, and paths; large data goes to files |
| 4 | Schema change: edit the baseline and delete old stores, or add a `V2` migration and bump the version | **Decided (2026-12-03): follow the current rule, edit the `V1` baseline, delete and rebuild old stores** | The product owner's decision; existing run records need not be kept |
| 5 | Whether task-level `retry` and `timeout` join this phase | **Decided: Join** | Core already supports them, the cost is low, and they answer the phase 0 finding directly |
| 6 | Whether phase 5 (retry execution and reuse) moves to right after phase 1, before phase 2 | **Decided: Move it** | "Rerun only failed nodes after manual intervention" is the main pain phase 0 exposed and is more urgent than run parameters |
| 7 | Whether outputs written by a failed task are kept | **Decided: Discard** | A failed task's outputs are untrustworthy and its dependents do not run anyway |

### 14. Implementation slices

Each slice passes `bash verify.sh` on its own and updates the Chinese and English documents together. All five slices were completed on 2026-12-03.

1. **Parsing and validation**: `BashTaskDefinition`, `PulseConfiguration`, `PulsePlan`, `TaskFingerprints`. Afterwards `review` reports every new error while run behaviour is unchanged.
2. **Execution**: the output file, environment injection, and result type in `BashShell` and `BashTaskAdapter`; `TaskOptions` wired in.
3. **Persistence**: schema, `RunStore`, `TaskHistory`, `RunHistory`, `PlanManifest`.
4. **Display**: server DTOs, the workbench page, `status`.
5. **Documentation**: `docs/devpulse-cli/pulse-commands.md` and the usage and architecture documents of the touched modules; rewrite the phase 0 workflow as an example.
