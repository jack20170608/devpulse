# 05 · 文件、PTY、Shell 与 VCS

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


## 文件系统

- `GET /api/fs/list?path=...`：列出目录；
- `GET /api/fs/find?query=...`：查找文件；
- `GET /api/fs/read/{path}`：读取文件（`*` 路径）；
- 实验接口 `/api/experimental/fs/write`、`/api/experimental/fs/watch` 提供写入和文件监听。

所有路径都建议使用绝对路径，并通过 `location[directory]` 绑定。

## PTY

- `GET /api/pty`：列出 PTY；
- `POST /api/pty`：创建，body 支持 `command/args/cwd/title/env`；
- `POST /api/pty/{id}/connect-token`：获取连接令牌；
- `POST /api/pty/{id}/connect`：建立连接；
- `DELETE /api/pty/{id}`：销毁。

持久 PTY（实验）支持 snapshot、handoff、shutdown，适合 UI 断线重连。

## Shell

- `GET /api/shell`：列出 shell；
- `POST /api/shell`：执行命令；
- `GET /api/shell/{id}`、`/output`：查询状态和输出；
- session 作用域的 `/api/session/{id}/shell` 在会话工作目录执行。

## VCS / worktree

- `GET /api/vcs/status|diff|branch|base`：仓库状态；
- `POST /api/vcs/init`：初始化；
- `GET/POST /api/worktree`、`POST /api/worktree/refresh`：工作树管理。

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


