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
| 端口 | 默认 **12580**；被占用时报错并提示 `--port` |
| 状态文件 | `{pid, port, bootId, version, startedAt}`，`devpulse server status` 读取 |
| OpenAPI | `GET /openapi.json`、`GET /openapi.html`；Host 校验通过即可访问 |

### 运行看板（开发中）

通过启动时打印的 token URL 打开本地看板，可查看服务端提交的最近 100 次运行、
任务状态和日志尾部；页面每两秒刷新。看板是只读的，不提供启动或停止按钮。
日志单次最多返回末尾 64 KiB。

运行历史按工作区分组。选择一次运行后，可在时间线中查看已记录的开始与结束时间，
或切换到任务列表查看尚未启动的任务。选择任务可查看依赖、退出信息和输出；
启用“Follow”时，日志更新后自动滚动到底部。

工作台还提供工作流与环境页面：在工作流页面输入工作区路径，可浏览项目和用户工作流
源文件；环境页面展示服务端信息与工具盘点。工作流和环境数据可手动刷新，
所有页面均为只读，不支持从页面提交任务或修改工作流。

默认情况下，浏览器需要启动 token。使用 `devpulse server start --no-browser-auth`
可关闭随机 token 与浏览器认证，直接访问根 URL。此选项下读取 API 无需凭证；
状态变更请求仍需 `X-Devpulse-Client` 头，作为旧浏览器跨站表单的 CSRF 边界。
仅建议在可信的单用户开发机上使用。服务仍只绑定回环地址，并拒绝
跨源浏览器请求。

`POST /api/runs` 接受 JSON：`execution.directory` 为服务端本机工作区绝对路径，
`workflow` 包含 `source`（`auto`、`project`、`user` 或 `path`）与 `name`；
`path` 来源的 `name` 是绝对路径或相对于工作区的路径。`jobs` 和 `bash` 可选。
工作流在提交时解析并保存内容快照；成功返回 `202`
和 `runId`；同一工作区已有活动运行时返回 `409`。服务端提供 `GET /api/runs`、
`GET /api/runs/{id}` 和 `GET /api/runs/{id}/logs/{task}` 供看板查询。
`POST /api/runs/{id}/cancel` 请求取消运行；重复请求不会重复中断执行线程。

使用 `devpulse server submit [WORKFLOW] --directory <工作区>` 提交到服务端，
命令返回运行 ID 后立即退出；可通过看板查看状态和日志。默认工作流为 `dev`，
可选 `--jobs`、`--bash` 和 `--port`。

`devpulse run` 在服务端执行并跟随输出；`status`、`stop` 和 `retry` 查询中央
运行记录。服务端未启动时报错，不自动启动。旧工作区数据库不会迁移或删除。
CLI 先通过 `POST /api/runs/submissions` 保留提交标识，再通过
`POST /api/runs/submissions/{id}/start` 启动，并使用
`GET /api/runs/submissions/{id}` 查询启动结果。取消提交使用
`POST /api/runs/submissions/{id}/cancel`；`GET /api/runs/{id}/console?offset=`
按字节偏移读取增量输出，`GET /api/runs/{id}/completion` 返回完成结果。
提交保留信息仅在当前服务端进程中有效；服务重启后不能恢复。

### 认证为何不用 SSO

参考实现 host-helper 面向多用户部署，需要 zora-sso；devpulse 首版只有"本机同一用户"，因此不引入账号、角色与 SSO。浏览器使用每次启动生成的 token 换取 HttpOnly 会话 Cookie；CLI 使用 `X-Devpulse-Client` 头。Token 只打印在服务端日志里，重启即失效。

### 运行

```bash
devpulse server start        # 后台启动，就绪后返回（默认 12580）
devpulse server start --no-browser-auth # 禁用浏览器 token（读 API 无凭证，写操作仍需客户端头）
devpulse server run          # 前台运行（调试用）
devpulse server run --no-browser-auth   # 前台运行并禁用浏览器 token
devpulse server status       # 是否在运行、端口、版本
devpulse server stop         # 请求停止（SIGTERM）
```

