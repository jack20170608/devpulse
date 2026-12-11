# devpulse-opencode 架构 / devpulse-opencode architecture

[工作区首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

使用说明见 [模块 README](../../devpulse-opencode/README.md)。

### 位置

```text
devpulse-opencode ──→ devpulse-server（OpencodeService）──→ devpulse-cli（opencode 子命令）
```

模块只依赖 Jackson 3 与 slf4j-api，不依赖其他内部模块。`devpulse-server` 用它连接 opencode；CLI 的 `opencode sandbox` 经服务端传递依赖调用 `SandboxShim.run`。

### 分层

全部类位于 `io.github.devpulse.opencode.bridge` 一个包内，逻辑上分四层：

| 层 | 类 | 职责 |
|---|---|---|
| 日志存储 | `FileLog`、`CursorJournal`、`LogPosition`、`LogRecord`、`ReadBatch` | 单 writer 的分段 append-only 日志与消费游标 |
| 通道协议 | `BridgeEnvelope`、`BridgeCodec`、`FileBridgeChannel` | JSON 信封；一个 channel 两个方向各一条日志、每个角色一个游标 |
| opencode 客户端 | `OpencodeApi`、`DirectOpencodeApi` | opencode HTTP/SSE 接口切片及其 JDK `HttpClient` 实现 |
| 角色 | `HostBridge`、`SandboxShim`、`ShimBinding` | 宿主侧写命令读事件；sandbox 侧读命令、调 opencode、持久化会话绑定并回写事件 |

### 磁盘格式

```text
<root>/sessions/<channel>/
  host-to-sandbox/<20 位首序号>.log
  sandbox-to-host/<20 位首序号>.log
  cursors/{HOST,SANDBOX}.cursor.log
  cursors/sandbox-session.json
```

| 结构 | 布局（大端） |
|---|---|
| 日志帧（28 字节头） | `magic "DBR1"`(4) `length`(4) `seq`(8) `timestamp`(8) `crc32c(seq,timestamp,payload)`(4) + payload，上限 8 MiB |
| 游标条目（32 字节） | `magic "DBCJ"`(4) `segmentBase`(8) `offset`(8) `nextSeq`(8) `crc32c`(4) |

段文件达到 64 MiB 后滚动，新段以下一个序号命名。reader 在帧不完整、magic/CRC/序号不符时停在原位。

### 信封与流程

| 方向 | `kind` |
|---|---|
| host → sandbox | `session.create`、`prompt`、`interrupt`、`permission.reply`、`ping` |
| sandbox → host | `session.created`、`opencode.event`、`permission.snapshot`、`permission.result`、`bridge.error`、`pong` |

`HostBridge.createSession` 写入带截止时间的 `session.create`，独立扫描最多 30 秒，只接受 `replyTo` 匹配的 `session.created` 或 `bridge.error`，不提交事件游标。shim 先持久化创建命令与会话 ID 的绑定，再写回执；重启时恢复绑定、重订阅 SSE，遇到同一条创建命令则重发回执。shim 逐条提交命令游标，宿主仍按批提交事件游标；记录解码失败会产生 `bridge.error`，不阻塞后续合法帧。序号和时间戳使用日志帧元数据，不再由信封重复编号。

SSE 连接建立后、转发事件前，shim 查询当前待审批项并发送 `permission.snapshot`。宿主据此更新待审批列表，避免仅因漏掉 `permission.asked` 而无法审批。

### 审查意见

设计、文档与漏洞方面的审查意见单独维护在 [review.md](review.md)。

## English

See the [module README](../../devpulse-opencode/README.md) for usage.

### Position

```text
devpulse-opencode ──→ devpulse-server (OpencodeService) ──→ devpulse-cli (opencode subcommand)
```

The module depends only on Jackson 3 and slf4j-api, and on no other internal module. `devpulse-server` uses it to reach opencode; the CLI's `opencode sandbox` calls `SandboxShim.run` through the server's transitive dependency.

### Layers

Every class lives in the single package `io.github.devpulse.opencode.bridge`, which logically holds four layers:

| Layer | Classes | Responsibility |
|---|---|---|
| Log storage | `FileLog`, `CursorJournal`, `LogPosition`, `LogRecord`, `ReadBatch` | Single-writer segmented append-only log and consumer cursor |
| Channel protocol | `BridgeEnvelope`, `BridgeCodec`, `FileBridgeChannel` | JSON envelope; one log per direction and one cursor per role in each channel |
| opencode client | `OpencodeApi`, `DirectOpencodeApi` | The slice of the opencode HTTP/SSE API and its JDK `HttpClient` implementation |
| Roles | `HostBridge`, `SandboxShim`, `ShimBinding` | The host writes commands and reads events; the sandbox reads commands, calls opencode, persists the session binding, and writes events back |

### On-disk format

```text
<root>/sessions/<channel>/
  host-to-sandbox/<20-digit first sequence>.log
  sandbox-to-host/<20-digit first sequence>.log
  cursors/{HOST,SANDBOX}.cursor.log
  cursors/sandbox-session.json
```

| Structure | Layout (big-endian) |
|---|---|
| Log frame (28-byte header) | `magic "DBR1"`(4) `length`(4) `seq`(8) `timestamp`(8) `crc32c(seq,timestamp,payload)`(4) + payload, capped at 8 MiB |
| Cursor entry (32 bytes) | `magic "DBCJ"`(4) `segmentBase`(8) `offset`(8) `nextSeq`(8) `crc32c`(4) |

A segment rolls once it reaches 64 MiB, and the new segment is named after the next sequence. A reader stays put on an incomplete frame or on a magic, CRC, or sequence mismatch.

### Envelopes and flow

| Direction | `kind` |
|---|---|
| host → sandbox | `session.create`, `prompt`, `interrupt`, `permission.reply`, `ping` |
| sandbox → host | `session.created`, `opencode.event`, `permission.snapshot`, `permission.result`, `bridge.error`, `pong` |

`HostBridge.createSession` writes a `session.create` with a deadline, scans independently for up to 30 seconds, and accepts only `session.created` or `bridge.error` with a matching `replyTo`. It does not commit the event cursor. The shim persists the binding between the create command and the session ID before replying; it restores the binding and resubscribes to SSE on restart, and resends the reply if it sees the same create command. The shim commits commands per record and the host commits events in batches. A decode failure surfaces as `bridge.error` without blocking later valid frames. Sequence numbers and timestamps come from the log frame rather than the envelope.

After connecting to SSE and before forwarding its events, the shim queries pending approvals and sends `permission.snapshot`. The host updates its pending list so that missing a `permission.asked` event does not prevent approval.

### Review findings

Review findings on design, documentation, and defects are kept separately in [review.md](review.md).
