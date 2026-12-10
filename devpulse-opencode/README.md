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
  cursors/host.cursor.log
  cursors/sandbox.cursor.log
```

每个方向只有一个 writer，所以不需要文件锁。记录使用长度、CRC32C 和单调序号；reader 从 cursor 继续，遇到半条记录就停在原地等待。cursor 本身也是 append-only journal。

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
| `DEVPULSE_OPENCODE_URL` | `http://127.0.0.1:4096` | direct/shim 访问的 opencode URL |
| `DEVPULSE_OPENCODE_PASSWORD` | 空 | HTTP Basic 密码 |
| `DEVPULSE_OPENCODE_BRIDGE_ROOT` | `~/.devpulse/opencode-bridge` | 共享 bridge 根目录 |

### 语义和边界

- 至少一次投递；宿主机按 event seq 去重；
- shim 重启后会重新订阅 SSE，可能重放；permission pending 需要重新查询；
- 不提供多 writer 仲裁；一个 channel 只能由一个 host 和一个 sandbox shim 写；
- 不替代 opencode 的鉴权；`OPENCODE_PASSWORD` 只放在 sandbox 环境变量。

## English

Connect a host and a sandboxed opencode over an append-only file bridge when the sandbox has no NIC, no named pipes and no admin rights.

```text
direct:  devpulse-server ── HTTP/SSE ──> opencode serve
bridge:  devpulse-server ── files ──> sandbox shim ── HTTP/SSE ──> opencode serve
```

Each opencode session owns one channel with one writer per direction, so no file locks are needed. Frames carry a length, CRC32C and monotonic sequence; readers resume from an append-only cursor journal and wait on partial tails.

Start the sandbox side with:

```bash
OPENCODE_PASSWORD=secret opencode serve --hostname 127.0.0.1 --port 4096
devpulse opencode sandbox --root /shared/devpulse-bridge --channel ch-demo
```

Start the host in bridge mode:

```bash
DEVPULSE_OPENCODE_MODE=bridge \
DEVPULSE_OPENCODE_BRIDGE_ROOT=/shared/devpulse-bridge \
devpulse server start
```

The `Agent` page in the Web UI and the `devpulse opencode` commands use the same `/api/opencode` API for both direct and bridge transports. Delivery is at-least-once; one host and one sandbox shim must own a channel.