开发时可在 IDE 中使用测试类路径运行
`devpulse-server/src/test/java/io/github/devpulse/server/ServerMainLocal.java`。它复用
`ServerMain` 的配置、参数和前台生命周期，默认使用 `--no-browser-auth`，因此读取 API 不需要凭证
（状态变更仍需客户端头）；它使用正常的服务端状态文件和数据库，启动前请确认没有其他实例运行。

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

`GET /api/health` and `GET /api/doctor`. There are no accounts: a browser exchanges the per-boot token from the server log for an HttpOnly `devpulse_session` cookie, while the CLI sends `X-Devpulse-Client`. The server binds port 12580 by default, validates the `Host` header against the loopback names and port, and records pid, port, boot id, version and start time in `~/.devpulse/server.json`, which `devpulse server status` reads.

### Run dashboard (in progress)

Open the token URL printed at startup to view the latest 100 server-submitted runs, task
states, and log tails. The page refreshes every two seconds and is read-only: it does not
offer start or stop buttons. Each log response contains at most the last 64 KiB.

Run history is grouped by workspace. Select a run to see recorded start and finish times
on its timeline, or switch to the task list to see tasks that have not started yet.
Select a task to inspect its dependencies, exit information, and output. Enable Follow
to scroll to the bottom when the log updates.

The workbench also includes workflow and environment pages. Enter a workspace path on the
workflow page to browse project and user workflow files. The
environment page shows server information and tool inventory. Workflow and environment
data can be refreshed manually. All pages are read-only; they cannot submit runs or edit
workflows.

By default, browsers need the per-boot token. `devpulse server start --no-browser-auth`
disables the random token and browser authentication, so the dashboard is available at the
root URL. Reads then need no credentials; state-changing requests still need `X-Devpulse-Client`; use it
only on a trusted single-user development machine. The server remains loopback-only and
rejects cross-origin browser requests.

`POST /api/runs` accepts `execution.directory`, an absolute workspace path on the server,
and `workflow` with `source` (`auto`, `project`, `user`, or `path`) and `name`.
For `path`, `name` is an absolute path or a path relative to the workspace. `jobs` and
`bash` are optional. The workflow is resolved and snapshotted at submission. It returns
`202` and a `runId`, or `409` when the workspace already has an active run. The dashboard
reads `GET /api/runs`, `GET /api/runs/{id}`, and `GET /api/runs/{id}/logs/{task}`.
`POST /api/runs/{id}/cancel` requests cancellation; repeated requests do not interrupt the
execution thread again.

Use `devpulse server submit [WORKFLOW] --directory <workspace>` to submit to the server.
The command returns the run ID immediately; view its status and logs in the dashboard.
The workflow defaults to `dev`; `--jobs`, `--bash`, and `--port` are optional.

`devpulse run` executes on the server and follows its output; `status`, `stop`, and
`retry` query central run records. If the server is not running, the CLI reports an
error rather than starting it. Old workspace databases are neither migrated nor deleted.
The CLI reserves a submission with `POST /api/runs/submissions`, then starts it with
`POST /api/runs/submissions/{id}/start` and checks startup with
`GET /api/runs/submissions/{id}`. Cancellation uses
`POST /api/runs/submissions/{id}/cancel`; `GET /api/runs/{id}/console?offset=`
reads incremental output by byte offset, and `GET /api/runs/{id}/completion` returns
the result. Reservations belong to the current server process and do not survive restart.

The reference project authenticates with zora-sso because it serves multiple users; this version serves one local user, so a loopback bind plus those two checks is the boundary.

### Running locally

For development, run
`devpulse-server/src/test/java/io/github/devpulse/server/ServerMainLocal.java` in the IDE
with the test classpath. It uses `ServerMain`'s configuration, arguments, and foreground
lifecycle. It enables `--no-browser-auth` by default, so reads need no credentials;
state-changing requests still require `X-Devpulse-Client`. It uses the normal server state file and database, so ensure no other
instance is running.

### Native image

The server uses MuServer (Netty). The native image was verified once under GraalVM CE 25.0.2, but it is deferred and is not a server goal (`native.sh` stays off the release path).

Implementation notes: HTTP JSON uses Jackson 3 — resources are MuServer JAX-RS record DTOs, with `JacksonJsonProvider` reading and writing. The state file is a tiny fixed object written field by field. Resuming native would require re-recording the reflection metadata, including for new records.
