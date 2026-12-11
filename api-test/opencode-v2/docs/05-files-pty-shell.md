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

## PTY

| 接口 | 作用 |
|---|---|
| `GET /api/pty` | 列出 PTY |
| `POST /api/pty` | 创建，body 支持 command/args/cwd/title/env |
| `GET /api/pty/{id}` | 详情 |
| `PUT /api/pty/{id}` | resize/rename |
| `DELETE /api/pty/{id}` | 销毁 |
| `POST /api/pty/{id}/connect-token` | 创建 WebSocket token |
| `GET /api/pty/{id}/connect` | 建立 WebSocket |

生命周期：

```text
create -> running -> connect-token -> websocket -> ... -> delete
```

- `command` 必须是服务端可执行文件；Windows 上不要假设 `bash`；
- `connect` 的 WebSocket 通常需要 token；
- PTY 不会自动清理；客户端负责 DELETE；
- 持久 PTY 实验接口支持 snapshot/handoff/connect-token，适合 UI 重连。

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


