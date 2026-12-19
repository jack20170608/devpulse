# 工作流语言实施计划 / Workflow language implementation plan

[中文](#中文) | [English](#english)

## 中文

依据：[工作流语言设计](workflow-language.md)。本清单记录 P0 的 32 项任务，P0 已全部完成；随后追加实现了 P1 的简单项（`tags`、静态 `include_tasks`、`loop_control`）和 P2 全量（`command`、`args.creates/removes`、`no_log`、`roles`、`meta`）。P1 剩余的 `block`/`rescue`、`changed_when`/`handlers` 仍不在范围内。

### M1：规范、模型与规划（阶段 0–2）

- [x] `wf-00-language` **0.1 明确语言字段与校验规则。** 确认五种动作的字段矩阵、保留名、遮蔽、运算符优先级、模板值类型及错误阶段。保留任务 `id`，拒绝旧 `kind`、`spec`、`env` 和 `retry`；为规则列出可验收的正反例。
- [x] `wf-00-semantics` **0.2 确认条件、循环、重试及 daemon 语义。** 用行为表明确无 `until`、耗尽次数、`failed_when` 冲突及不可覆盖的错误；确认空循环、首个失败停止、尝试次数汇总和跳过原因。确认 daemon 禁止 `loop`，验证 `when: false` 不启动进程的方案，并区分既定规则与待决建议。
- [x] `wf-00-history` **0.3 确认存储升级与结果保留策略。** 确定修改 V1 基线还是新增迁移，明确旧库处理，不默认删除用户数据；约定 stdout/stderr 的截断、循环结果存储范围，以及历史展示和复用所需字段。
- [x] `wf-01-actions` **1.1 定义通用任务与五种动作。** 在 `devpulse-execution` 的 `workflow` 包定义 `TaskDefinition` 和 sealed `TaskAction`，区分稳定的 `id` 与可模板化的 `name`。验收：`shell`、`daemon`、`debug`、`assert`、`fail` 均可表达，非 Bash 动作无需伪造命令。前置：`wf-00-language`、`wf-00-semantics`。
- [x] `wf-01-results` **1.2 定义统一任务结果。** 用 `TaskOutcome` 和 `TaskResult` 表达退出码、输出流、声明输出、尝试次数、循环项和聚合结果、跳过原因及截断信息；确保 `failed`、`skipped` 与 outcome 一致。区分语言结果和存储复用索引，覆盖普通、循环、跳过、失败和取消。前置：`wf-00-history`、`wf-00-semantics`。
- [x] `wf-02-yaml` **2.1 实现 `WorkflowConfiguration`。** 复用 `YamlConfiguration` 的单文档、大小、嵌套、重复键及行号校验；校验顶层字段、唯一动作、各动作字段、时长（含 `delay: 0s`）和输出限制。验收：设计第 8 节能解析，旧字段和类型错误可定位到文件、行和字段。前置：`wf-01-actions`。
- [x] `wf-02-graph` **2.2 构建 `WorkflowPlan`。** 复用 `DagGraph` 检查任务 ID、缺失依赖、自依赖和环；仅用 `needs` 建边，保留错误位置并提供祖先可达关系。覆盖乱序声明、独立分支及多路汇聚。前置：`wf-01-results`、`wf-02-yaml`。

### M2：表达式与变量作用域（阶段 3–4）

- [x] `wf-03-expressions` **3.1 实现表达式引擎。** 用递归下降解析实现字面量、变量路径、比较、`and`/`or`/`not`、括号和短路，并提取静态引用。不引入通用脚本引擎；测试优先级、未定义与 `null` 的区别、类型错误及不支持的语法。前置：`wf-00-language`。
- [x] `wf-03-templates` **3.2 实现保留类型的模板。** 仅支持 `{{ var.path }}`；整值引用保留值类型，混合文本按规则插值。测试 `loop`、`name`、`shell`、`environment`、`args` 等字段，Bash `$VAR` 原样保留，不支持过滤器、方法或宏。前置：`wf-03-expressions`。
- [x] `wf-04-visibility` **4.1 校验 register 的唯一性和可见性。** 收集表达式和模板引用，校验重复名、非法自引用、`needs` 传递闭包及可静态确认的输出键。允许跨层祖先引用，拒绝兄弟分支引用，不增加隐式边。前置：`wf-02-graph`、`wf-03-templates`。
- [x] `wf-04-scope` **4.2 实现不可变作用域。** 按约定组织 workflow/task `vars`、可见 register、`item`、`loop` 和当前尝试的 `result`。覆盖遮蔽、`loop.index`/`index0`/`first`/`last`、`result` 的可用位置及并行和循环项之间的隔离。前置：`wf-01-actions`、`wf-01-results`、`wf-03-expressions`。
- [x] `wf-04-registers` **4.3 实现每次运行独立的结果注册表。** 在 execution 层发布已完成的任务结果，按规划时确定的祖先关系限制读取，不改变 core 仅能读取直接依赖的契约。覆盖跳过、跨层读取、并行分支与不同运行的隔离。前置：`wf-04-scope`、`wf-04-visibility`。

### M3：执行运行时（阶段 5–6）

- [x] `wf-05-executor` **5.1 抽取单次 `BashExecutor`。** 传入已解析的脚本、环境、工作目录、超时、输出文件及日志接口，普通非零退出作为 `BashResult` 返回；保留 Bash 调用、环境限制、进程清理、超时和取消能力。插件不解析 L2 引用、不控制 L2 重试。前置：`wf-00-history`、`wf-00-semantics`。
- [x] `wf-05-streams` **5.2 分离输出流并隔离尝试。** 并发读取 stdout/stderr 并限制采集量；完整任务日志追加且标记循环项和尝试，每次尝试使用独立的 `$DEVPULSE_OUTPUT`。验证大输出不阻塞、日志不覆盖、失败尝试不污染后续输出，并保留输出校验。前置：`wf-05-executor`。
- [x] `wf-06-actions` **6.1 实现四种普通动作。** 在 `TaskRuntime` 接入 `shell`、`debug`、`assert`、`fail`，渲染参数，处理工作区相对 `chdir` 和环境。验收：shell 原始结果可检查，debug 不产生外部副作用，assert 判断单一布尔表达式，fail 明确失败。前置：`wf-04-registers`、`wf-05-streams`。
- [x] `wf-06-loop` **6.2 实现 `when` 与串行 `loop`。** 解析列表、逐项绑定局部变量并求值条件；跳过不执行动作，失败按确认规则停止，按输入顺序聚合，不新增 DAG 节点。覆盖空列表、全跳过、部分跳过、非列表和中途失败。前置：`wf-06-actions`。
- [x] `wf-06-retry` **6.3 实现单次超时和 L2 重试。** 用阶段 0 的判定表实现 `retries`、`delay`、`timeout`、`failed_when` 和 `until`，先判失败再判退出重试。验证末次不等待、取消打断等待与进程、表达式错误不被吞掉，core 不再重复重试。前置：`wf-06-actions`。
- [x] `wf-06-daemon` **6.4 接入 daemon 生命周期。** 复用 `DaemonManager` 和 `DagDaemon`。验证不允许循环，条件跳过不伪造进程或健康状态；保留就绪释放启动槽、启动超时、健康丢失、手动停止和不自动停止。前置：`wf-04-registers`、`wf-05-executor`。
- [x] `wf-06-binding` **6.5 绑定 DAG 并映射结果。** 串联 `WorkflowPlan`、`TaskRuntime` 与 `RunService`，发布 register。条件跳过正常释放下游，失败携带结果并阻断下游，取消沿用 core；覆盖独立分支并行、并发预算和实际尝试次数。前置：`wf-06-daemon`、`wf-06-loop`、`wf-06-retry`。

### M4：持久化与跨运行复用（阶段 7–8）

- [x] `wf-07-schema` **7.1 扩展任务持久化。** 按确认策略更新 SQL、`Schema`、`TaskRecord` 和 DAO；保留生命周期 `state`，存储 outcome、动作、跳过原因与循环结果，复用 `attempts`、`exit_code` 和 `task_output`。验证新旧库处理、读写往返和删除一致性。前置：`wf-01-actions`、`wf-01-results`。
- [x] `wf-07-recording` **7.2 用 `RunRecorder` 记录处理后的结果。** 衔接 `WorkflowRun` 与 `RunHistory`，保留实际尝试次数、结果、错误、输出和 daemon 健康；失败和取消路径保留诊断。验证每个顶层任务只有一条记录，重启后可读。前置：`wf-06-binding`、`wf-07-schema`。
- [x] `wf-07-summary` **7.3 统一统计和跳过原因。** 以语言结果而非 core `SUCCESS` 汇总，区分主动跳过、依赖阻断、取消和 daemon 就绪或丢失。验收：快照、计数和完成结果一致，主动跳过不计为成功。前置：`wf-07-recording`。
- [x] `wf-08-fingerprints` **8.1 更新执行指纹和失效规则。** 更新 `TaskFingerprints`、`PlanManifest` 与 `RetryPlan`，覆盖影响结果的变量、动作、模板、条件、循环、目录、输出和执行策略；语义变化使节点和下游失效，纯展示变化不触发无关重跑。前置：`wf-00-semantics`、`wf-04-visibility`。
- [x] `wf-08-reuse` **8.2 恢复完整复用结果。** 更新 `RunService.Reuse` 与 Server `RunRetry`，恢复实际退出码、下游所需的注册结果和循环信息；旧结果不完整时重跑相关节点和下游，不复用 daemon。以非零退出被判成功且两次运行的下游行为相同为验收。前置：`wf-07-recording`、`wf-08-fingerprints`。

### M5：入口接入、迁移与交付（阶段 9–10）

- [x] `wf-09-api` **9.1 接入 Server。** 统一保存校验、预览、提交、重试、快照和完成统计；返回动作、outcome、`failed`、`skipped`、`attempts` 和必要的循环信息。保持日志接口及来源选择行为，以 API 契约测试验收。前置：`wf-07-summary`、`wf-08-reuse`。
- [x] `wf-09-cli` **9.2 接入 CLI、JSON 和 Review TUI。** 更新 `workflow create`/`validate`、`run start`（含 `--dry-run`）、`run show`/`retry`/`logs` 及展示，区分 ID、名称和动作。验证预览不执行、不创建运行记录，错误分类正确，结果与 Server 一致。前置：`wf-09-api`。
- [x] `wf-09-web` **9.3 更新看板。** 更新状态、筛选、计数与任务详情，展示动作、outcome、跳过原因、尝试次数和循环项。验证主动跳过不被当作依赖失败，循环不增加图节点。前置：`wf-09-api`。
- [x] `wf-10-assets` **10.1 迁移内置工作流与夹具。** 迁移 `hello`、`dev`、`checks`、`parallel`、`ops-inspection`（5 个文件、27 个任务）、`InitCommand` 模板、API HTTP 示例和测试夹具。保持原断言强度，旧格式留下明确的拒绝用例。前置：`wf-04-visibility`。
- [x] `wf-10-cutover` **10.2 一次性切换并移除旧实现。** 删除被替代的解析器、旧绑定和 `TaskInput.OutputRef` 解析，不提供双解析器或自动迁移。验证项目、用户、显式路径三个来源都采用新语法且能定位旧配置错误。前置：`wf-09-cli`、`wf-09-web`、`wf-10-assets`。
- [x] `wf-10-docs` **10.3 同步中英文文档。** 更新语言、配置、节点输出、重试和恢复设计，以及 CLI 使用说明、相关 README 和架构文档。明确旧字段替换、数据库处理、模板与环境边界、重试幂等性和输出限制。前置：`wf-07-schema`、`wf-09-cli`、`wf-10-assets`。
- [x] `wf-10-e2e` **10.4 执行端到端回归。** 覆盖 Release 示例、跨层 register、跳过后继续、循环部分跳过、第三次尝试成功、非零判成功、失败分支隔离和复用。验证巡检示例 20 个任务、`severity=WARN`、`warnings=1`、`critical=0`，运行成功。前置：`wf-10-cutover`。
- [x] `wf-10-gate` **10.5 完成交付门禁。** 按模块补测，使用 Maven reactor 验证并完成 JVM CLI 冒烟。先运行 `free -m`；总内存至少 4 GiB 时运行 `bash verify.sh`，编译器设置或依赖版本变更时加 `--clean`。小内存环境仅做限内存的模块验证，由 CI 跑全量门禁。前置：`wf-10-docs`、`wf-10-e2e`。

## English

Source: [Workflow language design](workflow-language.md). This checklist records the 32 P0 tasks; P0 is complete. P1's simple items (`tags`, static `include_tasks`, `loop_control`) and all P2 items (`command`, `args.creates/removes`, `no_log`, `roles`, `meta`) were implemented afterward. The remaining P1 items (`block`/`rescue`, `changed_when`/`handlers`) remain out of scope.

### M1: Specification, model, and planning (phases 0–2)

- [x] `wf-00-language` **0.1 Define language fields and validation rules.** Confirm the field matrix for all five actions, reserved names, shadowing, operator precedence, template value types, and error phases. Keep task `id`; reject legacy `kind`, `spec`, `env`, and `retry`. Write acceptance examples for valid and invalid cases.
- [x] `wf-00-semantics` **0.2 Resolve condition, loop, retry, and daemon semantics.** Specify behavior without `until`, exhausted attempts, conflicts with `failed_when`, and errors that cannot be overridden. Confirm empty loops, stopping on first failure, attempt aggregation, and skip reasons. Confirm that daemons cannot use `loop` and validate how `when: false` prevents startup. Distinguish settled rules from proposals.
- [x] `wf-00-history` **0.3 Decide storage upgrade and retention policies.** Choose between editing the V1 baseline and adding a migration. Document how old stores are handled; do not delete user data by default. Define stdout/stderr truncation, what loop results to persist, and which fields history and reuse need.
- [x] `wf-01-actions` **1.1 Define the common task model and five actions.** Define `TaskDefinition` and sealed `TaskAction` in the `devpulse-execution` workflow package. Separate stable `id` from templatable `name`. Accept `shell`, `daemon`, `debug`, `assert`, and `fail` without fake commands for non-Bash actions. Prerequisites: `wf-00-language`, `wf-00-semantics`.
- [x] `wf-01-results` **1.2 Define a unified task result.** Model exit codes, streams, declared outputs, attempts, items and aggregates, skip reasons, and truncation in `TaskOutcome` and `TaskResult`. Keep `failed` and `skipped` consistent with outcome. Distinguish language results from the storage reuse index and cover ordinary, loop, skipped, failed, and cancelled tasks. Prerequisites: `wf-00-history`, `wf-00-semantics`.
- [x] `wf-02-yaml` **2.1 Implement `WorkflowConfiguration`.** Reuse `YamlConfiguration` for single-document parsing, size and depth limits, duplicate keys, and line origins. Validate top-level fields, exactly one action, action-specific fields, durations including `delay: 0s`, and output limits. Parse the section 8 example and pinpoint legacy fields and bad types by file, line, and field. Prerequisites: `wf-01-actions`.
- [x] `wf-02-graph` **2.2 Build `WorkflowPlan`.** Reuse `DagGraph` to check task IDs, missing dependencies, self-dependencies, and cycles. Use only `needs` for edges; preserve diagnostics and expose ancestor reachability. Cover out-of-order declarations, independent branches, and fan-in. Prerequisites: `wf-01-results`, `wf-02-yaml`.

### M2: Expressions and variable scope (phases 3–4)

- [x] `wf-03-expressions` **3.1 Implement the expression engine.** Use recursive descent for literals, variable paths, comparisons, `and`/`or`/`not`, parentheses, and short-circuit evaluation. Extract static references; do not add a general-purpose script engine. Test precedence, undefined versus `null`, type errors, and unsupported syntax. Prerequisites: `wf-00-language`.
- [x] `wf-03-templates` **3.2 Implement type-preserving templates.** Support only `{{ var.path }}`. Whole-value references retain their type; mixed text follows interpolation rules. Cover fields such as `loop`, `name`, `shell`, `environment`, and `args`; leave Bash `$VAR` intact and reject filters, methods, and macros. Prerequisites: `wf-03-expressions`.
- [x] `wf-04-visibility` **4.1 Validate register uniqueness and visibility.** Collect references from expressions and templates. Check duplicate names, invalid self-references, the transitive `needs` closure, and statically knowable output keys. Allow indirect ancestors; reject sibling references without adding implicit edges. Prerequisites: `wf-02-graph`, `wf-03-templates`.
- [x] `wf-04-scope` **4.2 Implement immutable scopes.** Apply the agreed order for workflow/task `vars`, visible registers, `item`, `loop`, and current-attempt `result`. Test shadowing, `loop.index`/`index0`/`first`/`last`, `result` availability, and isolation across parallel tasks and loop items. Prerequisites: `wf-01-actions`, `wf-01-results`, `wf-03-expressions`.
- [x] `wf-04-registers` **4.3 Implement a per-run result registry.** Publish completed task results in the execution layer and restrict access to planned ancestors. Keep core's direct-dependency-only contract unchanged. Cover skipped results, indirect reads, parallel branches, and run isolation. Prerequisites: `wf-04-scope`, `wf-04-visibility`.

### M3: Execution runtime (phases 5–6)

- [x] `wf-05-executor` **5.1 Extract a single-attempt `BashExecutor`.** Pass in resolved script, environment, working directory, timeout, output file, and logging. Return ordinary nonzero exits as `BashResult`; preserve Bash invocation, environment restrictions, cleanup, timeout, and cancellation. The plugin does not resolve L2 references or manage L2 retries. Prerequisites: `wf-00-history`, `wf-00-semantics`.
- [x] `wf-05-streams` **5.2 Separate output streams and isolate attempts.** Drain stdout/stderr concurrently with bounded capture, append full task logs labeled by item and attempt, and use a separate `$DEVPULSE_OUTPUT` file per attempt. Verify large output cannot block draining, logs are not overwritten, and failed attempts cannot contaminate later outputs; retain output validation. Prerequisites: `wf-05-executor`.
- [x] `wf-06-actions` **6.1 Implement the four ordinary actions.** Bind `shell`, `debug`, `assert`, and `fail` in `TaskRuntime`, render arguments, and resolve workspace-relative `chdir` and environment. Verify raw shell results are inspectable, debug has no external side effects, assert evaluates one Boolean expression, and fail explicitly fails. Prerequisites: `wf-04-registers`, `wf-05-streams`.
- [x] `wf-06-loop` **6.2 Implement `when` and sequential `loop`.** Resolve a list, bind locals and evaluate the condition per item, skip the action when false, stop on failure according to the agreed rule, and aggregate in input order without adding DAG nodes. Cover empty, all-skipped, partly skipped, non-list, and early-failure cases. Prerequisites: `wf-06-actions`.
- [x] `wf-06-retry` **6.3 Implement per-attempt timeout and L2 retry.** Implement `retries`, `delay`, `timeout`, `failed_when`, and `until` with the phase 0 decision table, evaluating failure before the stop condition. Verify no delay after the final attempt, cancellation of delay and Bash, unsuppressed expression errors, and no duplicate retry in core. Prerequisites: `wf-06-actions`.
- [x] `wf-06-daemon` **6.4 Integrate the daemon lifecycle.** Reuse `DaemonManager` and `DagDaemon`. Verify loops are rejected and conditional skips create no fake process or health state. Preserve readiness slot release, startup timeout, health loss, manual stop, and no automatic stop. Prerequisites: `wf-04-registers`, `wf-05-executor`.
- [x] `wf-06-binding` **6.5 Bind the DAG and map language outcomes.** Connect `WorkflowPlan`, `TaskRuntime`, and `RunService`; publish register results. Conditional skips release dependents, failures retain their result and block dependents, and cancellation follows core. Verify independent branch parallelism, concurrency limits, and actual attempt counts. Prerequisites: `wf-06-daemon`, `wf-06-loop`, `wf-06-retry`.

### M4: Persistence and cross-run reuse (phases 7–8)

- [x] `wf-07-schema` **7.1 Extend task persistence.** Apply the agreed storage policy to SQL, `Schema`, `TaskRecord`, and DAOs. Retain lifecycle `state`; store outcome, action, skip reason, and loop results. Reuse `attempts`, `exit_code`, and `task_output`. Verify new and old store handling, round trips, and consistent deletion. Prerequisites: `wf-01-actions`, `wf-01-results`.
- [x] `wf-07-recording` **7.2 Record processed results with `RunRecorder`.** Connect `WorkflowRun` and `RunHistory`; retain actual attempts, outcomes, errors, outputs, and daemon health, including diagnostics on failure or cancellation. Verify one record per top-level task and readability after restart. Prerequisites: `wf-06-binding`, `wf-07-schema`.
- [x] `wf-07-summary` **7.3 Align counts and skip reasons.** Aggregate by language outcome, not just core `SUCCESS`. Distinguish intentional skips, dependency blocking, cancellation, and daemon readiness or loss. Verify snapshots, counts, and run completion agree; intentional skips are not counted as successes. Prerequisites: `wf-07-recording`.
- [x] `wf-08-fingerprints` **8.1 Update execution fingerprints and invalidation.** Update `TaskFingerprints`, `PlanManifest`, and `RetryPlan` to cover variables, actions, templates, conditions, loops, working directories, outputs, and execution policies that affect results. Semantic changes invalidate the node and descendants; display-only changes do not cause unrelated reruns. Prerequisites: `wf-00-semantics`, `wf-04-visibility`.
- [x] `wf-08-reuse` **8.2 Restore complete results on reuse.** Update `RunService.Reuse` and Server `RunRetry` to restore actual exit codes, register data needed downstream, and loop information. Rerun affected nodes and descendants if old results are incomplete; never reuse daemons. Verify equivalent downstream behavior when a nonzero exit is classified as success. Prerequisites: `wf-07-recording`, `wf-08-fingerprints`.

### M5: Integration, migration, and delivery (phases 9–10)

- [x] `wf-09-api` **9.1 Integrate the Server.** Switch save validation, preview, submission, retry, snapshots, and completion counts. Return action, outcome, `failed`, `skipped`, `attempts`, and necessary loop information. Keep log endpoints and source selection behavior; verify API contracts. Prerequisites: `wf-07-summary`, `wf-08-reuse`.
- [x] `wf-09-cli` **9.2 Integrate the CLI, JSON, and Review TUI.** Update `workflow create`/`validate`, `run start` including `--dry-run`, and `run show`/`retry`/`logs` plus presentation. Distinguish ID, name, and action. Verify previews do not execute or create run records, error classification is correct, and results agree with the Server. Prerequisites: `wf-09-api`.
- [x] `wf-09-web` **9.3 Update the dashboard.** Update status, filters, counts, and task details to show action, outcome, skip reason, attempts, and loop items. Verify intentional skips are not treated as dependency failures and loops add no graph nodes. Prerequisites: `wf-09-api`.
- [x] `wf-10-assets` **10.1 Migrate bundled workflows and fixtures.** Migrate `hello`, `dev`, `checks`, `parallel`, and `ops-inspection` (five files, 27 tasks), the `InitCommand` template, API HTTP examples, and test fixtures. Preserve assertion strength and keep explicit rejection cases for legacy YAML. Prerequisites: `wf-04-visibility`.
- [x] `wf-10-cutover` **10.2 Switch all entry points and remove legacy paths.** Remove the superseded parser, bindings, and `TaskInput.OutputRef` parsing without offering dual parsers or automatic migration. Verify project, user, and explicit path sources all use the new language and locate legacy configuration errors. Prerequisites: `wf-09-cli`, `wf-09-web`, `wf-10-assets`.
- [x] `wf-10-docs` **10.3 Synchronize Chinese and English documentation.** Update the language, configuration, node-output, and retry/resume designs and the related CLI guides, READMEs, and architecture documents. Document field replacements, database handling, template and environment boundaries, retry idempotency, and output limits. Prerequisites: `wf-07-schema`, `wf-09-cli`, `wf-10-assets`.
- [x] `wf-10-e2e` **10.4 Run end-to-end regressions.** Cover the Release example, indirect register access, dependents continuing after a skip, partially skipped loops, success on attempt three, nonzero exits classified as success, branch failure isolation, and reuse. Verify `ops-inspection` has 20 tasks, reports `severity=WARN`, `warnings=1`, and `critical=0`, and succeeds. Prerequisites: `wf-10-cutover`.
- [x] `wf-10-gate` **10.5 Complete the delivery gate.** Add targeted module tests, validate through the Maven reactor, and run JVM CLI smoke checks. Check `free -m` first: run `bash verify.sh` when total RAM is at least 4 GiB, adding `--clean` for compiler or dependency version changes. On smaller hosts, cap memory for module checks and let CI run the full gate. Prerequisites: `wf-10-docs`, `wf-10-e2e`.
