# devpulse-server 使用说明 / devpulse-server usage

[中文](#中文) | [English](#english)

## 中文

### 这个模块是什么

本地常驻服务端的实现：一个只绑定回环地址的 HTTP 服务，负责执行任务、写中央数据库并保存运行记录。

它不注册 CLI 命令；`devpulse server run|status|stop` 由统一入口提供。

### 已实现

| 项 | 内容 |
|---|---|
| 端点 | `/api/health`、`/api/doctor`、`/api/workflows`、`/api/runs`、`/api/runs/submissions`、`/api/session/token` |
| 认证 | 默认由启动 token 换 HttpOnly Cookie（浏览器）；`X-Devpulse-Client` 头（CLI）；Host 校验防 DNS rebinding |
| Host 校验 | 只接受 `127.0.0.1:<port>`、`localhost:<port>`、`[::1]:<port>` |
| 端口 | 默认 **18080**；被占用时报错；在 `server.conf` 修改 |
| 状态文件 | `{pid, port, bootId, version, startedAt}`，`devpulse server status` 读取 |
| OpenAPI | `GET /openapi.json`、`GET /openapi.html`；Host 校验通过即可访问 |

### 三栏工作台

默认看板位于 `GET /`，由 `devpulse-workbench/` 导出的 Next.js 静态站点提供（`index.html`、`_next/` 等，位于 `src/main/resources/static/`）；当前页面仍是使用 mock 数据的界面演示，尚未接入 `/api`。旧版看板仍保留在 `/dashboard.html`，上一版静态工作台仍在 `/workbench.html`，两者继续连接真实数据。更新前端后运行 `cd devpulse-workbench && npm run build:server`，再重新构建服务端即可随 JAR 发布。界面设计与交互说明见[三栏工作台与 AI 对话](../docs/design/workbench-ui.md)。

`GET /api/runs/{id}` 的任务详情区分生命周期 `state` 与语言 `outcome`，包含动作、展示名、`failed`、`skipped`、`skipReason`、`attempts` 和 `result.results` 循环项。主动跳过不计为失败或成功，也不进入 Problems；`DEPENDENCY_FAILED` 表示依赖阻断。每个顶层任务只有一个图节点。旧库处理见[存储说明](../devpulse-storage/README.md)。

工作台围绕“工作区 → 工作流 / 会话 → 运行 → 任务”组织：

- **左栏**：工作区列表来自最近运行、OpenCode 会话和浏览器手动添加的目录；`+` 添加目录，`⋯` 移除。当前工作区下列出 AI 会话和工作流；工作流展开后显示最近三次运行，可通过「查看全部」展开完整列表。搜索框（`/`）过滤左栏的工作区、会话、工作流和运行。
- **中间**：运行标题、状态和历史柱，拓扑图、时间线、任务列表三种视图，底部是当前会话。拓扑按依赖分层；三种视图共享任务选择，点击任务更新右栏。运行状态每 2.5 秒刷新。
- **右栏**：当前任务的详情、日志和结果。结果列表从当前任务结果生成：`stdout`、`stderr`、`outputs.json`、`loop-results.json` 或 `error`；文本和 JSON 可预览、可下载。后续结果类型通过 `result.artifacts` 的 `kind`（`json`、`table`、`screenshot`、`text`）进入同一个预览区；当前执行器尚不生成 artifact，所以截图和表格预览会在后端提供产物后出现。
- **会话**：可新建、切换和发送消息；首条消息自动创建 OpenCode 会话。新版暂不提供会话设置、权限审批和停止执行，这些仍在旧版看板中。查看运行不需要先建会话。
- **运行操作**：`运行工作流` 在当前工作区提交选中的工作流，或从所选历史运行的 `workflowPath` 重跑；`查看定义` 只读显示已登记工作流的 YAML。同一工作区已有活动运行时，服务端拒绝新的提交（409）。
- **刷新与范围**：看板最多显示服务端返回的最近 100 次运行；日志单次最多返回末尾 64 KiB。工作区列表和当前选择保存在当前浏览器；展开状态只影响当前页面。看板不支持修改工作流。
- **任务详情面板**：右侧面板的左边界可拖动调整宽度，宽度记在当前浏览器；头部「展开」在默认宽度和加宽之间切换，「关闭」后面板收起，中间运行区铺满，顶栏按钮可重新打开。拖动后 DAG 会自动重新适配宽度。
- **窗口宽度**：桌面宽屏填满窗口；1280 px 以下左右栏收窄，1100 px 以下左右栏改为抽屉，由顶栏的导航／任务详情按钮打开，520 px 以下进一步收紧顶部操作、隐藏运行历史柱和状态计数。窄屏下左栏选择后自动收起，点击任务会自动打开任务详情抽屉。

旧版看板 `/dashboard.html` 仍可用于完整运行历史筛选、关键路径、Problems 过滤、工作区重命名/归档、目录选择器、工作流浏览、系统信息，以及 OpenCode 会话设置、权限审批和停止执行。旧版看板还保留工作区选择弹窗（从服务端用户主目录浏览目录）；这些操作不会更改磁盘目录、工作流或运行历史。

旧版看板还支持：`?view=timeline|tasks` 与 `#<task>` 直接打开运行视图和任务；可折叠侧栏与面板；Follow 日志；工作区 Pinned / Recent 分组与运行日期分组；跨工作区搜索；运行历史筛选；以及只读的环境诊断与 Devpulse 配置。修改配置仍用 `devpulse server config`。

### OpenCode 桥（可选）

新版工作台的底部对话区支持选择、新建会话和发送消息，并显示 OpenCode 的文本回复与错误。会话设置、权限审批和停止执行仍在旧版看板中提供。

旧版看板 `/dashboard.html` 默认打开聊天工作区（`?view=chat`），仅接入 OpenCode。先运行 `opencode serve --hostname 127.0.0.1 --port 4096`。必须先选工作区才能新建聊天。点击目录名或行内「+」开始新对话，首条消息自动创建会话；
Enter 发送，Shift+Enter 换行。点击目录前的箭头收起或展开会话，点击标题继续对话。窄屏用左上角按钮打开侧栏。
直连使用所选工作区目录。**Settings** 可设置标题，桥接模式还可单独指定沙箱目录和通道；
会话始终归属本机工作区，切换模式不影响已有会话。
回复按文本增量显示，可停止执行、审批当前会话的请求，或在 **Events** 查看最近 500 条原始事件。
服务端仅在内存中保留每个会话最近 2000 条事件（含用户输入），重启后看板不再显示这些会话。
它走 `/api/opencode`：`direct` 模式由服务端直接调用 `opencode serve`；`bridge` 模式只读写共享目录，
由 sandbox 内的 Java shim 调用 loopback 上的 opencode。

```bash
DEVPULSE_OPENCODE_MODE=bridge \
DEVPULSE_OPENCODE_BRIDGE_ROOT=/shared/devpulse-bridge \
devpulse server start

devpulse opencode sandbox --root /shared/devpulse-bridge --channel ch-demo
devpulse opencode mode bridge
```

`DEVPULSE_OPENCODE_URL` 和 `DEVPULSE_OPENCODE_PASSWORD` 配置 direct 模式的 opencode 地址与
HTTP Basic 密码。`bridge` 模式要求一个 channel 只有一个 host 和一个 sandbox shim 写；命令可能重放，
并且过期后不再执行。详见 [devpulse-opencode/README.md](../devpulse-opencode/README.md)。

点击或添加工作区会打开 **Workflows**，先列出该目录 `.workflow/` 下的 `.yaml` 文件，
再单独显示个人工作流。点击文件后才校验并显示任务数、依赖图和只读 YAML；无效文件只在自己的
详情中报错，不影响列表。用 **Refresh** 重新读取磁盘，不需要导入文件或同步数据库。
选定一个工作区和通过校验的工作流后，点击 **Run workflow**，服务端会在该工作区运行它，
看板会打开这次运行的详情。同一工作区已有活动运行时，服务端会拒绝新的提交。

默认情况下，浏览器需要启动 token。将 `server.browser-auth = false` 写入配置文件
可关闭随机 token 与浏览器认证，直接访问根 URL。此模式下读取 API 无需凭证；
状态变更请求仍需 `X-Devpulse-Client` 头，作为旧浏览器跨站表单的 CSRF 边界。
仅建议在可信的单用户开发机上使用。服务仍只绑定回环地址，并拒绝
跨源浏览器请求。

`POST /api/runs` 接受 JSON：`execution.directory` 为服务端本机工作区绝对路径，
`workflow` 包含 `source`（`auto`、`project`、`user` 或 `path`）与 `name`；
`path` 来源的 `name` 是绝对路径或相对于工作区的路径。`jobs` 可选，但不能超过
服务端上限；Bash 路径由服务端配置决定，提交方不能覆盖。
工作流在提交时解析并保存内容快照；成功返回 `202`
和 `runId`；同一工作区已有活动运行时返回 `409`。服务端提供 `GET /api/runs`、
`GET /api/runs/{id}` 和 `GET /api/runs/{id}/logs/{task}` 供看板查询。
`POST /api/runs/{id}/cancel` 请求取消运行；重复请求不会重复中断执行线程。

`devpulse run start <工作流> --workspace <工作区>` 提交并默认跟随输出，
`--detach` 只返回运行 ID。中断跟随不会取消运行，请用 `devpulse run cancel <ID>`。
`GET /api/runs/{id}/console?offset=` 按字节偏移读取输出，
`GET /api/runs/{id}/completion` 在运行中返回 `202`；结束后返回 `200`，响应包含 `result`
或 `errorCode` 和 `errorMessage`。取消后可从运行详情读取 `CANCELLED` 状态。
`GET /api/runs/{id}/logs/{task}/stream` 流式读取节点日志，不受看板预览大小限制。
`POST /api/runs/{id}/retry` 接受 `{dryRun, fromScratch, jobs}`（均可省略），
预览返回 `200` 和重跑／复用计划，实际重试返回 `202` 和新的运行 ID。

### 认证为何不用 SSO

参考实现 host-helper 面向多用户部署，需要 zora-sso；devpulse 首版只有"本机同一用户"，因此不引入账号、角色与 SSO。浏览器使用每次启动生成的 token 换取 HttpOnly 会话 Cookie；CLI 使用 `X-Devpulse-Client` 头。Token 只打印在服务端日志里，重启即失效。

### 运行

```bash
devpulse server start        # 后台启动，就绪后返回（默认 18080）
devpulse server start -c ./server.conf # 使用显式配置启动
devpulse server run          # 前台运行（调试用）
devpulse server run -c ./server.conf   # 前台运行并使用显式配置
devpulse server status       # 是否在运行、端口、版本
devpulse server stop         # 安全停止；有活动运行或长驻进程时拒绝
devpulse server doctor       # 检查 Bash、工具和存储
devpulse server config show --all # 查看生效配置和默认值
devpulse server config validate  # 校验下次启动的配置
devpulse server config set server.port 18081 # 设置下次启动的端口
```

### 配置分层与优先级

服务端配置统一由 `AppConfig` 聚合，每个子系统有独立记录：

```text
AppConfig
├── WebConfig        host, port
├── RunConfig        directory, bash, max-jobs
├── LogConfig        level
├── StorageConfig    database, runs
└── OpencodeConfig   mode, url, password, bridge-root
```

优先级固定为：

```text
配置文件 > 环境变量 > 程序默认值
```

`server start` / `server run` / `ServerMain` 只接受一个配置参数：

```text
-c, --config <path>
```

所有其余设置都在 `server.conf` 中管理，不再通过进程参数传入。

没有 `-c` 时按以下顺序发现配置：

```text
当前目录 .devpulse/server.conf
  -> ~/.devpulse/server.conf
  -> 全部使用程序默认值
```

指定 `-c ./server.conf` 时只使用该文件；文件不存在会报错，不回退。最后的 fallback 是
classpath 中的 `config/server-default.conf`，它只提供默认值，不参与文件选择。配置键：

```hocon
devpulse {
  server { host = 127.0.0.1, port = 18080, browser-auth = true }
  run { directory = ".", bash = auto, max-jobs = 4 }
  log { level = info }
  storage { database = "/absolute/server-data", runs = "/absolute/runs" }
  opencode {
    mode = direct
    url = "http://127.0.0.1:4096"
    bridge-root = "/absolute/opencode-bridge"
  }
}
```

对应环境变量：

```text
DEVPULSE_SERVER_HOST / DEVPULSE_SERVER_PORT / DEVPULSE_SERVER_BROWSER_AUTH
DEVPULSE_RUN_DIRECTORY / DEVPULSE_RUN_BASH / DEVPULSE_RUN_MAX_JOBS
DEVPULSE_LOG_LEVEL
DEVPULSE_STORAGE_DATABASE / DEVPULSE_STORAGE_RUNS
DEVPULSE_OPENCODE_MODE / DEVPULSE_OPENCODE_URL /
DEVPULSE_OPENCODE_PASSWORD / DEVPULSE_OPENCODE_BRIDGE_ROOT
```

`opencode.password` 可以来自配置文件；生产环境优先使用
`DEVPULSE_OPENCODE_PASSWORD`，并限制配置文件权限。

`server config show` 会显示目标文件的值；`show --all` 显示最终生效值、默认值和来源
（配置文件、`environment (...)` 或 `default`）。`server config set/unset` 只修改目标文件，
不改变已经运行的服务。
服务启动时也会打印格式化后的生效配置和来源；`opencode.password` 只显示是否已设置，不会打印密钥。

`bash scripts/smoke-server.sh` 运行进程级 smoke：启动子 JVM、检查 health、通过 API
停止并验证退出码和状态文件清理；它不属于默认 JUnit 测试。

`server doctor --format json` 输出机器可读的诊断结果。
`server config` 默认管理当前目录的 `.devpulse/server.conf`；可以用位置参数指定目标文件，
或使用 `-g` 管理 `~/.devpulse/server.conf`。它只修改 HOCON 文件，不影响已运行的服务：

```bash
devpulse server config show --all
devpulse server config set server.port 18080
devpulse server config unset server.port
devpulse server config set server.port 18080 ./server.conf
devpulse server config -g set server.port 18080
```

可设置 `server.host`、`server.port`、`server.browser-auth`、`run.directory`、`run.bash`、`run.max-jobs`、
`log.level`、`storage.database` 和 `storage.runs`。`run.directory` 用于服务端诊断；
`run.bash` 为 `auto` 或服务端绝对路径，`run.max-jobs` 限制单次运行的并发；
未指定 `jobs` 时使用 `4` 和上限中的较小值。存储路径必须为绝对路径。`storage.database`
是 H2 数据库的基础路径，H2 会追加 `.mv.db`；默认基础路径是
`~/.devpulse/server-data`。`storage.runs` 默认为 `~/.devpulse/runs`，
包含运行快照、锁和节点日志。改变路径前请停止运行及长驻进程；改变路径不会迁移数据；
变更不会影响已经运行的服务，重启后生效。`show` 展示目标文件配置，`show --all` 展示
最终生效值。

升级前请先停止所有旧版运行及其长驻进程。新的数据库和运行目录不会读取或迁移旧数据，
旧文件不会被删除。

开发时可在 IDE 中使用测试类路径运行
`devpulse-server/src/test/java/io/github/devpulse/server/ServerMainLocal.java`。它复用
`ServerMain` 的配置和前台生命周期。它现在只转发 `-c`，不会再注入额外参数；需要无凭证读取时，
在配置文件中设置 `server.browser-auth = false`（状态变更仍需客户端头）。它使用正常的服务端状态文件
和数据库，启动前请确认没有其他实例运行。

### 原生镜像

服务端依赖 MuServer（Netty）。原生镜像已在 GraalVM CE 25.0.2 下验证过一次，但 **native 已推迟且不作为 server 的目标**（`native.sh` 保留，不在发布路径）：

| 检查 | 结果 |
|---|---|
| `bash native.sh --verify` | 11 项冒烟全过（含 MuServer 类链接进镜像） |
| 原生 `server run` | 启动、写状态文件、`/api/health` 200、缺凭证 401、`/api/doctor` 正常、`server stop` 退出 |

实现约定：

1. HTTP JSON 用 Jackson 3：资源是 MuServer JAX-RS 的 record DTO，`JacksonJsonProvider` 同时负责读写。
2. 状态文件是固定小对象，字段逐个读写。
3. 若恢复 native，需要重新录制反射元数据；新增 record 也必须在录制路径里覆盖。

## English

### What this module is

The implementation of the local daemon: an HTTP server bound to loopback that executes tasks, owns the central database and broadcasts events.

It registers no CLI command; `devpulse server run|status|stop` come from the unified entry point.

### Implemented (first slice of phase 3)

`GET /api/health` and `GET /api/doctor`. There are no accounts: a browser exchanges the per-boot token from the server log for an HttpOnly `devpulse_session` cookie, while the CLI sends `X-Devpulse-Client`. The server binds port 18080 by default, validates the `Host` header against the loopback names and port, and records pid, port, boot id, version and start time in `~/.devpulse/server.json`, which `devpulse server status` reads.

### Three-pane workbench

The default dashboard is served at `GET /` from the Next.js static export in `devpulse-workbench/` (`index.html`, `_next/`, and related files under `src/main/resources/static/`). It is still a UI preview with mock data and is not connected to `/api` yet. The previous dashboard remains available at `/dashboard.html`; the earlier static workbench remains at `/workbench.html`; both still use real data. After frontend changes, run `cd devpulse-workbench && npm run build:server` and rebuild the server to ship the new assets in the JAR. See the [three-pane workbench and AI chat proposal](../docs/design/workbench-ui.md) for the design and interaction notes.

Task details in `GET /api/runs/{id}` distinguish lifecycle `state` from language `outcome` and include action, display name, `failed`, `skipped`, `skipReason`, `attempts`, and loop items in `result.results`. Intentional skips count as neither successes nor failures and are excluded from Problems. `DEPENDENCY_FAILED` indicates blocking. Each top-level task has one graph node. See [storage instructions](../devpulse-storage/README.md) for older databases.

The workbench is organized as workspace → workflows/chats → runs → tasks:

- **Left**: workspaces come from recent runs, OpenCode sessions, and directories added in this browser. Use `+` to add a directory and `⋯` to remove one. The selected workspace lists AI sessions and workflows; a workflow expands to its three latest runs, with "View all" for the full list. Search (`/`) filters workspaces, sessions, workflows, and runs in the left pane.
- **Center**: the run title, status, and history bars; graph, timeline, and task table views; and the conversation below. The graph is layered by dependencies; all three views share task selection, and clicking a task updates the right panel. Run status refreshes every 2.5 seconds.
- **Right**: task details, logs, and results. The result list is built from the current task result: `stdout`, `stderr`, `outputs.json`, `loop-results.json`, or `error`. Text and JSON can be previewed and downloaded. Future result kinds enter the same preview area through `result.artifacts` and its `kind` (`json`, `table`, `screenshot`, `text`). The executor does not yet emit artifacts, so screenshot and table previews will appear only after the backend supplies them.
- **Chat**: create, switch, and send messages; the first message creates an OpenCode session. Session settings, permission approvals, and stopping execution remain in the previous dashboard. Inspecting runs does not require a session.
- **Run actions**: "Run workflow" submits the selected workflow in the current workspace, or reruns the selected historical run from its `workflowPath`. "View definition" shows registered workflow YAML read-only. The server rejects a new submission while the workspace has an active run (409).
- **Refresh and scope**: the dashboard shows at most the latest 100 runs returned by the server; each log response contains at most the last 64 KiB. The workspace list and current selection stay in this browser; expanded state is per page. The dashboard cannot edit workflows.
- **Task detail pane**: drag its left boundary to change its width; the width is remembered in this browser. The header expand button toggles between the default and a wider pane, and close collapses it so the center fills the window; the top-bar button reopens it. The DAG refits after a resize.
- **Window width**: the dashboard fills wide desktop windows. Below 1280 px the side panes narrow, and below 1100 px they become drawers opened from the navigation and task-detail buttons in the top bar. Below 520 px the top actions tighten, and the run history bars and status counts are hidden. On narrow screens, choosing a workspace closes the navigation, and clicking a task opens the task-detail drawer.

The previous dashboard at `/dashboard.html` still provides full run-history filters, critical path, Problems filtering, workspace rename/archive, the directory picker, workflow browsing, system information, and OpenCode session settings, permission approvals, and stop execution. It also keeps the workspace picker (browsing from the server user's home directory); these actions do not change directories, workflows, or run history.

The previous dashboard also supports `?view=timeline|tasks` and `#<task>` deep links, collapsible sidebars and panels, Follow logs, Pinned/Recent workspace grouping, date-grouped run history, cross-workspace search, run-history filters, and read-only environment diagnostics and Devpulse configuration. Use `devpulse server config` to change settings.

### Configuration hierarchy and precedence

All server settings are aggregated by `AppConfig`, with one record per subsystem:

```text
AppConfig
├── WebConfig        host, port
├── RunConfig        directory, bash, max-jobs
├── LogConfig        level
├── StorageConfig    database, runs
└── OpencodeConfig   mode, url, password, bridge-root
```

Precedence is fixed: **configuration file > environment > built-in default**.

`server start`, `server run`, and `ServerMain` accept the same options:

```text
-c, --config <path>
```

All other settings live in `server.conf`; no other process arguments are accepted. The final
fallback is the classpath resource `config/server-default.conf`, which supplies defaults only.
Without `-c`, the server discovers `./.devpulse/server.conf`, then
`~/.devpulse/server.conf`, then built-in defaults. An explicit `-c` file is used exclusively and
must exist. The corresponding environment variables are `DEVPULSE_SERVER_HOST`,
`DEVPULSE_SERVER_PORT`, `DEVPULSE_RUN_DIRECTORY`, `DEVPULSE_RUN_BASH`, `DEVPULSE_RUN_MAX_JOBS`,
`DEVPULSE_LOG_LEVEL`, `DEVPULSE_STORAGE_DATABASE`, `DEVPULSE_STORAGE_RUNS`,
`DEVPULSE_OPENCODE_MODE`, `DEVPULSE_OPENCODE_URL`, `DEVPULSE_OPENCODE_PASSWORD`, and
`DEVPULSE_OPENCODE_BRIDGE_ROOT`.

`opencode.password` can come from the file, but that form is less private: restrict the file
permissions and prefer `DEVPULSE_OPENCODE_PASSWORD`. `server config show --all` reports the final
values and their sources.

### OpenCode bridge (optional)

The new workbench's bottom chat area supports choosing and creating sessions and sending messages, and displays OpenCode text replies and errors. Session settings, permission approvals, and stop execution remain in the previous dashboard.

The previous dashboard at `/dashboard.html` opens the chat workspace by default (`?view=chat`). It supports OpenCode only. Start `opencode serve --hostname 127.0.0.1 --port 4096` first. Select a workspace before starting
a chat. Click a directory name or its “+” to start a conversation. The first message creates the
session. Enter sends and Shift+Enter inserts a newline. Toggle the arrow to collapse or expand
chats and click a title to resume. On narrow screens the top-left button opens the sidebar.
Direct mode uses the selected workspace directory. **Settings** sets the title and, in bridge mode,
a separate sandbox directory and channel. Chats remain under the host workspace; switching modes
does not change existing chats. Replies appear incrementally. Stop execution, approve requests
for the current chat or inspect the last 500 raw events under **Events**. The server keeps only the
last 2,000 events per chat (including prompts) in memory; chats disappear from the dashboard on restart.
Chat uses `/api/opencode`. In `direct` mode the server calls `opencode serve`; in
`bridge` mode it only reads and writes a shared directory, and a Java shim inside the sandbox
calls the loopback opencode server.

```bash
DEVPULSE_OPENCODE_MODE=bridge \
DEVPULSE_OPENCODE_BRIDGE_ROOT=/shared/devpulse-bridge \
devpulse server start

devpulse opencode sandbox --root /shared/devpulse-bridge --channel ch-demo
devpulse opencode mode bridge
```

`DEVPULSE_OPENCODE_URL` and `DEVPULSE_OPENCODE_PASSWORD` configure the direct-mode opencode address
and HTTP Basic password. In bridge mode one host and one sandbox shim own a channel; commands may
replay and are not dispatched after they expire. See [devpulse-opencode/README.md](../devpulse-opencode/README.md).

Selecting or adding a workspace opens **Workflows**. The page lists `.yaml` files from
its `.workflow/` directory first and personal workflows separately. Selecting a file
validates it and shows its task count, dependency graph, and read-only YAML. An invalid
file reports its error in its own details without affecting the list. Use **Refresh**
to reread files from disk; no import or database sync is needed.
After selecting a workspace and a valid workflow, click **Run workflow**. The server
runs it in that workspace, and the dashboard opens the new run. The server rejects
submissions when the workspace already has an active run.

By default, browsers need the per-boot token. Set `server.browser-auth = false` in the
configuration file to disable the random token and browser authentication, so the dashboard is
available at the root URL. Reads then need no credentials; state-changing requests still need
`X-Devpulse-Client`; use it only on a trusted single-user development machine. The server remains
loopback-only and rejects cross-origin browser requests.

`POST /api/runs` accepts `execution.directory`, an absolute workspace path on the server,
and `workflow` with `source` (`auto`, `project`, `user`, or `path`) and `name`.
For `path`, `name` is an absolute path or a path relative to the workspace. `jobs` is optional
and capped by the server; clients cannot override the server's chosen Bash path.
The workflow is resolved and snapshotted at submission. It returns
`202` and a `runId`, or `409` when the workspace already has an active run. The dashboard
reads `GET /api/runs`, `GET /api/runs/{id}`, and `GET /api/runs/{id}/logs/{task}`.
`POST /api/runs/{id}/cancel` requests cancellation; repeated requests do not interrupt the
execution thread again.

`devpulse run start <workflow> --workspace <workspace>` submits and follows output by default;
`--detach` returns the run ID. Interrupting the follow does not cancel the run; use
`devpulse run cancel <ID>`. `GET /api/runs/{id}/console?offset=` reads output by byte
offset, and `GET /api/runs/{id}/completion` returns `202` while running or `200` once finished,
with either `result` or `errorCode` and `errorMessage`. After cancellation, the run detail reports
`CANCELLED`.
`GET /api/runs/{id}/logs/{task}/stream` streams task logs without the dashboard preview limit.
`POST /api/runs/{id}/retry` accepts optional `{dryRun, fromScratch, jobs}` fields; preview
returns `200` with the rerun/reuse plan and execution returns `202` with a new run ID.

The reference project authenticates with zora-sso because it serves multiple users; this version serves one local user, so a loopback bind plus those two checks is the boundary.

### Running locally

`devpulse server config show --all` prints effective settings and sources;
`devpulse server config validate` validates the target file; and
`devpulse server config set server.port 18081` changes the next-start port.
`devpulse server doctor` checks Bash, tools, and storage; use `--format json` for machine-readable diagnostics. `devpulse server stop` refuses
while runs or recorded live daemons remain active.
`server config` manages `./.devpulse/server.conf` by default; pass a target path or `-g` for
`~/.devpulse/server.conf`. Use `show --all` for effective defaults, `set`/`unset` to edit only the
target file. `-c <path>` on `server start/run` selects one explicit startup file.
At startup, the server also prints the formatted effective configuration and its sources;
`opencode.password` is shown only as set or unset and is never printed.
Supported settings are `server.host`, `server.port`, `server.browser-auth`, `run.directory`, `run.bash`, `run.max-jobs`,
`log.level`, `storage.database`, and `storage.runs`. `run.directory` is used for diagnostics.
`run.bash` is `auto` or an absolute path on the server. `run.max-jobs` caps per-run parallelism;
if `jobs` is omitted, the lower of `4` and that ceiling is used. Storage paths must be absolute.
`storage.database`
is the H2 base path, to which H2 appends `.mv.db`; it defaults to
`~/.devpulse/server-data`. `storage.runs` defaults to `~/.devpulse/runs` and holds
run snapshots, locks, and task logs. Stop runs and daemons before changing paths;
changing paths does not migrate data.
Changes affect the server on restart. Temporary startup overrides show separately
and are not written back to the file.

Before upgrading, stop all old-version runs and their daemons. The new database and run
directory do not read or migrate old data; old files are not deleted.

For development, run
`devpulse-server/src/test/java/io/github/devpulse/server/ServerMainLocal.java` in the IDE
with the test classpath. It uses `ServerMain`'s configuration and foreground lifecycle and now
only forwards `-c`. Set `server.browser-auth = false` in the configuration file when reads should
need no credentials; state-changing requests still require `X-Devpulse-Client`. It uses the normal
server state file and database, so ensure no other instance is running.

### Native image

The server uses MuServer (Netty). The native image was verified once under GraalVM CE 25.0.2, but it is deferred and is not a server goal (`native.sh` stays off the release path).

Implementation notes: HTTP JSON uses Jackson 3 — resources are MuServer JAX-RS record DTOs, with `JacksonJsonProvider` reading and writing. The state file is a tiny fixed object written field by field. Resuming native would require re-recording the reflection metadata, including for new records.
