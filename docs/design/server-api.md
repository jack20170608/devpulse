# 服务端接口设计（阶段 3 评审稿）/ Server API design (phase 3 review)

**状态 / Status**：部分实现（workflow 注册表已落地，运行提交与事件流未实现）/ Partially implemented (workflow registry exists; run submission and events do not)

[工作区首页](../../readme.MD) | [中文](#中文) | [English](#english)

产品形态见 [product-shape.md](product-shape.md)；存储模型见 [client-server-model.md](client-server-model.md)；写法规范与现状差距见 [rest-api-style.md](rest-api-style.md)。

## 中文

### 1. 进程模型

```text
devpulse server run      前台运行，日志输出到终端
devpulse server start    后台启动：spawn 自身 `server run`，等待就绪
devpulse server status   读锁文件并做一次健康检查
devpulse server stop     请求优雅停止，超时后退出
```

单实例，每个用户一份：

| 项 | 内容 |
|---|---|
| 锁文件 | `~/.devpulse/server.json`，含 `pid`、`port`、`bootId`、`version`、`startedAt` |
| 端口 | 绑定 `127.0.0.1:0`，由系统分配，写回锁文件（避免端口冲突） |
| 数据 | 中央库 `~/.devpulse/server.mv.db`（v3 单库） |
| 大文件 | 仍留在工作区的 `.devpulse/runs/<id>/`，服务端只写路径 |

陈旧锁的处理：`status` 发现 pid 不存在或健康检查失败，视为未运行并清理锁文件。

### 2. 传输与认证

| 项 | 决定 |
|---|---|
| 协议 | loopback HTTP/1.1 + JSON；事件用 SSE |
| 绑定 | 仅 `127.0.0.1` |
| 认证 | 默认浏览器用启动 token 换取 HttpOnly Cookie；CLI 用 `X-Devpulse-Client` 头；无账号 |
| 防 DNS rebinding | 校验 `Host` 头必须是 `127.0.0.1:<port>` 或 `localhost:<port>` |
| 版本握手 | 请求头 `X-Devpulse-Version`；0.x 阶段要求完全一致，否则 409 |

浏览器首次访问日志里的 `/?token=…`（每次启动重新生成）会得到 `devpulse_session` HttpOnly、SameSite=Strict 的 Cookie，并重定向到去掉 query 的同一路径；CLI 继续用 `X-Devpulse-Client` 头。Token 不落盘，服务端重启后旧 Cookie 失效。

`devpulse server start --no-browser-auth` 可显式关闭随机 token 与 HTTP 认证。该模式下本机进程可无凭证访问全部 API；仅用于可信的单用户开发机。服务仍只绑定回环地址、校验 `Host`，并拒绝带非同源 `Origin` 或跨站 Fetch Metadata 的浏览器请求。

本机工具可以用 `GET /api/session/token` 自动取 token：它要求 `X-Devpulse-Client` 头且对端是回环地址，响应 `Cache-Control: no-store`。这不是新的认证方式——同机其他用户/进程仍可能拿到 token，只是把“从日志复制”变成可脚本化。

不做：远程访问、TLS、多用户权限。首版只有"本机同一用户"。

### 3. 端点

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/api/health` | `{version, bootId, uptimeMs, database}` |
| GET | `/api/doctor` | 环境报告（等价于 CLI `doctor --format json`） |
| GET | `/api/session/token` | 默认认证模式下，本机客户端取当前 boot token；必须带 `X-Devpulse-Client`，仅回环对端 |
| GET | `/api/workspaces` | 已登记工作区列表 |
| POST | `/api/runs` | 提交运行，返回 `202` 与 `{runId, state}` |
| GET | `/api/runs?workspace=&state=&limit=&offset=` | 分页列表（复用 `RunQueries`） |
| GET | `/api/runs/{id}` | 单次运行详情（等价于 `status --run --format json`） |
| GET | `/api/runs/{id}/events?after=<seq>` | SSE 事件流 |
| GET | `/api/runs/{id}/logs/{task}?offset=&limit=` | 任务日志片段 |
| POST | `/api/runs/{id}/cancel` | 取消运行，幂等，返回 `202` |
| POST | `/api/plan` | 静态计划（等价于 `review` / `--dry-run`） |
| POST | `/api/daemons/{instanceId}/stop` | 停止长驻进程 |
| GET | `/api/workflows?workspace=` | workflow 列表 |
| GET | `/api/workflows/{id}?workspace=&revision=` | 当前版本或指定 revision 的内容 |
| GET | `/api/workflows/{id}/revisions/{revision}?workspace=` | 指定 revision 的内容 |
| PUT | `/api/workflows/{id}` | 推送新 revision；`If-Match` 更新、`If-None-Match: *` 创建，缺失 428 |
| GET | `/api/workflows/{id}/revisions?workspace=&limit=` | revision 历史（新到旧） |

OpenAPI 契约由 MuServer 从 JAX-RS 注解生成，公开在：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/openapi.json` | OpenAPI 3.0 文档；包含 paths、参数与两种安全方案 |
| GET | `/openapi.html` | 浏览器查看/试用；同样只做 Host 校验，不走 token/Cookie |

生成结果目前是**基础契约**：path、方法、query/path/header 参数、描述和安全方案已经可用；record DTO 的 schema 仍是通用 object，412/428 等错误响应与 `ETag` 响应头尚未显式建模。后续如果生成质量不够，会转成手写 spec + contract test。

实现上使用 MuServer 自带的 JAX-RS（`RestHandlerBuilder`）与 Jackson 3：资源用 `jakarta.ws.rs` 注解声明路径与动词，请求/响应体是 record DTO。单资源 `GET` 返回 `ETag`（内容 SHA-256）；`PUT` 使用 HTTP 原生乐观锁：`If-Match` 更新、`If-None-Match: *` 创建，前置条件失败返回 `412 PRECONDITION_FAILED` 并附带当前 `ETag/currentRevision/currentHash`，缺失前置条件返回 `428 PRECONDITION_REQUIRED`。

workflow 注册表：服务端是 workflow 内容的真相源，工作区里的 `.workflow/<id>.yaml` 是数字孪生。`PUT`
请求体为 `{"workspace": "...", "content": "<YAML 原文>", "name": "..."}`；每次推送写入一条不可变 revision
并前移 head。更新必须带 `If-Match: "<ETag>"`，创建必须带 `If-None-Match: *`；两者都不带返回
`428 PRECONDITION_REQUIRED`，条件不满足返回 `412 PRECONDITION_FAILED`（附 `currentRevision` 与
`currentHash`）。服务端在事务内用 revision 做最终校验，避免检查与写入之间的竞态。

请求示例：

```json
POST /api/runs
{
  "directory": "/home/me/workspace",
  "target": "dev",
  "jobs": 4,
  "dryRun": false
}
```

`/api/plan` 返回与运行相同的计划结构，但不创建运行记录、不执行任务。

### 4. 错误模型

错误体统一为：

```json
{"error": {"code": "CONFIG_GRAPH", "message": "cycle: build -> test -> build"}}
```

`code` 直接复用 CLI 的分类（`ExitCodes` 的语义名，不重新发明）：

| code | HTTP | 典型原因 |
|---|---|---|
| `USAGE` | 400 | 参数不可用 |
| `CONFIG_INVALID` | 422 | 配置读不了或整体校验失败 |
| `CONFIG_GRAPH` | 422 | 依赖图成环或字段非法 |
| `TARGET_INVALID` | 404 | 目标不存在 |
| `AUTH_REQUIRED` | 401 | 缺少 token / Cookie / 客户端头 |
| `AUTH_INVALID` | 403 | 启动 token 不正确 |
| `ENVIRONMENT` | 409 | 缺 Bash 等外部能力 |
| `RETRY_REFUSED` | 409 | 状态不允许该操作 |
| `VERSION_MISMATCH` | 409 | 客户端与服务端版本不一致 |
| `TASK_FAILED` / `DAEMON_*` | — | 不作为 HTTP 错误返回，它们是运行结果 |
| `PRECONDITION_FAILED` | 412 | `If-Match` 不匹配，或 `If-None-Match: *` 时资源已存在 |
| `PRECONDITION_REQUIRED` | 428 | 推送缺少 `If-Match` / `If-None-Match` |
| `INFRASTRUCTURE` | 500 | 存储或文件写入失败 |
| `INTERRUPTED` | 503 | 服务端正在关闭 |

**运行失败不是请求失败**：提交成功后返回 `202`，任务失败的结论体现在运行状态与 SSE 结束事件里。这一点与 CLI 退出码的语义一致。

### 5. 事件流

SSE，`id` 即持久化序号：

```text
id: 17
event: task.finished
data: {"runId":"r1","task":"build","state":"SUCCESS","exitCode":0,"at":"2026-11-26T14:00:00Z"}
```

| 事件 | 时机 |
|---|---|
| `run.queued` | 已接受，尚未开始 |
| `run.started` | 开始执行 |
| `task.started` | 任务开始 |
| `task.finished` | 任务结束（含失败、跳过、取消） |
| `run.finished` | 运行结束，含最终状态与计数 |

约定：

1. **事件必须持久化**。`run_event` 在 v3 已建表但未接线，阶段 3 接线；否则客户端断线重连无法续读。
2. `GET events?after=17` 与 `Last-Event-ID: 17` 等价，先补发历史再转实时。
3. 事件只描述状态变化，**不承载日志正文**；日志走 `/logs`。

### 6. 并发与生命周期

| 问题 | v1 决定 |
|---|---|
| 同一工作区并发运行 | 允许，但同一工作区同一时间只保留一个"活动运行"，第二个返回 409 |
| 不同工作区并发 | 允许（服务端内部仍受 `jobs` 限制） |
| 客户端断开 | 运行继续；事件照常写入 |
| 服务端重启 | 运行中的记录标记为 `INTERRUPTED`，不自动续跑 |
| 长驻进程 | 服务端重启后不自动停止，仍由用户 `stop` |

### 7. 客户端如何用

```text
devpulse run dev
  → 带 `X-Devpulse-Client` 头（浏览器则带会话 Cookie）
  → POST /api/runs
  → GET /api/runs/{id}/events 跟随
  → 断线：带 Last-Event-ID 重连
  → run.finished：映射为 CLI 退出码（SUCCESS → 0；失败 → 30 等）
```

`review` 与 `--dry-run` 走 `POST /api/plan`；`status` 走 `GET /api/runs`；`doctor` 先本地诊断再 `GET /api/doctor`。

### 8. Web UI（首版只读）

服务端同时提供本地 Web 界面，与 CLI 共用同一份 HTTP API：

| 页面 | 内容 |
|---|---|
| 运行列表 | 按工作区/状态过滤，分页 |
| 运行详情 | 任务表、状态、耗时、退出码 |
| 日志 | 任务日志尾读（`/api/runs/{id}/logs/{task}`） |
| 环境 | `doctor` 报告 |

首版**不包含**触发运行、取消运行、编辑配置；这些交互等到 API 的提交语义稳定后再做。

### 9. v1 明确不做

远程访问与 TLS、多用户与权限、SSE 推送日志正文、运行期插件热加载、运行队列与优先级。

## English

Style rules and current gaps are in [rest-api-style.md](rest-api-style.md).

### 1. Process model

`devpulse server run` stays in the foreground; `start` spawns that child and waits for readiness; `status` reads the lock file and probes health; `stop` asks for a graceful shutdown. There is one instance per user, described by `~/.devpulse/server.json` (pid, port, bootId, version, startedAt). The server binds `127.0.0.1:0` and records the assigned port, so a second install never fights over a fixed port. The central database lives at `~/.devpulse/server.mv.db`; run directories stay inside each workspace.

A stale lock is a lock whose pid is gone or whose health probe fails; `status` reports it as not running and clears it.

### 2. Transport and authentication

Loopback HTTP/1.1 with JSON and SSE, bound to `127.0.0.1` only, on port 12580 by default; a busy port is an error rather than a silent fallback. There are no accounts: by default, a browser authenticates with the per-boot token printed in the server log, which sets an HttpOnly, SameSite=Strict `devpulse_session` cookie and redirects to the same path without the query; the CLI keeps using `X-Devpulse-Client`. The token is regenerated on every start and never persisted, so an old cookie stops working after a restart. `devpulse server start --no-browser-auth` explicitly disables the token and all HTTP credential checks; local processes can then call every API without credentials. Use this only on a trusted single-user development machine. Loopback binding and Host validation remain enabled, and cross-origin browser requests are rejected. `X-Devpulse-Version` must match exactly while the product is 0.x. Remote access, TLS and multi-user permissions are out of scope.

### 3. Endpoints

Health, doctor, workspaces, submit a run, list runs, run detail, events, task logs, cancel, plan, stopping a daemon, and the workflow registry. Submission returns `202` with the run id; the plan endpoint shares the run payload but creates no record and executes nothing.

The implementation uses MuServer's built-in JAX-RS (`RestHandlerBuilder`) with Jackson 3: resources declare paths and verbs with `jakarta.ws.rs` annotations, and request/response bodies are record DTOs. Single-resource `GET` returns an `ETag` (the content SHA-256). `PUT` uses HTTP-native optimistic locking: `If-Match` for an update and `If-None-Match: *` for creation. A failed precondition answers `412 PRECONDITION_FAILED` with the current `ETag/currentRevision/currentHash`; a missing one answers `428 PRECONDITION_REQUIRED`.

The workflow registry is implemented: `GET /api/workflows`, `GET /api/workflows/{id}` (optionally `revision=`), `GET /api/workflows/{id}/revisions/{revision}`, `PUT /api/workflows/{id}`, and `GET /api/workflows/{id}/revisions`. The server is the source of truth; a workspace's `.workflow/<id>.yaml` is its twin. A push writes an immutable revision and moves the head. Updates send `If-Match`; creation sends `If-None-Match: *`. A missing precondition returns `428 PRECONDITION_REQUIRED`, a failed one `412 PRECONDITION_FAILED` with `currentRevision` and `currentHash`. The store checks the revision inside the transaction, so the read and the write cannot race.

### 4. Errors

Every failure carries `{"error": {"code, message"}}`. The code reuses the CLI's failure classes — `USAGE`, `CONFIG_INVALID`, `CONFIG_GRAPH`, `TARGET_INVALID`, `ENVIRONMENT`, `RETRY_REFUSED`, `INFRASTRUCTURE`, `INTERRUPTED` — plus `VERSION_MISMATCH`, `PRECONDITION_FAILED` and `PRECONDITION_REQUIRED`. A failed task is not an HTTP error: the request succeeded, and the outcome appears in the run state and the closing event.

### 5. Events

SSE frames carry the persistent sequence as `id` and a type in `event`: `run.queued`, `run.started`, `task.started`, `task.finished`, `run.finished`. Events must be persisted in `run_event` (created in v3, not yet wired); otherwise a reconnecting client cannot replay what it missed. `?after=<seq>` and `Last-Event-ID` are equivalent: replay first, then continue live. Events describe state changes only; log bodies travel through the logs endpoint.

### 6. Concurrency and lifecycle

Different workspaces run concurrently; one workspace keeps a single active run, and a second submission answers 409. A disconnected client never stops a run. On restart, in-flight runs become `INTERRUPTED` and are not resumed automatically, and daemons are not stopped.

### 7. Client behaviour

`run` submits, follows the event stream, reconnects with the last event id, and maps the final state to the existing exit codes. `review` and `--dry-run` use the plan endpoint; `status` lists runs; `doctor` runs local diagnostics first and then fetches the server report.

### 8. Out of scope for v1

Remote access and TLS, multi-user permissions, log bodies over SSE, a web UI, runtime plugin loading, run queues and priorities.
