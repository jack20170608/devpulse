# 工作流语言设计 / Workflow language design

[中文](#中文) | [English](#english)

## 中文

### 0. 定位与范围

devpulse 是一个个人执行工作台。workflow YAML 是它的新语言，目标是 **在本地 DAG 执行器上提供 Ansible 风格的少量 L2 语义**，不是 Ansible 兼容层。

本版只保留少量、语义明确的能力：

- 变量与简单模板：`vars`、`register`、`{{ var.path }}`。
- 条件与循环：`when`、`loop`（列表，`item`）、`retries`/`delay`/`until`、`failed_when`。
- 动作：`shell`、`command`、`daemon`、`debug`、`assert`、`fail`、`meta`。
- 结果：`SUCCESS`、`SKIPPED`、`FAILED`、`CANCELLED`；循环结果有 `results` 列表。
- DAG：`needs` 是唯一依赖声明；列表顺序不产生依赖；独立任务并行。
- 已落地的 P1/P2 扩展：`tags`、静态 `include_tasks`、`loop_control`（`index_var`/`label`/`pause`）、`command`、`args.creates`/`removes`、`no_log`、顶层 `roles`、`meta`。

明确 **不引入** Ansible 中被广泛批评或过于复杂的设计：

- 隐式变量优先级、`set_fact` 全局可变状态、`include_vars`、`vars_files`。
- `handlers`/`notify` 的隐式末尾执行和 `changed_when` 耦合；需要后续动作时写成显式任务。
- `ignore_errors`、`failed_when: false` 这种吞错误写法；错误应显式处理，不提供静默忽略。
- `block`/`rescue`/`always` 的嵌套控制流（至少当前阶段不做）。
- 完整 Jinja2：宏、过滤器、方法调用、`{% %}`、任意 Python 表达式。
- `with_*`、动态 include、inventory、SSH、`become`、`delegate_to`、Ansible Galaxy。
- 旧的 `id`/`kind`/`spec` schema；不保留双解析器，遇到旧字段直接报错。

P1 的简单项（`tags`、静态 `include_tasks`、`loop_control`）和 P2 的 `command`、`args.creates/removes`、`no_log`、顶层 `roles`、`meta` 已实现。`block`/`rescue`/`always` 与 `changed_when`/`handlers` 仍不在当前范围。

### 1. 核心模型

#### 1.1 任务与 DAG

一个 workflow 只有一层任务列表：

```text
Workflow
├── name
├── vars
└── tasks (list)
    ├── leaf task
    └── leaf task with needs
```

- 任务必须有一个 action key：`shell`、`daemon`、`debug`、`assert`、`fail` 之一。
- `needs` 引用当前 workflow 的任务 id；决定执行顺序，不依赖列表顺序。
- 同一层中相互独立的任务可以并行；总并发由现有执行器控制。
- 没有 block、没有嵌套 scope、没有 handler。

#### 1.2 结果

每个任务只有一个最终 outcome：

| Outcome | 产生方式 | 下游继续？ | 对 run 的影响 |
|---|---|---|---|
| `SUCCESS` | 正常完成；`failed_when` 为假 | 是 | 无 |
| `SKIPPED` | `when` 为假 | 是 | 无 |
| `FAILED` | 未忽略的失败（退出码、超时、表达式错误、断言、异常） | 否 | run 失败 |
| `CANCELLED` | run 或任务被取消 | 否 | run 取消 |

结果对象字段保持最小：

- `rc`、`stdout`、`stderr`
- `failed`、`skipped`
- `attempts`
- `outputs`
- `item`（loop 当前 item）
- `results`（loop 聚合）

没有 `changed`、`ignored` 字段。

#### 1.3 与现有 core DAG 的关系

- `devpulse-core` 保持纯 DAG 调度，不感知变量、模板、loop 或 `when`。
- `SKIPPED` 由 L2 任务动作返回为普通成功结果，结果对象携带 `skipped=true`；core 认为节点完成，下游继续。
- `FAILED` 抛出/失败，core 跳过下游；独立分支继续。
- `CANCELLED` 沿用 core 取消语义。
- `retries`/`until` 由 L2 任务动作管理，避免和 core 的 `TaskOptions.attempts` 双重循环。

### 2. Schema

文件位置不变：`.workflow/<id>.yaml`；文件名 stem 是 workflow id；一个 YAML mapping 文档。

```yaml
name: Release
vars:
  version: "1.2.3"
  targets: [api, web]

tasks:
  - id: prepare
    shell: |
      echo "version=$VERSION" >> "$DEVPULSE_OUTPUT"
    environment:
      VERSION: "{{ version }}"
    outputs: [version]
    register: prep

  - id: build
    needs: [prepare]
    shell: make build
    when: prep.rc == 0
    retries: 3
    delay: 5s
    until: result.rc == 0
    register: build

  - id: test
    name: Test {{ item }}
    needs: [build]
    loop: "{{ targets }}"
    shell: make test TARGET={{ item }}
    register: tests

  - id: check
    needs: [test]
    assert:
      that: tests.failed == false
      msg: Tests failed
```

#### 2.1 顶层字段

| 字段 | 必需 | 说明 |
|---|---|---|
| `name` | 否 | 展示名；缺省为文件 stem |
| `vars` | 否 | 静态变量 mapping，可为任意 YAML 值 |
| `tasks` | 是 | 非空任务列表 |
| `roles` | 否 | 顶层静态角色列表；每项可为角色名或 `{name, vars, tags}` |

未知顶层字段报错。没有 `handlers`。

`include_tasks` 是任务列表中的**静态包含指令**，不是 DAG 节点：

```yaml
- include_tasks: common/tasks.yaml
  vars: {message: included}
  tags: [shared]
```

被包含文件可以是任务列表，或带 `tasks` 的 mapping；路径相对当前文件解析。任务 id 合并后必须全局唯一；包含环和超过 32 层会报错。

`roles` 从工作区的 `roles/<name>/` 静态加载：

```text
roles/<name>/tasks/main.yaml      # 必需
roles/<name>/defaults/main.yaml   # 可选
roles/<name>/vars/main.yaml       # 可选
```

角色任务继承 `defaults < workflow vars < role vars < include/role directive vars < task vars`；角色 `tags` 附加到其全部任务。

#### 2.2 任务字段

任务必须且只能有一个 action key：

- `shell: <string>`：Bash 脚本；沿用现有 Bash 契约（`bash --noprofile --norc -s --`，不支持交互）。
- `command: <string|list>`：直接执行 argv，不经过 shell 展开；字符串形式按空白和引号拆分。
- `daemon: <mapping>`：devpulse 守护进程；包含 `run`、`ready: { cmd, timeout, interval, checkTimeout }`、可选 `stop`、`stopTimeout`。
- `debug: <string|mapping>`：`msg` 展示；无副作用。
- `assert: <mapping>`：`that`（单个表达式，不再做列表隐式 AND）、可选 `msg`。
- `fail: <string|mapping>`：`msg`，无条件失败。
- `meta: <operation>`：调度器操作，支持 `noop`、`flush_handlers`、`end_play`；不启动进程。

通用字段：

| 字段 | 说明 |
|---|---|
| `id` | 必填；workflow 内唯一；`^[a-z][a-z0-9_-]*$` |
| `name` | 可选；显示名，可模板化 |
| `needs` | 依赖任务 id 列表 |
| `vars` | 任务级静态变量 |
| `when` | 单个布尔表达式；为假则 SKIPPED |
| `environment` | 环境变量 mapping；值可模板化 |
| `tags` | 任务标签列表；`--tags`/`--skip-tags` 选择 |
| `no_log` | 布尔值；隐藏 shell/command 输出及 debug/assert/fail 文本，daemon 不支持 |
| `args` | `chdir`、`creates`、`removes`；后两者满足条件时直接 SKIPPED |
| `outputs` | 声明的 Bash 输出键（沿用 `$DEVPULSE_OUTPUT`） |
| `register` | 把任务结果注册为变量；workflow 内唯一 |
| `loop` | 列表表达式；v1 必须解析为 list |
| `loop_control` | `index_var`（0 起始）、`label`（展示模板）、`pause`（项间等待） |
| `retries` | 总尝试次数；缺省 1，不弄隐式默认值 |
| `delay` | 两次尝试间隔；缺省 0s，允许 `0s` |
| `until` | 表达式；每次尝试后求值，为真才结束 |
| `failed_when` | 单个表达式；覆盖默认失败判断 |
| `timeout` | 单次尝试超时 |

约束：

- `retries` 是总尝试次数（1–10，缺省 1）。没有 `until` 时成功即停；有 `until` 时见 4.2。
- `delay` 只发生两次尝试之间；最后一次后不 delay。
- 没有 `changed_when`、`notify`、`ignore_errors`。
- `id`、`name`、`vars`、`needs`、`when`、`register` 适用于所有动作。其余字段按下表限制：

| 字段 | shell / command | daemon | debug / assert / fail | meta |
|---|---|---|---|---|
| `loop`、`loop_control`、`retries`、`delay`、`until` | 是 | 否 | 是 | 否 |
| `environment`、`args`、`outputs`、`timeout`、`failed_when` | 是 | 否 | 否 | 否 |

例如 `debug: ok` 可以配 `retries: 2`，不能配 `timeout: 2s`。`when: false` 合法，`failed_when: false`（含字符串形式）非法。旧任务的 `id` 保留，`kind`、`spec`、`env`、`retry` 不再接受。

### 3. 变量与表达式

#### 3.1 变量

来源与优先级（低到高）：

1. workflow `vars`
2. task `vars`
3. `register` 结果
4. loop 局部变量：`item`、`loop.index`、`loop.index0`、`loop.first`、`loop.last`

规则：

- 任务只能引用其 **祖先任务**（通过 `needs` 传递闭包可达）的 register 变量；非祖先引用是 plan 期/运行期错误。
- workflow 内 register 名字唯一；并行分支写同名 register 是校验错误。
- `vars` 顶层键和 register 名匹配 `[A-Za-z_][A-Za-z0-9_]*`；保留 `item`、`loop`、`result`、`true`、`false`、`null`、`and`、`or`、`not`。声明的 register 名不能在非祖先位置退回到同名静态变量。
- 不存在 `set_fact`、全局事实或隐式变量。
- 模板只支持 `{{ var.path }}`：不带过滤器、算术、函数或方法调用。
- `when`/`until`/`failed_when` 是裸表达式，不需要 `{{ }}`。

#### 3.2 表达式

只支持一个小的表达式语言：

- 字面量：`true`、`false`、`null`、整数、字符串。
- 变量路径：`result.rc`、`prep.stdout`、`item`。
- 比较：`==`、`!=`、`<`、`<=`、`>`、`>=`。
- 布尔：`and`、`or`、`not`、括号。
- `failed_when`/`until` 里的 `result` 指当前尝试结果；不能引用任务自己的 register 名。
- 不支持 Jinja 宏、`{% %}`、过滤器、函数调用、管道、任意方法调用。
- 未定义变量、类型错误、语法错误是任务 `FAILED`，不是 `when=false`；不能忽略。
- `name`/`environment`/`shell`/`args`/`loop` 可以包含 `{{ var.path }}`；`$VAR` 保持由 Bash 原样解释。
- 表达式实现不引入模板引擎依赖：实现一个小型递归下降解析器即可。
- 优先级从高到低为括号/值、比较、`not`、`and`、`or`；布尔运算短路，不做隐式类型转换。整值模板保留类型，混合文本只插入非空标量。配置结构错误在加载时报告，图与引用错误在规划时报告，求值错误不会转为跳过。

### 4. 语义

#### 4.1 DAG 与并行

- 全部 `needs` 完成后调度；未被取消才运行。
- 独立任务并行；总并发沿用现有 execution budget。
- 一个任务引用非祖先 register 是错误，避免“碰巧先跑完”的不确定性。

#### 4.2 `when`、`loop`、`retries`/`until`、`failed_when`

- `when` 在任务开始前（loop 时每个 item 开始前）求值；假 → SKIPPED，继续下游。
- `loop` 解析必须为 list；每个 item 绑定 `item` 和 `loop`；item 在节点内顺序执行。
- `when` 对每个 item 单独求值；SKIPPED 的 item 不运行命令。
- 每个 item 最多尝试 `retries` 次；每次尝试后先求 `failed_when`，再求 `until`。
- 无 `failed_when` 时，默认失败是 Bash 非 0 退出码、超时或执行器异常。
- `failed_when` 仅覆盖 shell 正常退出后的失败判断，不能覆盖超时、取消、启动、输出契约或表达式错误。先计算失败，再用处理后的 `result` 判断 `until`。

| 条件 | 处理 |
|---|---|
| 无 `until` | 成功即停；可重试失败在剩余次数内继续 |
| `until` 为真 | 立即结束，保留本次成功或失败 |
| `until` 为假 | 有剩余次数则继续，耗尽则失败，即使最后一次退出码为 0 |
| 取消、表达式或基础设施错误 | 立即终止，不重试 |

- 未忽略的 item 失败会停止剩余 item 并将整个任务记为 `FAILED`；不存在继续剩余 item 的开关。
- `register` 的 loop 结果是：

```text
{
  results: [每个 item 的结果],
  failed: 任一 item 失败,
  skipped: 全部 item 跳过,
  attempts: 各 item 实际尝试次数之和，单项次数见 results 中的 attempts
}
```

- 跳过项计 0 次。`skipReason` 区分 `CONDITION_FALSE`、`EMPTY_LOOP`、`ALL_ITEMS_SKIPPED`、`DEPENDENCY_FAILED`、`ARGUMENT_SKIP`（`args.creates/removes`）与 `END_PLAY`（`meta: end_play` 后的剩余任务）；仅依赖失败阻断下游。
- 没有 `register` 时，当前尝试结果用 `result` 访问。
- 表达式错误一律 FAILED，不能被 `failed_when` 或任何开关吞掉。
- `timeout` 是每次尝试超时；取消传播到运行中的 Bash；取消不执行后续任务。

#### 4.3 错误与恢复

- 不存在 `ignore_errors`、`block`/`rescue`/`always`、`handlers`。
- 一个任务失败会阻断其下游并让 run 失败；独立分支继续。
- 如果需要“允许某任务失败但继续”，应把它写成显式检查任务，用 `failed_when` 把可接受的失败条件转换为成功（需要明确表达式，不能是 `false` 这种省略写法）。
- `assert`/`fail` 是显式失败任务；`assert` 通过 `that` 表达式判断，`fail` 无条件失败。

#### 4.4 daemon

- daemon 可出现在任意任务位置，不允许在 `loop` 中。
- `when` 为假时不启动进程、不登记健康状态，仍释放下游。绑定通过 `DagDaemon.completeWithoutStarting` 返回完成值，不伪造 READY。
- 沿用现有 daemon 生命周期：ready 后释放启动槽；不会自动停止；用户用 `stop`。
- daemon 的 `outputs`/`environment`/`retries`/`timeout` 不支持（与现有实现一致）。

### 5. 运行时与模块边界

- `devpulse-core`：保持纯 DAG 调度；不感知变量、模板、loop、`when`。
- `devpulse-plugin/bash`：抽 `BashExecutor`（command、env、cwd、timeout、output file、log sink）返回 `BashResult`；不再负责 `TaskInput.OutputRef` 解析或 L2 retry 循环。
- `devpulse-execution`：新增 `workflow` 包：
  - `WorkflowConfiguration`：v2 parser/validator，保留 YAML origin 行号。
  - `WorkflowPlan`：任务图，复用 core `DagGraph`。
  - `ExpressionEngine`：小型表达式解析/求值器；无模板引擎依赖。
  - `TaskRuntime`：变量、`when`、`loop`、`retries`/`until`/`failed_when`、`register`、结果。
  - `TaskOutcome`/`TaskResult`：最小结果模型。
  - `RunRecorder`：写入 run history，记录处理后的 outcome。
- `devpulse-storage`：修改 V1 基线，不升级旧库，由用户手动重建，不自动删除。复用 attempts，记录 outcome、跳过原因和结构化 results，从 outcome 派生 failed、skipped。
- `devpulse-server`：`GET /api/runs/{id}` 的 `snapshot.tasks[]` 返回 `action`、`outcome`、`failed`、`skipped`、`attempts` 和 `skipReason`；完成统计单独计取消。日志接口不变。
- `devpulse-cli`：`workflow validate` 和 `run start` 共用解析器；保留 `id`，拒绝 `kind`、`spec`、`env`、`retry`。
- Web 看板：DAG 节点显示 outcome；无需 block 展开、handler 阶段或 changed 标记。
- MCP（后续）：返回 outcome/attempts 字段，不泄漏 Ansible 术语。

#### 5.1 task id 与历史

- 预览时 CLI 的 `id` 是 YAML 任务标识，`name` 是展示模板。历史中 `name` 对应 YAML 的 `id`，`displayName` 是模板，`id` 是日志用的运行内标识。`needs`、`run logs` 都使用 YAML 任务标识。
- loop item 结果保存在任务结果的 `results` 中，不单独创建任务记录。
- 日志按任务保存；每个 attempt 和 item 的日志追加到任务日志，或按明确分隔符标注。
- 每次尝试的 stdout、stderr 各保留最多 64 KiB 的完整 UTF-8 前缀并分别标记截断；完整内容写日志。历史保留最终结果（含实际 rc、输出与已处理的各项结果）；缺少下游所需结果时重跑，不伪造 rc。

### 6. 实施阶段

**P0（当前）**

1. 新 `WorkflowConfiguration`/`WorkflowPlan`，移除 v1 `id/kind/spec` parser；旧字段给出明确错误。
2. `ExpressionEngine`（小型递归下降，无 Jinjava/Jinja 依赖）+ 严格变量。
3. 变量 scope：workflow/task `vars` + `register` + loop locals；非祖先引用校验。
4. 叶子任务：`shell`、`daemon`、`debug`、`assert`、`fail`、`register`、`when`、`loop`、`retries`/`delay`/`until`、`failed_when`。
5. `TaskOutcome` 映射到 core（SKIPPED 作为成功结果，FAILED 抛异常）。
6. 更新 run history/API/CLI 最小字段。
7. 更新内置 workflow、模板、配置文档和测试；跑 module 级测试。

**P1（已实现简单项）**

- `tags`、静态 `include_tasks`、`loop_control` 的 `index_var`/`label`/`pause`。
- `block`/`rescue`/`always`、`changed_when`/`handlers` 仍不做。

**P2（已实现）**

- `command`、`args.creates/removes`、`no_log`、顶层 `roles`、`meta`。

补充语义：

- `command` 以 argv 直接启动，不经过 shell；字符串形式只做空白和引号拆分，不展开 `$VAR` 或通配符。
- `args.creates` 存在或 `args.removes` 不存在时，任务直接记为 `SKIPPED`（`ARGUMENT_SKIP`），不启动进程。
- `no_log` 隐藏 shell/command 的 stdout/stderr 以及 debug/assert/fail 文本；日志不写入这些内容，`register` 的声明 `outputs` 仍保留给下游。daemon 不支持 `no_log`。
- `meta` 支持 `noop`、`flush_handlers`、`end_play`；`flush_handlers` 在 P1 简单项没有 handlers 时是无操作；`end_play` 停止继续调度，剩余任务记为 `SKIPPED`/`END_PLAY`，没有任务失败时整次运行成功。
- `tags` 只选择带任一匹配 tag 的任务及其 `needs` 祖先；`skip-tags` 排除匹配任务及其下游。`--tags`/`--skip-tags` 的选择写入运行 manifest，重试沿用。
- `loop_control.index_var` 绑定 0 起始索引；`label` 只影响展示；`pause` 在相邻 item 之间等待，可被取消打断。

### 7. 非目标与实施决策

非目标：

- Ansible 模块、inventory、SSH、`become`、`delegate_to`、Ansible Galaxy、playbook 顶层 play 列表。
- 完整 Jinja2/Python 表达式、任意方法调用、过滤器/测试体系。
- 旧的 `id`/`kind`/`spec` schema 和自动迁移。
- handlers/notify、ignore_errors、set_fact、block/rescue/always、changed_when。

阶段 0 的决策见 2.2、3、4 和 5。进度见[实施计划](workflow-language-implementation-plan.md)。

### 8. 示例（完整）

```yaml
name: Release pipeline
vars:
  version: "1.2.3"
  targets: [api, web]

tasks:
  - id: prepare
    name: Prepare version
    shell: |
      echo "version=$VERSION" >> "$DEVPULSE_OUTPUT"
    environment:
      VERSION: "{{ version }}"
    outputs: [version]
    register: prep

  - id: build
    name: Build
    needs: [prepare]
    shell: make build
    when: prep.rc == 0
    retries: 3
    delay: 5s
    until: result.rc == 0
    register: build

  - id: test
    name: Test {{ item }}
    needs: [build]
    loop: "{{ targets }}"
    shell: make test TARGET={{ item }}
    register: tests

  - id: check
    name: Check result
    needs: [test]
    assert:
      that: tests.failed == false
      msg: Tests failed
```

## English

### 0. Position and scope

devpulse is a personal execution workbench. Its workflow YAML is a new language whose goal is **a small Ansible-style L2 semantic subset on a local DAG executor**, not an Ansible compatibility layer.

This version keeps only a small set of clear capabilities:

- Variables and simple templates: `vars`, `register`, `{{ var.path }}`.
- Conditions and loops: `when`, `loop` (list, `item`), `retries`/`delay`/`until`, `failed_when`.
- Actions: `shell`, `command`, `daemon`, `debug`, `assert`, `fail`, `meta`.
- Outcomes: `SUCCESS`, `SKIPPED`, `FAILED`, `CANCELLED`; loop results carry a `results` list.
- DAG: `needs` is the only dependency declaration; list order does not create dependencies; independent tasks run in parallel.
- Implemented P1/P2 extensions: `tags`, static `include_tasks`, `loop_control` (`index_var`/`label`/`pause`), `command`, `args.creates`/`removes`, `no_log`, top-level `roles`, and `meta`.

We explicitly **do not** introduce Ansible designs that are widely criticized or too complex:

- Implicit variable precedence, `set_fact` global mutable state, `include_vars`, `vars_files`.
- Implicit end-of-run `handlers`/`notify` and coupling to `changed_when`; later actions are explicit tasks.
- Error swallowing via `ignore_errors` or `failed_when: false`; errors are handled explicitly, never silently ignored.
- Nested control flow from `block`/`rescue`/`always` (not in this phase).
- Full Jinja2: macros, filters, method calls, `{% %}`, arbitrary Python expressions.
- `with_*`, dynamic include, inventory, SSH, `become`, `delegate_to`, Ansible Galaxy.
- The old `id`/`kind`/`spec` schema; no dual parser, old fields error immediately.

P1's simple items (`tags`, static `include_tasks`, `loop_control`) and P2's `command`, `args.creates/removes`, `no_log`, top-level `roles`, and `meta` are implemented. `block`/`rescue`/`always` and `changed_when`/`handlers` remain out of scope.

### 1. Core model

#### 1.1 Tasks and DAG

A workflow has exactly one task list:

```text
Workflow
├── name
├── vars
└── tasks (list)
    ├── leaf task
    └── leaf task with needs
```

- A task must have exactly one action key: `shell`, `daemon`, `debug`, `assert`, or `fail`.
- `needs` references task ids in the same workflow; it determines execution order, never list order.
- Independent tasks in the same layer may run in parallel; total concurrency follows the existing executor.
- No blocks, no nested scopes, no handlers.

#### 1.2 Outcomes

Each task has one final outcome:

| Outcome | Produced by | Dependents continue? | Effect on run |
|---|---|---|---|
| `SUCCESS` | Normal completion; `failed_when` false | Yes | None |
| `SKIPPED` | `when` false | Yes | None |
| `FAILED` | Unignored failure (exit code, timeout, expression error, assert, exception) | No | Run fails |
| `CANCELLED` | Run or task cancelled | No | Run cancelled |

Minimal result fields:

- `rc`, `stdout`, `stderr`
- `failed`, `skipped`
- `attempts`
- `outputs`
- `item` (current loop item)
- `results` (loop aggregate)

There is no `changed` or `ignored` field.

#### 1.3 Relationship to the existing core DAG

- `devpulse-core` stays a pure DAG scheduler and knows nothing about variables, templates, loops, or `when`.
- `SKIPPED` is returned by the L2 task action as an ordinary successful result carrying `skipped=true`; core sees the node as complete and dependents continue.
- `FAILED` throws/fails, so core skips dependents; independent branches continue.
- `CANCELLED` uses existing core cancellation semantics.
- `retries`/`until` are managed by the L2 task action, avoiding a double retry loop with core `TaskOptions.attempts`.

### 2. Schema

Location is unchanged: `.workflow/<id>.yaml`; the file stem is the workflow id; one YAML mapping document.

```yaml
name: Release
vars:
  version: "1.2.3"
  targets: [api, web]

tasks:
  - id: prepare
    shell: |
      echo "version=$VERSION" >> "$DEVPULSE_OUTPUT"
    environment:
      VERSION: "{{ version }}"
    outputs: [version]
    register: prep

  - id: build
    needs: [prepare]
    shell: make build
    when: prep.rc == 0
    retries: 3
    delay: 5s
    until: result.rc == 0
    register: build

  - id: test
    name: Test {{ item }}
    needs: [build]
    loop: "{{ targets }}"
    shell: make test TARGET={{ item }}
    register: tests

  - id: check
    needs: [test]
    assert:
      that: tests.failed == false
      msg: Tests failed
```

#### 2.1 Top-level fields

| Field | Required | Meaning |
|---|---|---|
| `name` | No | Display name; defaults to the file stem |
| `vars` | No | Static variable mapping (any YAML values) |
| `tasks` | Yes | Non-empty task list |

Unknown top-level fields are errors. There are no `handlers`.

#### 2.2 Task fields

A task must have exactly one action key:

- `shell: <string>`: Bash script; existing contract (`bash --noprofile --norc -s --`, non-interactive).
- `daemon: <mapping>`: devpulse daemon; `run`, `ready: { cmd, timeout, interval, checkTimeout }`, optional `stop`, `stopTimeout`.
- `debug: <string|mapping>`: prints `msg`; no side effect.
- `assert: <mapping>`: `that` (one expression, no list implicit-AND), optional `msg`.
- `fail: <string|mapping>`: `msg`, unconditional failure.

Common fields:

| Field | Meaning |
|---|---|
| `id` | Required; unique in the workflow; `^[a-z][a-z0-9_-]*$` |
| `name` | Optional; display name, templatable |
| `needs` | Dependency task id list |
| `vars` | Static task-level variables |
| `when` | One boolean expression; false means SKIPPED |
| `environment` | Environment mapping; values templatable |
| `args` | Only `chdir` (relative to workspace) |
| `outputs` | Declared Bash output keys (existing `$DEVPULSE_OUTPUT`) |
| `register` | Registers the result as a variable; unique in the workflow |
| `loop` | List expression; v1 must resolve to a list |
| `retries` | Total attempts; default 1, no implicit magic |
| `delay` | Delay between attempts; default 0s, `0s` allowed |
| `until` | Expression evaluated after each attempt; true ends the item |
| `failed_when` | One expression; overrides default failure |
| `timeout` | Per-attempt timeout |

Constraints:

- `retries` is the total attempt count (1–10, default 1). Without `until`, stop on success; with `until`, see 4.2.
- `delay` only happens between attempts, never after the last one.
- No `changed_when`, `notify`, or `ignore_errors`.
- All actions accept `id`, `name`, `vars`, `needs`, `when`, and `register`. Other fields follow this matrix:

| Fields | shell | daemon | debug / assert / fail |
|---|---|---|---|
| `loop`, `retries`, `delay`, `until` | Yes | No | Yes |
| `environment`, `args.chdir`, `outputs`, `timeout`, `failed_when` | Yes | No | No |

For example, `debug: ok` accepts `retries: 2` but not `timeout: 2s`. `when: false` is valid; `failed_when: false` (including the string form) is not. Keep task `id`, but reject legacy `kind`, `spec`, `env`, and `retry`.

### 3. Variables and expressions

#### 3.1 Variables

Sources and precedence (low to high):

1. Workflow `vars`
2. Task `vars`
3. `register` result
4. Loop locals: `item`, `loop.index`, `loop.index0`, `loop.first`, `loop.last`

Rules:

- A task may reference register variables produced by its **ancestor tasks** (reachable through `needs`); non-ancestor references are plan-time/runtime errors.
- Register names are unique in the workflow; parallel branches writing the same register name are validation errors.
- Top-level `vars` keys and register names match `[A-Za-z_][A-Za-z0-9_]*`. Reserve `item`, `loop`, `result`, `true`, `false`, `null`, `and`, `or`, and `not`. A non-ancestor register reference cannot fall back to a static variable of the same name.
- There is no `set_fact`, global fact, or implicit variable.
- Templates support only `{{ var.path }}`: no filters, arithmetic, functions, or method calls.
- `when`/`until`/`failed_when` are bare expressions, not wrapped in `{{ }}`.

#### 3.2 Expressions

Only a small expression language is supported:

- Literals: `true`, `false`, `null`, integers, strings.
- Variable paths: `result.rc`, `prep.stdout`, `item`.
- Comparisons: `==`, `!=`, `<`, `<=`, `>`, `>=`.
- Booleans: `and`, `or`, `not`, parentheses.
- In `failed_when`/`until`, `result` means the current attempt result; neither may reference the task's own register name.
- No Jinja macros, `{% %}`, filters, function calls, pipes, or arbitrary method calls.
- Undefined variables, type errors, and syntax errors make the task `FAILED`, not `when=false`; they cannot be ignored.
- `name`/`environment`/`shell`/`args`/`loop` may contain `{{ var.path }}`; `$VAR` remains interpreted by Bash.
- No template-engine dependency: implement a small recursive-descent parser.
- Precedence from highest to lowest is parentheses/values, comparisons, `not`, `and`, `or`. Boolean operators short-circuit without implicit conversion. Whole-value templates preserve types; mixed text accepts only non-null scalars. Report structural errors at load time and graph/reference errors at planning time. Evaluation errors never become skips.

### 4. Semantics

#### 4.1 DAG and parallelism

- Scheduled after all `needs` finish and while not cancelled.
- Independent tasks run in parallel; total concurrency uses the existing execution budget.
- Referencing a non-ancestor register is an error, avoiding "happened to finish first" nondeterminism.

#### 4.2 `when`, `loop`, `retries`/`until`, `failed_when`

- `when` is evaluated before a task (and before each loop item); false means SKIPPED and dependents continue.
- `loop` must resolve to a list; each item binds `item` and `loop`; items run sequentially inside the node.
- `when` is evaluated per item; SKIPPED items do not run the command.
- Each item attempts at most `retries` times; after each attempt evaluate `failed_when`, then `until`.
- Without `failed_when`, default failure is a non-zero Bash exit code, timeout, or executor exception.
- `failed_when` overrides only normal shell exit classification, never timeouts, cancellation, startup, output contract, or expression errors. Evaluate failure first, then evaluate `until` against the processed `result`.

| Condition | Behavior |
|---|---|
| No `until` | Stop on success; retry eligible failures while attempts remain |
| `until` true | Stop and keep the current success or failure |
| `until` false | Retry if possible; exhaustion fails even if the last exit code was 0 |
| Cancellation, expression or infrastructure error | Stop immediately without retry |

- An unignored item failure stops remaining items and marks the task `FAILED`; there is no switch to continue remaining items.
- A loop's registered result is:

```text
{
  results: [result per item],
  failed: any item failed,
  skipped: all items skipped,
  attempts: sum of actual attempts; individual counts are in results
}
```

- Skipped items count as zero attempts. `skipReason` distinguishes `CONDITION_FALSE`, `EMPTY_LOOP`, `ALL_ITEMS_SKIPPED`, `DEPENDENCY_FAILED`, `ARGUMENT_SKIP` (`args.creates/removes`), and `END_PLAY` (tasks remaining after `meta: end_play`); only dependency failure blocks dependents.
- Without `register`, the current attempt result is available as `result`.
- Expression errors are always FAILED and cannot be swallowed by `failed_when` or any switch.
- `timeout` is per attempt; cancellation propagates to running Bash; cancellation skips later tasks.

#### 4.3 Errors and recovery

- No `ignore_errors`, `block`/`rescue`/`always`, or `handlers`.
- A failed task blocks dependents and fails the run; independent branches continue.
- To "allow a task to fail and continue", write an explicit check task and use `failed_when` to convert acceptable failure conditions into success (an explicit expression, not an omitted `false`).
- `assert`/`fail` are explicit failure tasks; `assert` judges via `that`, `fail` always fails.

#### 4.4 Daemons

- Daemons may appear at any task position, never inside `loop`.
- A false `when` starts no process, records no health, and releases dependents. The binding returns a value through `DagDaemon.completeWithoutStarting` without faking READY.
- Existing daemon lifecycle: readiness releases the startup slot; never auto-stopped; users run `stop`.
- Daemons do not support `outputs`/`environment`/`retries`/`timeout` (existing behavior).

### 5. Runtime and module boundaries

- `devpulse-core`: pure DAG scheduling; no variables, templates, loops, or `when`.
- `devpulse-plugin/bash`: extract `BashExecutor` (command, env, cwd, timeout, output file, log sink) returning `BashResult`; no `TaskInput.OutputRef` parsing or L2 retry loop.
- `devpulse-execution`: add a `workflow` package:
  - `WorkflowConfiguration`: v2 parser/validator preserving YAML origin lines.
  - `WorkflowPlan`: task graph reusing core `DagGraph`.
  - `ExpressionEngine`: small expression parser/evaluator; no template-engine dependency.
  - `TaskRuntime`: variables, `when`, `loop`, `retries`/`until`/`failed_when`, `register`, results.
  - `TaskOutcome`/`TaskResult`: minimal result model.
  - `RunRecorder`: writes processed outcomes to run history.
- `devpulse-storage`: edit the V1 baseline. Users manually rebuild old stores; do not upgrade or automatically delete them. Reuse attempts, record outcome, skip reason and structured results, and derive failed and skipped from outcome.
- `devpulse-server`: `snapshot.tasks[]` in `GET /api/runs/{id}` reports `action`, `outcome`, `failed`, `skipped`, `attempts`, and `skipReason`. Completion counts cancellations separately. Log endpoints are unchanged.
- `devpulse-cli`: `workflow validate` and `run start` share a parser. Keep `id`; reject `kind`, `spec`, `env`, and `retry`.
- Web dashboard: DAG nodes show outcome; no block expansion, handler stage, or changed marker.
- MCP (later): return outcome/attempts fields; no Ansible terminology leaks.

#### 5.1 Task ids and history

- CLI previews use `id` for the YAML task identifier and `name` for the display template. In history, `name` is the YAML `id`, `displayName` is the template, and `id` is the per-run log identifier. Both `needs` and `run logs` use the YAML task identifier.
- Loop item results live in the task result `results`; no separate task records.
- Logs stay per task; each attempt/item appends to the task log, or is marked with an explicit separator.
- Capture up to 64 KiB of complete UTF-8 prefixes for stdout and stderr separately per attempt, with individual truncation flags. Keep full logs. Retain final results including actual rc, outputs and processed items in history; rerun if downstream data is missing rather than fabricating rc.

### 6. Phases

**P0 (current)**

1. New `WorkflowConfiguration`/`WorkflowPlan`, removing the v1 `id/kind/spec` parser; old fields error clearly.
2. `ExpressionEngine` (small recursive descent, no Jinjava/Jinja dependency) with strict variables.
3. Variable scopes: workflow/task `vars` + `register` + loop locals; non-ancestor reference validation.
4. Leaf tasks: `shell`, `daemon`, `debug`, `assert`, `fail`, `register`, `when`, `loop`, `retries`/`delay`/`until`, `failed_when`.
5. Map `TaskOutcome` to core (SKIPPED as success result, FAILED throws).
6. Update run history/API/CLI minimal fields.
7. Update built-in workflows, templates, configuration docs, and tests; run module-level tests.

**P1 (simple items implemented)**

- `tags`, static `include_tasks`, `loop_control` (`index_var`/`label`/`pause`).
- `block`/`rescue`/`always`, `changed_when`/`handlers` remain out of scope.

**P2 (implemented)**

- `command`, `args.creates/removes`, `no_log`, top-level `roles`, `meta`.

Additional semantics:

- `command` starts argv directly without a shell; the string form only splits whitespace and quotes, with no `$VAR` or glob expansion.
- With `args.creates` present or `args.removes` absent, the task is marked `SKIPPED` (`ARGUMENT_SKIP`) without starting a process.
- `no_log` hides shell/command stdout/stderr and debug/assert/fail text; logs omit them, while declared `outputs` remain available to downstream registers. Daemons do not support `no_log`.
- `meta` supports `noop`, `flush_handlers`, and `end_play`; `flush_handlers` is a no-op without handlers; `end_play` stops scheduling, remaining tasks are `SKIPPED`/`END_PLAY`, and the run succeeds unless a task failed.
- `tags` selects tasks with any matching tag plus their `needs` ancestors; `skip-tags` removes matching tasks and their descendants. The selection is stored in the run manifest and reused on retry.
- `loop_control.index_var` binds a zero-based index; `label` affects presentation only; `pause` waits between adjacent items and is cancellable.

### 7. Non-goals and implementation decisions

Non-goals:

- Ansible modules, inventory, SSH, `become`, `delegate_to`, Ansible Galaxy, playbook top-level play lists.
- Full Jinja2/Python expressions, arbitrary method calls, a filter/test system.
- The old `id`/`kind`/`spec` schema and automatic migration.
- handlers/notify, ignore_errors, set_fact, block/rescue/always, changed_when.

See 2.2, 3, 4, and 5 for phase 0 decisions. Track progress in the [implementation plan](workflow-language-implementation-plan.md).

### 8. Full example

```yaml
name: Release pipeline
vars:
  version: "1.2.3"
  targets: [api, web]

tasks:
  - id: prepare
    name: Prepare version
    shell: |
      echo "version=$VERSION" >> "$DEVPULSE_OUTPUT"
    environment:
      VERSION: "{{ version }}"
    outputs: [version]
    register: prep

  - id: build
    name: Build
    needs: [prepare]
    shell: make build
    when: prep.rc == 0
    retries: 3
    delay: 5s
    until: result.rc == 0
    register: build

  - id: test
    name: Test {{ item }}
    needs: [build]
    loop: "{{ targets }}"
    shell: make test TARGET={{ item }}
    register: tests

  - id: check
    name: Check result
    needs: [test]
    assert:
      that: tests.failed == false
      msg: Tests failed
```
