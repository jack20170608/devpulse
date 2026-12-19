# 配置体系设计 / Configuration design

[中文](#中文) | [English](#english)

## 中文

这是早期设计提案，命令和配置项以[现行 CLI 命令](../devpulse-cli/pulse-commands.md)
和[服务端配置](../../devpulse-server/README.md)为准。

### 1. 问题

当前配置没有体系，四件事各走各的：

| 配置 | 形式 | 位置 | 读取方 |
|---|---|---|---|
| 任务定义 | YAML | 工作区 `.workflow/<id>.yaml` | `WorkflowConfiguration` |
| Jira 连接（[独立项目](https://github.com/jack20170608/jira-cli)） | HOCON | `--config` / `./.jira/` / `~/.jira/` | Jira CLI |
| 服务端参数 | HOCON | `./.devpulse/server.conf` / `~/.devpulse/server.conf` / `-c` | `ServerCommand` |
| 日志 | XML | classpath `logback.xml` | logback |

后果：服务端参数无处可存（每次都要敲）；三种格式并存；日志级别改了要重新打包。

### 2. 职责边界

两类文件的**生命周期不同**，必须分开：

| | workflow 文件 | 应用配置 |
|---|---|---|
| 谁产生 | 用户写给客户端 | 用户写给本机 |
| 谁消费 | 作为 payload **发给服务端** | 客户端自己读 |
| 是否进 git | 是（随工作区走） | 否（本机偏好） |
| 换机器 | 原样带走 | 重建 |
| 格式 | YAML | HOCON |

结论：workflow 文件里**不出现任何服务端或本机配置**；应用配置里**不出现任务定义**。

### 3. 文件与目录

```text
workspace/
├── .workflow/
│   ├── build.yaml          # 一个文件 = 一个 workflow
│   └── deploy.yaml
└── .devpulse/              # 运行时状态（生成物，gitignored）
```

```text
~/.devpulse/
├── server.conf             # 全局应用配置（HOCON）
└── server.json             # 服务端运行状态（程序写，不手改）
```

项目内配置放在 `./.devpulse/server.conf`，全局配置放在 `~/.devpulse/server.conf`。启动时优先使用项目配置，没有再使用全局配置；`-c <path>` 可指定唯一配置文件。

这条规则与独立的 [Jira CLI](https://github.com/jack20170608/jira-cli) 一致：它使用"默认路径 + `--config` 覆盖"的单个 HOCON 文件，本设计把服务端对齐到同一模式。

`.devpulse/` 同时包含运行状态和项目配置文件；`workflows/` 是输入，`server.json` 是运行状态，`server.conf` 是配置。

### 4. workflow 文件

文件名即标识：`.workflow/build.yaml` 的 workflow id 是 `build`。

```yaml
name: 构建流水线          # 可选，仅用于展示；缺省等于文件 stem

tasks:
  - id: compile
    shell: |
      pnpm install
      pnpm build

  - id: test
    needs: [compile]
    shell: pnpm test
```

| 字段 | 必需 | 说明 |
|---|---|---|
| `name` | 否 | 展示名；**不参与寻址**，id 永远是文件 stem |
| `tasks` | 是 | 非空列表；可含静态 `include_tasks` 指令 |
| `roles` | 否 | 顶层静态角色，加载 `roles/<name>/` |
| `tasks[].id` | 是 | 文件内唯一；`^[a-z][a-z0-9_-]*$` |
| `vars`、`tasks[].vars` | 否 | 工作流及任务局部变量 |
| `tasks[].needs` | 否 | 依赖的任务 id；缺省无依赖 |
| `tasks[].tags`、`no_log`、`loop_control` | 否 | 标签选择、隐藏输出、循环展示/索引/等待 |
| 动作字段 | 是 | `shell`、`command`、`daemon`、`debug`、`assert`、`fail`、`meta` 选一，详见[语言规范](workflow-language.md) |

**校验规则**（服务端在提交阶段执行，失败不产生 run 记录）：

- 只允许单个 YAML 文档；未知顶层字段报错（拼写错误不能被静默忽略）
- `id` 重复、`needs` 指向不存在的 id、DAG 有环 → 报错并指出位置
- 文件为空或无 `tasks` → 报错

一个文件一个 DAG，**不跨文件依赖**。

### 5. 组合（阶段 2）

跨文件复用仍是提案。当前版本不支持嵌套工作流，旧提案中的 `kind: workflow` 和 `spec.file` 会被静态校验拒绝。

### 6. 命令面

| 命令 | 参数 | 行为 |
|---|---|---|
| `devpulse run start build` | workflow id | 按名称提交工作流 |
| `devpulse run start .workflow/build.yaml` | 路径 | 直接使用该文件 |
| `devpulse workflow list` | 无 | 列出可用工作流 |
| `devpulse workflow validate build` | workflow id | 只解析建图、不执行 |
| `devpulse workflow create build` | workflow id | 生成 `.workflow/build.yaml` 模板 |
| `devpulse server start -c ./dev.conf` | 配置文件路径 | 使用该配置启动 |

按名称自动查找时先查项目 `.workflow/`，再查个人 `~/.devpulse/workflows/`；可用 `--source project` 或 `--source user` 限定来源，也可直接指定文件路径。

`.devpulse.yaml` 不再被读取；`run` 不再有 target 概念。

### 7. 应用配置

单文件 HOCON，全部键都有默认值：

```hocon
devpulse {
  workflows {
    dir = ".workflow"             # 相对工作区目录
  }

  server {
    host = 127.0.0.1
    port = 18080
  }

  run {
    directory = "."               # 服务端 doctor 报告的工作区目录
  }

  log {
    level = info                  # trace|debug|info|warn|error
  }

  storage {
    database = "/home/user/.devpulse/server-data"
    runs = "/home/user/.devpulse/runs"
  }

  opencode {
    mode = direct                 # direct|bridge
    url = "http://127.0.0.1:4096"
    bridge-root = "/home/user/.devpulse/opencode-bridge"
  }
}
```

- 发现顺序：`./.devpulse/server.conf` → `~/.devpulse/server.conf` → 内置默认值
- 覆盖：`-c <path>`（显式文件，必须存在；不会回退）
- 发现到的文件不存在时使用内置默认值；内置默认值来自 classpath 的 `config/server-default.conf`
- 文件存在但格式错误时**报错退出**，不静默回退
- `server.host` 只接受回环地址，其它值在加载阶段拒绝

### 8. 优先级

配置文件是唯一的配置输入；`-c` 只选择文件，不覆盖具体字段：

```text
程序默认值  <  环境变量  <  配置文件
```

配置文件路径遵循 `-c` > 当前目录 `.devpulse/server.conf` > `~/.devpulse/server.conf` > 默认值。
所有 server 子配置（Web、Run、Log、Storage、Opencode）都由 `AppConfig` 聚合，但各自保留独立
record。

加载器记录每个最终值的来源，`devpulse doctor` 输出：

```text
Effective configuration
  server.port      18080   (default)
  log.level        debug   (~/.devpulse/server.conf)
  run.directory    .       (default)
```

### 9. 密钥

密钥优先使用环境变量（如 `DEVPULSE_OPENCODE_PASSWORD`、`JIRA_API_TOKEN`）。配置文件可能被提交，
密钥放进去迟早会泄漏。为满足"配置可由文件加载"的要求，`opencode.password` 也允许出现在配置文件
或 CLI 中，但部署时应限制文件权限，并优先使用环境变量；`--opencode-password` 还会出现在进程列表中。

### 10. 服务端接口影响

客户端指定工作流来源、名称及服务端执行目录：

```text
POST /api/runs
{ "workflow": { "source": "auto", "name": "build" }, "execution": { "directory": "/path/to/workspace" } }
```

服务端读取一次文件，再用相同内容解析、校验、建图、计算哈希及保存运行快照。CLI 的 `review` 和 `--dry-run` 在本地解析文件。

### 11. 日志

`logback.xml` 已删除，改由 `Logging.configure(level)` 在启动时程序化安装 console appender：

- `devpulse.log.level` 控制 `io.github.devpulse` 日志级别；第三方库固定 WARN，避免 debug 时被 Netty/Hikari 淹没
- 少一种格式，也消掉 Joran/XML 的反射启动路径

测试仍用 `logback-test.xml` 静音，只在测试 classpath 上。

### 12. 迁移清单

| 位置 | 改动 |
|---|---|
| `WorkflowConfiguration` | 解析单 workflow 文件；顶层校验 |
| `WorkflowPlan` | 去掉 target 解析，计划即整个文件 |
| `RunCommand` / `ReviewCommand` | 参数 `[TARGET]` → `[WORKFLOW]`；寻址规则 |
| `InitCommand` | 生成 `.workflow/<id>.yaml` |
| `ServerCommand` | 增加 `-c/--config`；端口/目录默认值来自配置 |
| `DoctorCommand` | 增加"生效配置 + 来源"一节 |
| `ServerContext` | 直接使用启动时解析的 `AppConfig` |
| 测试 | `WorkflowFileTest`、`RunCommandJsonTest`、`ReviewCommandJsonTest`、`RunDetailEndToEndTest` |
| 文档 | `devpulse-cli/README.md`、`pulse-commands.md`、各 architecture 文档、`product-shape.md`、`CLAUDE.md`、copilot 指令 |
| 示例与脚本 | `run.sh` 示例、`native.sh` 冒烟用例 |

### 13. run 记录的 schema 变更

`run` 表新增四列（v3 仍是未发布的基线，直接改 `V1__central-store.sql`，不新增迁移文件）：

| 列 | 类型 | 说明 |
|---|---|---|
| `workflow_id` | text | 提交时的 workflow id（文件 stem） |
| `workflow_path` | text | 提交时给出的路径；能相对工作区目录表示时存相对路径 |
| `workflow_revision` | int | 旧字段；当前文件工作流运行不使用它 |
| `workflow_hash` | text | 文件内容的 SHA-256，用于区分"跑的是旧快照还是新内容" |

`plan.conf` 保存执行时的工作流内容、来源、路径和哈希；重试仍会检查当前文件与已记录指纹。项目及用户工作流文件是当前定义的真相源，不再维护独立编辑历史。

### 14. 明确不做

- 不做多格式兼容（不读 `.devpulse.yaml`、不读 TOML）
- 不做任意目录扫描；只发现 `./.devpulse/server.conf` 和 `~/.devpulse/server.conf` 两级
- 不做配置热加载（改配置需重启服务端）
- 不做远程配置中心
- 不做跨文件隐式依赖
- 不把 Jira 配置并入主配置

### 15. 已确认

| # | 决定 |
|---|---|
| 1 | 默认目录 `.workflow/`；同时接受显式路径 |
| 2 | `kind: workflow` 留到阶段 2 |
| 3 | run 记录存 `workflow_id` 与 `workflow_path` |

---

## English

This is the original design proposal. See the [current CLI commands](../devpulse-cli/pulse-commands.md)
and [server configuration](../../devpulse-server/README.md) for the implemented interface.

### 1. Problem

Configuration has no system today: a YAML task file at the workspace root, HOCON in the standalone [Jira CLI](https://github.com/jack20170608/jira-cli), command-line flags only for the server, and an XML logging file on the classpath. Server settings cannot be stored, three formats coexist, and changing the log level needs a rebuild.

### 2. Responsibility boundary

| | workflow file | application configuration |
|---|---|---|
| Written by | the user, for workflows | the user, for this machine |
| Consumed by | the server, as a **payload** | the client itself |
| In git | yes | no |
| Moves with the workspace | yes | no |

A workflow file therefore contains **no** server or machine settings, and the application configuration contains **no** task definitions.

### 3. Files and directories

```text
workspace/
├── .workflow/              # one file per workflow
└── .devpulse/              # runtime state (generated, gitignored)

~/.devpulse/
├── server.conf             # project configuration (HOCON)
└── server.json             # server runtime state
```

Project configuration lives at `./.devpulse/server.conf`; global configuration lives at `~/.devpulse/server.conf`. Startup uses the project file first, then the global file, and `-c <path>` selects one explicit file.

Inputs are `workflows/` and `.devpulse/server.conf`; `.devpulse/server.json` is runtime state.

### 4. Workflow file

The file name is the identifier: `.workflow/build.yaml` has id `build`.

```yaml
name: Build pipeline

tasks:
  - id: compile
    shell: |
      pnpm install
      pnpm build

  - id: test
    needs: [compile]
    shell: pnpm test
```

| Field | Required | Meaning |
|---|---|---|
| `name` | no | display name only; never used for addressing |
| `tasks` | yes | non-empty list; may contain static `include_tasks` directives |
| `roles` | no | top-level static roles loaded from `roles/<name>/` |
| `tasks[].id` | yes | unique in the file, `^[a-z][a-z0-9_-]*$` |
| `vars`, `tasks[].vars` | no | workflow and task-local variables |
| `tasks[].needs` | no | dependency ids |
| `tasks[].tags`, `no_log`, `loop_control` | no | tag selection, hidden output, loop display/index/pause |
| Action field | yes | exactly one of `shell`, `command`, `daemon`, `debug`, `assert`, `fail`, `meta`; see the [language specification](workflow-language.md) |

Validation runs on the server at submission time, before any run record exists: a single YAML document, unknown top-level fields rejected, duplicate ids, dangling `needs` and cycles reported with location, empty files rejected.

One file is one DAG. Static `include_tasks` and top-level `roles` flatten into this DAG at load time; dynamic includes and cross-file dependency edges remain unsupported.

### 5. Composition (phase 2)

Cross-file reuse remains a proposal. Nested workflows are not supported; validation rejects the old proposal's `kind: workflow` and `spec.file`.

### 6. Command surface

| Command | Argument | Behaviour |
|---|---|---|
| `devpulse run start build` | workflow id | submits the workflow by name |
| `devpulse run start .workflow/build.yaml` | path | uses that file |
| `devpulse workflow list` | none | lists available workflows |
| `devpulse workflow validate build` | workflow id | plans without executing |
| `devpulse workflow create build` | workflow id | writes a `.workflow/build.yaml` template |
| `devpulse server start -c ./dev.conf` | config path | starts with that configuration |

Automatic name lookup checks the project's `.workflow/` before the user's `~/.devpulse/workflows/`. Choose `--source project` or `--source user` to restrict lookup, or pass a file path directly.

`.devpulse.yaml` is no longer read, and `run` loses the target concept.

### 7. Application configuration

One HOCON file; every key has a default:

```hocon
devpulse {
  workflows { dir = ".workflow" }

  server {
    host = 127.0.0.1
    port = 18080
  }

  run { directory = "." }

  log { level = info }
}
```

Discovery order is `./.devpulse/server.conf` → `~/.devpulse/server.conf` → built-in defaults. `-c <path>` selects one explicit file and must exist. A discovered missing file means defaults from the classpath resource `config/server-default.conf`;
a malformed file is an error rather than a silent fallback. `server.host` accepts loopback only.

### 8. Precedence

The configuration file is the only configuration input; `-c` selects the file, it does not
override individual fields:

```text
built-in defaults  <  environment  <  configuration file
```

The file path follows `-c` > `./.devpulse/server.conf` > `~/.devpulse/server.conf` > built-in
defaults. All server sub-configurations (Web, Run, Log, Storage, Opencode) are aggregated by
`AppConfig` but remain separate records. `ServerContext` uses
the resolved `AppConfig` directly. The loader records
where each final value came from, and `devpulse doctor` prints it:

```text
Effective configuration
  server.port      18080   (default)
  log.level        debug   (~/.devpulse/server.conf)
  run.directory    .       (default)
```

### 9. Secrets

Prefer environment variables (`DEVPULSE_OPENCODE_PASSWORD`, `JIRA_API_TOKEN`). The configuration file
may be committed, so secrets do not belong in it. To satisfy the requirement that every server setting
can also load from the file, `opencode.password` is accepted in the file or on the command line, but
deployments should restrict file permissions and prefer the environment; `--opencode-password` also
appears in the process list.

### 10. Server API impact

The client selects the workflow source, name, and server-side execution directory:

```text
POST /api/runs
{ "workflow": { "source": "auto", "name": "build" }, "execution": { "directory": "/path/to/workspace" } }
```

The server reads the file once and uses the same content for parsing, validation, planning, hashing, and the run snapshot. The CLI parses files locally for `review` and `--dry-run`.

### 11. Logging

`logback.xml` is gone. `Logging.configure(level)` installs the console appender at startup:

- `devpulse.log.level` controls the `io.github.devpulse` loggers; third-party loggers stay at WARN so a debug session does not drown in Netty/Hikari output
- one format fewer, and no Joran/XML reflection on the startup path

Tests keep `logback-test.xml` on the test classpath only.

### 12. Migration

`WorkflowConfiguration` parses a single workflow; `WorkflowPlan` drops target resolution; `RunCommand` and `ReviewCommand` take `[WORKFLOW]`; `InitCommand` writes `.workflow/<id>.yaml`; `ServerCommand` gains `-c/--config`; `DoctorCommand` gains the effective-configuration section; tests and guides follow.

### 13. Run record schema change

The `run` table records `workflow_id`, `workflow_path`, and `workflow_hash`; the legacy `workflow_revision` field is unused for file-based runs. `plan.conf` records the executed workflow content, source, path, and hash; retry still checks the current file against the recorded fingerprints. Project and user workflow files are authoritative for current definitions, with no separate edit history.

### 14. Out of scope

No legacy formats, no multi-directory layering, no hot reload, no remote configuration service, no implicit cross-file dependencies, and Jira configuration stays separate.

### 15. Settled

| # | Decision |
|---|---|
| 1 | Default directory `.workflow/`, explicit paths also accepted |
| 2 | `kind: workflow` waits for phase 2 |
| 3 | A run record stores `workflow_id` and `workflow_path` |
