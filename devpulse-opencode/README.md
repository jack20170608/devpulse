# devpulse opencode bridge

[中文](#中文) | [English](#english)

## 中文

在不给 sandbox 增加网卡、管道或管理员权限的前提下，用共享目录中的 append-only 文件把宿主机和 sandbox 内的 opencode 连接起来。

### 两种模式

```text
direct:  devpulse-server ── HTTP/SSE ──> opencode serve
bridge:  devpulse-server ── files ──> sandbox shim ── HTTP/SSE ──> opencode serve
```

`direct` 适合 opencode 和 devpulse-server 在同一网络命名空间；`bridge` 适合 sandbox 只能通过 mount 交换文件。

### 文件通道

每个 opencode session 对应一个 channel：

```text
<bridge-root>/sessions/<channel>/
  host-to-sandbox/       host 写，shim 读
  sandbox-to-host/       shim 写，host 读
  cursors/HOST.cursor.log
  cursors/SANDBOX.cursor.log
  cursors/sandbox-session.json
```

每个方向只有一个 writer，且仅 writer 能恢复自己的日志。reader 不创建或修改入站日志，从持久化游标继续，遇到半条记录就等待。帧包含 CRC32C 和单调序号；游标也是只追加的日志。

### sandbox 侧

```bash
export OPENCODE_PASSWORD='a-long-secret'
opencode serve --hostname 127.0.0.1 --port 4096

devpulse opencode sandbox \
  --root /shared/devpulse-bridge \
  --channel ch-demo \
  --opencode-url http://127.0.0.1:4096
```

sandbox 内需要 Java 21。

### host 侧

```bash
DEVPULSE_OPENCODE_MODE=bridge \
DEVPULSE_OPENCODE_BRIDGE_ROOT=/shared/devpulse-bridge \
devpulse server start

devpulse opencode status
devpulse opencode create "fix login" --channel ch-demo --directory /workspace/project
devpulse opencode prompt <session-id> "修复登录失败"
devpulse opencode events <session-id> --follow
devpulse opencode permissions
devpulse opencode approve <session-id> <request-id> --decision once
```

direct 模式：

```bash
DEVPULSE_OPENCODE_MODE=direct \
DEVPULSE_OPENCODE_URL=http://127.0.0.1:4096 \
DEVPULSE_OPENCODE_PASSWORD='a-long-secret' \
devpulse server start
```

也可以运行中切换新 session 的模式：

```bash
devpulse opencode mode bridge
```

### Web UI

Runs 顶部的 `Agent` 页面提供 session 列表、创建、prompt、事件流和 permission 审批。它走同一套 `/api/opencode` API，不区分 direct/bridge。

### 配置

| 环境变量 | 默认 | 说明 |
|---|---|---|
| `DEVPULSE_OPENCODE_MODE` | `direct` | `direct` 或 `bridge` |
| `DEVPULSE_OPENCODE_URL` | `http://127.0.0.1:4096` | direct 模式访问的 opencode URL；shim 使用 `--opencode-url` |
| `DEVPULSE_OPENCODE_PASSWORD` | 空 | direct 模式的 HTTP Basic 密码 |
| `DEVPULSE_OPENCODE_BRIDGE_ROOT` | `~/.devpulse/opencode-bridge` | 共享 bridge 根目录 |

### 语义和边界

- 命令默认 30 秒过期；shim 在执行前拒绝过期命令，但不会取消已开始的远端调用。宿主和 sandbox 的时钟需同步。
- shim 逐条提交命令游标。若远端已执行、但本地尚未持久化确认时进程崩溃，命令仍可能重放；不保证恰好一次。宿主轮询在当前进程内按日志帧序号去重，不按 SSE 内容去重。
- shim 重启后从磁盘恢复绑定并重新订阅 SSE。每次连接后先同步待审批项；断线期间的其他 SSE 不会补发。共享文件系统必须支持原子重命名。
- 每个 channel 只绑定一个会话，由一个 host 和一个 shim 写入。升级时两端一起更新，并用新 channel 建会话；旧 channel 没有持久化的会话绑定。
- 共享目录是信任边界。程序不会校验或修改已有 bridge 根目录的权限；POSIX 上创建的 `sessions` 和 channel 目录会设为仅所有者可访问（`0700`）。两端应使用同一有效 UID 或等效的 UID 映射。在 Windows 上由部署者限制 ACL。仅把目录挂载给可信进程；日志以明文保留，停止两端后按需归档或删除。
- sandbox 密码仅从环境变量 `OPENCODE_PASSWORD` 读取，不接受命令行密码。非回环 opencode URL 必须使用 HTTPS。

## English

Connect a host and a sandboxed opencode over an append-only file bridge when the sandbox has no NIC, no named pipes and no admin rights.

### Two modes

```text
direct:  devpulse-server ── HTTP/SSE ──> opencode serve
bridge:  devpulse-server ── files ──> sandbox shim ── HTTP/SSE ──> opencode serve
```

Use `direct` when opencode and devpulse-server share a network namespace, or `bridge` when the sandbox can only exchange files through a mount.

### File channel

Each opencode session has one channel:

```text
<bridge-root>/sessions/<channel>/
  host-to-sandbox/       host writes, shim reads
  sandbox-to-host/       shim writes, host reads
  cursors/HOST.cursor.log
  cursors/SANDBOX.cursor.log
  cursors/sandbox-session.json
```

Only the writer in each direction can recover its own log. Readers do not create or modify inbound logs; they resume from a persistent cursor and wait on partial frames. Frames carry CRC32C and monotonic sequence numbers; the cursor is also an append-only journal.

### Sandbox side

```bash
export OPENCODE_PASSWORD='a-long-secret'
opencode serve --hostname 127.0.0.1 --port 4096

devpulse opencode sandbox \
  --root /shared/devpulse-bridge \
  --channel ch-demo \
  --opencode-url http://127.0.0.1:4096
```

The sandbox needs Java 21.

### Host side

```bash
DEVPULSE_OPENCODE_MODE=bridge \
DEVPULSE_OPENCODE_BRIDGE_ROOT=/shared/devpulse-bridge \
devpulse server start

devpulse opencode status
devpulse opencode create "fix login" --channel ch-demo --directory /workspace/project
devpulse opencode prompt <session-id> "Fix the login failure"
devpulse opencode events <session-id> --follow
devpulse opencode permissions
devpulse opencode approve <session-id> <request-id> --decision once
```

Direct mode:

```bash
DEVPULSE_OPENCODE_MODE=direct \
DEVPULSE_OPENCODE_URL=http://127.0.0.1:4096 \
DEVPULSE_OPENCODE_PASSWORD='a-long-secret' \
devpulse server start
```

You can switch the mode for new sessions while the server is running:

```bash
devpulse opencode mode bridge
```

### Web UI

The `Agent` page at the top of Runs lists sessions and supports creation, prompts, event streams, and permission approval. It uses the same `/api/opencode` API in both modes.

### Configuration

| Environment variable | Default | Description |
|---|---|---|
| `DEVPULSE_OPENCODE_MODE` | `direct` | `direct` or `bridge` |
| `DEVPULSE_OPENCODE_URL` | `http://127.0.0.1:4096` | Direct-mode opencode URL; the shim uses `--opencode-url` |
| `DEVPULSE_OPENCODE_PASSWORD` | Empty | Direct-mode HTTP Basic password |
| `DEVPULSE_OPENCODE_BRIDGE_ROOT` | `~/.devpulse/opencode-bridge` | Shared bridge root |

### Semantics and boundaries

- Commands expire after 30 seconds by default. The shim rejects expired commands before dispatch, but does not cancel remote calls already in flight. Synchronize the host and sandbox clocks.
- The shim commits its command cursor per record. Commands may still replay if a process crashes after remote execution but before persisting its local acknowledgment; delivery is not exactly-once. The host poller deduplicates by log frame sequence within the current process, not by SSE content.
- On restart, the shim restores its binding from disk and resubscribes to SSE. It syncs pending approvals on each connection; other SSE events missed while disconnected are not replayed. The shared filesystem must support atomic rename.
- One channel binds one session and has one host writer and one shim writer. Upgrade both ends together and use a new channel for the session; legacy channels have no persisted session binding.
- The shared directory is the trust boundary. The program does not validate or change permissions on an existing bridge root; on POSIX, newly created `sessions` and channel directories are set to owner-only (`0700`). Use the same effective UID or equivalent UID mapping on both ends. On Windows, the deployer must restrict ACLs. Mount the directory only for trusted processes; logs are retained in plaintext, so archive or remove them after stopping both endpoints as needed.
- The sandbox reads its password only from the `OPENCODE_PASSWORD` environment variable, not a command-line option. Non-loopback opencode URLs require HTTPS.
