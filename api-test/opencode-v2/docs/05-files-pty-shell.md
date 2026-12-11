# 05 · 文件、PTY、Shell 与 VCS

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

这些接口把 OpenCode 所在机器的工作目录暴露给 UI/客户端。大多数操作和 location 绑定；路径安全由服务端和调用方共同保证。

## 文件系统

- `GET /api/fs/list?path=...&location[directory]=...`：列目录；
- `GET /api/fs/find?query=...&type=file|directory&limit=N`：查找；
- `GET /api/fs/read/{path}`：读取文件，路径是 wildcard；
- `POST /api/experimental/fs/write`：`application/octet-stream` 写入；
- `POST/DELETE /api/experimental/fs/watch`：监听/取消监听。

路径语义：

- `path` 相对于 location；绝对路径是否接受取决于版本和权限；
- `fs.read` 的 wildcard 可以包含子路径；
- 不要假设 `fs.list` 递归；需要遍历时逐层调用；
- 大文件应使用流式读取或客户端限制，不要一次读入内存。

## PTY 是什么

PTY = **Pseudo-Terminal（伪终端）**。它是操作系统提供的一对 master/slave 设备：

```text
客户端/程序 <-> PTY master <-> PTY slave <-> shell / 子进程
```

子进程会以为自己连接着一个真正的终端，因此可以：

- 显示颜色、进度条和 TUI；
- 处理 Ctrl-C、Ctrl-D 等控制字符；
- 进行窗口 resize；
- 持续保持 stdin/stdout/stderr；
- 运行 `vim`、`top`、REPL、dev server 等交互程序。

OpenCode 的 `/api/pty` 不是“执行一条命令”，而是**在服务器上开一个长期存在的终端**，客户端通过 WebSocket 持续读写。

## PTY 数据模型

```json
{
  "id": "pty_...",
  "title": "http-client pty",
  "command": "bash",
  "args": [],
  "cwd": "/workspace",
  "status": "running",
  "pid": 12345
}
```

- `id`：PTY 主键；
- `status`：`running` / `exited`；
- `pid`：子进程 PID；
- `exitCode`：退出后才有；
- `command/args/cwd`：创建时指定，之后不可改；
- `title` 可在运行时 rename。

## 生命周期

```text
create
  -> get
  -> resize / rename
  -> connect-token
  -> websocket connect
  -> list
  -> delete
  -> get (404)
```

| 接口 | 作用 |
|---|---|
| `POST /api/pty` | 创建，body 支持 command/args/cwd/title/env |
| `GET /api/pty` | 列表 |
| `GET /api/pty/{id}` | 详情/状态 |
| `PUT /api/pty/{id}` | `size:{rows,cols}` resize，或 `title` rename |
| `POST /api/pty/{id}/connect-token` | 创建短期 WebSocket token |
| `GET /api/pty/{id}/connect` | WebSocket 双向连接 |
| `DELETE /api/pty/{id}` | 终止并删除（204） |

`GET /connect` 是 WebSocket，不是普通 JSON 请求；HTTP 测试文件只验证 token 创建，实际连接用 `websocat`/`wscat` 或 UI。

## PTY 和 Shell 的区别

| | PTY | Shell |
|---|---|---|
| 形态 | 持久终端 | 一次性命令 |
| 输入 | WebSocket 持续双向 | 创建时指定 command |
| 适用 | TUI、交互进程、dev server | `echo`、构建、检查命令 |
| 输出 | 持续流 | 查询 `/output` |
| 生命周期 | 显式 DELETE | 命令结束 |

不要用 shell 跑 TUI；也不要假设 PTY 会自动清理。PTY 会留下一个 shell 子进程，必须显式 DELETE。

## 持久 PTY（实验）

`/api/experimental/persistent-pty/*` 在普通 PTY 上增加：

- `snapshot`：终端内容快照；
- `handoff`：把终端交给另一个连接；
- `connect-token` / `connect`：断线重连；
- `shutdown`：显式关闭。

适合 Web UI 断开后继续保留同一个终端。普通 PTY 更适合当前客户端会话。

## 环境限制

PTY 依赖服务端的终端后端：

- headless Linux 或受限容器可能无法创建；
- Windows service/无 ConPTY 环境可能返回 `500 UnknownError`；
- 这种情况下 `/api/info.capabilities.persistentPty` 仍可能显示 true，但实际创建失败；
- 测试文件里的 `POST /api/pty` 失败不代表请求格式错误，先检查终端后端和日志。

## 安全注意

- PTY 中的命令以 OpenCode 服务进程权限执行；
- 不要把 `/api/pty` 暴露给不可信用户；
- `connect-token` 是短期凭证，不要写入日志或提交到仓库；
- 用完显式删除，避免遗留 shell 进程；
- 生产环境应把 PTY 和 permission 规则一起审计。

## Shell

- `POST /api/shell`：执行一次性命令，body `command/cwd/timeout/metadata`；
- `GET /api/shell/{id}`：状态；
- `GET /api/shell/{id}/output`：输出；
- `DELETE /api/shell/{id}`：移除记录/进程；
- `POST /api/session/{id}/shell`：在 session 工作目录执行。

`timeout` 单位是秒；超时不等于进程一定被杀，需结合状态判断。命令输出可能被截断，长任务优先用 PTY。

## VCS / worktree

- `GET /api/vcs`：仓库信息；
- `GET /api/vcs/status`：状态；
- `GET /api/vcs/diff?mode=working|branch|committed`：diff；
- `GET /api/vcs/base`：review base；
- `GET /api/vcs/branch`：分支；
- `POST /api/vcs/init`：初始化；
- `GET/POST/DELETE /api/worktree`、`POST /api/worktree/refresh`：工作树。

VCS 接口只读时适合展示 review；`init` 和工作树创建会改变磁盘，必须显式确认。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/fs/read/*` | `fs.read` | Read file |
| `GET` | `/api/fs/list` | `fs.list` | List directory |
| `GET` | `/api/fs/find` | `fs.find` | Find files |
| `POST` | `/api/experimental/fs/write` | `experimental.fs.write` | Write file |
| `POST` | `/api/experimental/fs/watch` | `experimental.fs.watch` | Watch file |
| `DELETE` | `/api/experimental/fs/watch` | `experimental.fs.unwatch` | Unwatch file |
| `GET` | `/api/pty` | `pty.list` | List PTY sessions |
| `POST` | `/api/pty` | `pty.create` | Create PTY session |
| `GET` | `/api/pty/{ptyID}` | `pty.get` | Get PTY session |
| `PUT` | `/api/pty/{ptyID}` | `pty.update` | Update PTY session |
| `DELETE` | `/api/pty/{ptyID}` | `pty.remove` | Remove PTY session |
| `POST` | `/api/pty/{ptyID}/connect-token` | `pty.connect.token` | Create PTY WebSocket token |
| `GET` | `/api/pty/{ptyID}/connect` | `pty.connect` | Connect to PTY session |
| `POST` | `/api/experimental/persistent-pty/shutdown` | `experimental.persistentPty.shutdown` | experimental.persistentPty.shutdown |
| `POST` | `/api/experimental/persistent-pty/handoff` | `experimental.persistentPty.handoff` | experimental.persistentPty.handoff |
| `GET` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.get` | experimental.persistentPty.get |
| `PUT` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.update` | Resize when size is present and rename when title is present; a null title clears the user title so the shell's title shows again. Renaming fails with 501 while the terminal service predates renaming. |
| `DELETE` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.remove` | experimental.persistentPty.remove |
| `GET` | `/api/experimental/persistent-pty/{ptyID}/snapshot` | `experimental.persistentPty.snapshot` | experimental.persistentPty.snapshot |
| `POST` | `/api/experimental/persistent-pty/{ptyID}/connect-token` | `experimental.persistentPty.connectToken` | experimental.persistentPty.connectToken |
| `GET` | `/api/experimental/persistent-pty/{ptyID}/connect` | `experimental.persistentPty.connect` | Connect to a persistent PTY |
| `GET` | `/api/shell` | `shell.list` | List running shell commands |
| `POST` | `/api/shell` | `shell.create` | Run shell command |
| `GET` | `/api/shell/{id}` | `shell.get` | Get shell command |
| `DELETE` | `/api/shell/{id}` | `shell.remove` | Remove shell command |
| `GET` | `/api/shell/{id}/output` | `shell.output` | Read shell output |
| `GET` | `/api/worktree` | `worktree.list` | List worktrees |
| `POST` | `/api/worktree` | `worktree.create` | Create worktree |
| `DELETE` | `/api/worktree` | `worktree.remove` | Remove worktree |
| `POST` | `/api/worktree/refresh` | `worktree.refresh` | Refresh worktrees |
| `POST` | `/api/vcs/init` | `vcs.init` | Initialize VCS repository |
| `GET` | `/api/vcs` | `vcs.get` | VCS info |
| `GET` | `/api/vcs/base` | `vcs.base` | VCS review base |
| `GET` | `/api/vcs/status` | `vcs.status` | VCS status |
| `GET` | `/api/vcs/branch` | `vcs.branch.list` | VCS branches |
| `GET` | `/api/vcs/diff` | `vcs.diff` | VCS diff |


