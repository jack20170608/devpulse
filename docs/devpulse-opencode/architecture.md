# devpulse-opencode 架构 / devpulse-opencode architecture

[工作区首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

使用说明见 [模块 README](../../devpulse-opencode/README.md)。

### 位置

```text
devpulse-opencode ──→ devpulse-server（OpencodeService）──→ devpulse-cli（opencode 子命令）
```

模块只依赖 Jackson 3 与 slf4j-api，不依赖其他内部模块。`devpulse-server` 用它连接 opencode；CLI 的 `opencode sandbox` 经服务端传递依赖调用 `SandboxShim.main`。

### 分层

全部类位于 `io.github.devpulse.opencode.bridge` 一个包内，逻辑上分四层：

| 层 | 类 | 职责 |
|---|---|---|
| 日志存储 | `FileLog`、`CursorJournal`、`LogPosition`、`LogRecord`、`ReadBatch` | 单 writer 的分段 append-only 日志与消费游标 |
| 通道协议 | `BridgeEnvelope`、`BridgeCodec`、`FileBridgeChannel` | JSON 信封；一个 channel 两个方向各一条日志、每个角色一个游标 |
| opencode 客户端 | `OpencodeApi`、`DirectOpencodeApi` | opencode HTTP/SSE 接口切片及其 JDK `HttpClient` 实现 |
| 角色 | `HostBridge`、`SandboxShim` | 宿主侧写命令读事件；sandbox 侧读命令、调 opencode、回写事件 |

### 磁盘格式

```text
<root>/sessions/<channel>/
  host-to-sandbox/<20 位首序号>.log
  sandbox-to-host/<20 位首序号>.log
  cursors/{HOST,SANDBOX}.cursor.log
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
| sandbox → host | `session.created`、`opencode.event`、`permission.result`、`bridge.error`、`pong` |

`HostBridge.createSession` 写入 `session.create` 后轮询等待 `session.created`（30 秒）；shim 创建会话后启动一个虚拟线程订阅 opencode SSE，把属于该会话的事件包成 `opencode.event` 回写。双方均为「读一批 → 处理 → 追加游标」，即至少一次投递。

### 审查意见（2026-12-11）

基线提交 `00a10a3`。结论来自静态阅读 `devpulse-opencode` 全部源码以及 `OpencodeService`、`OpencodeCommand` 的调用点；未运行测试，未做复现，也未对真实 opencode 服务验证。本次只提意见，不改代码。

#### P0：正确性与数据丢失

| 编号 | 问题 | 位置 | 建议 |
|---|---|---|---|
| R1 | reader 也会「恢复」对端的日志。`FileBridgeChannel.open` 对两个方向都调 `FileLog.open`，`recover()` 会以写模式打开入站日志并截断到最后一个完整帧。若此刻对端正在追加，在途帧（甚至刚写完的帧）被截掉，而对端 writer 仍按内存中的 `position` 续写，留下空洞；此后 reader 永远停在坏帧上。窗口仅在打开通道时，但后果是通道永久卡死。同时违反了「每方向只有一个 writer」的前提，也让单向只读挂载无法工作 | `FileBridgeChannel.java:42-45`、`FileLog.java:49-75` | 拆出只读的 `FileLogReader`，入站方向不做 recover、不建段文件、不持有写句柄 |
| R2 | shim 重启后不可用。`session` 与 SSE follower 只在处理 `session.create` 时建立，且都只在内存中；重启后游标已越过该命令，于是后续 `prompt` 全部报 `create a session first`，SSE 也不会重新订阅。README 所称「shim 重启后会重新订阅 SSE」与实现不符。`eventSeq` 也会从 0 重新计数 | `SandboxShim.java:22-23,78-89,116-124` | 把 channel 到 session 的绑定落盘（或由每条命令的 `session` 字段恢复），启动时据此恢复 follower |
| R3 | 毒丸记录。Jackson 3 的解析异常与 `BridgeEnvelope` 的版本校验都是非受检异常，而 shim 主循环和宿主轮询线程只捕获 `IOException`：一条无法解码的记录（例如对端升级到 `v=2`）会让 shim 进程退出、让宿主轮询线程静默结束；游标没有前进，重启后仍然撞同一条 | `FileBridgeChannel.java:78-81`、`SandboxShim.java:43-56`、`OpencodeService.java:276-300` | 解码失败按记录隔离：记录、上报 `bridge.error`、跳过并推进游标；版本不兼容给出明确错误 |
| R4 | 至少一次投递遇上非幂等命令。游标按批提交，shim 在批次中途崩溃会重放整批：`prompt` 被重复发送给模型，`session.create` 多建一个会话。信封的 `id` 没有用于去重。README 所称「宿主机按 event seq 去重」也不存在，`OpencodeService` 自己重新编号 | `SandboxShim.java:46-50`、`OpencodeService.java:378-381` | 逐条提交游标，或在 shim 侧持久化已处理的命令 id；修正 README 的表述 |
| R5 | `createSession` 丢事件且无关联。等待期间读到的批次整批提交，与 `session.created` 同批或更早到达的其他事件被丢弃；任何 `session.created` 都会被接受（channel 复用时可能是旧的）；`bridge.error` 被忽略，opencode 不可达时只能等满 30 秒超时；超时后命令仍留在日志里，shim 稍后会建出孤儿会话 | `HostBridge.java:31-59` | 事件携带 `replyTo`（命令 id）；等待时只消费匹配项，其余交给正常轮询；遇到对应的 `bridge.error` 立即失败 |

#### P1：可靠性、性能与安全

| 编号 | 问题 | 位置 | 建议 |
|---|---|---|---|
| R6 | 信封 `seq` 既有竞态又多余。`incrementAndGet()` 与 `get()` 分两步，命令线程和 SSE 线程并发时 `id` 与 `seq` 会错位，且编号顺序与落盘顺序不一致。日志帧自带持久、单调、跨重启的 `seq`，却在 `receive()` 中被丢弃 | `SandboxShim.java:155-165`、`FileBridgeChannel.java:78-82` | 去掉信封 `seq`，把帧的 `seq`/`timestamp` 暴露给消费者，并以此去重 |
| R7 | 游标与日志只增不减。每次 `receive()` 都全量扫描游标文件（每条一次分配和一次 `pread`），而轮询频率为每秒 10–20 次；每个非空批次追加 32 字节并 fsync。长会话下开销随历史线性增长。日志段也没有任何保留或清理策略 | `CursorJournal.java:58-88`、`FileBridgeChannel.java:72-74` | 游标在内存缓存最新值（本进程是唯一 writer），定期压缩；为段文件定义保留与清理规则 |
| R8 | 每条事件一次 fsync。通道固定 `syncEachAppend=true`，流式 token 事件会逐条刷盘，在共享挂载上尤其慢 | `FileBridgeChannel.java:42-45`、`FileLog.java:95-97` | 事件方向改为批量或定时刷盘；命令方向保持逐条 |
| R9 | SSE 断线即丢事件，bridge 模式无法补救。`follow` 的 `after` 参数被忽略，重连不带续传位置；direct 模式靠 `refreshPermissions` 兜底，bridge 协议却没有查询权限的命令。丢掉一条 `permission.asked`，会话就永远卡在等待审批 | `DirectOpencodeApi.java:125-170`、`OpencodeService.java:302-311` | 增加 `permission.list` 命令；shim 重连后主动同步待审批项；删除或真正实现 `after` |
| R10 | 命令没有时效。shim 离线期间写入的 `prompt`、`interrupt` 会在它上线后原样执行，可能已过去很久 | `HostBridge.java:61-105` | 信封带截止时间，shim 丢弃过期命令并回报 |
| R11 | 损坏与等待无法区分。CRC 或序号不符时 reader 只是停住，没有日志也没有指标；游标指向的段缺失时则静默跳到下一段 | `FileLog.java:118-125,177-191` | 区分「尾部未写完」和「中段损坏」；后者上报错误，不得静默 |
| R12 | bridge 根目录是信任边界但未设防。目录按默认权限创建；能写该目录的任何本地用户都可以伪造 `prompt` 或 `permission.reply`（含 `always`），等于绕过审批。提示词与事件明文永久留存。`--password` 会出现在进程列表中，与 README「只放环境变量」不一致。对非回环 URL 使用明文 HTTP Basic 没有任何检查 | `FileBridgeChannel.java:38-41`、`SandboxShim.java:187-208`、`DirectOpencodeApi.java:37-52` | 以 0700 创建目录并在文档中写明威胁模型；去掉 `--password`；非回环地址要求 HTTPS |
| R13 | opencode 接口契约没有钉住。`/api/session`、`/api/event` 等路径、事件字段和 `OPENCODE_PASSWORD` 只在自建的假服务上测试过，没有声明所对应的 opencode 版本。本次审查同样未对真实服务核实 | `DirectOpencodeApi.java`、`DirectOpencodeApiTest.java` | 在文档中写明目标 opencode 版本，并补一个可选的真实服务契约测试 |

#### P2：设计与结构

| 编号 | 问题 | 位置 | 建议 |
|---|---|---|---|
| R14 | 一个包装了四层，且全部 `public`。`DirectOpencodeApi` 与 bridge 无关却放在 `bridge` 包 | 整个模块 | 拆成 `log`、`bridge`、`client` 三个包；存储层类型收为包私有 |
| R15 | 两种传输没有统一接缝。`HostBridge` 不实现 `OpencodeApi`，`OpencodeService` 因此在四处按模式分支；`kind` 是散落各处的字符串 | `OpencodeService.java:113,144,162,193` | 提供基于 bridge 的 `OpencodeApi` 实现；用 sealed 类型或枚举表达命令与事件 |
| R16 | 一个 shim 进程只服务一个 channel，每个会话都要在 sandbox 内手工启动并对上 channel id | `SandboxShim.java:31-41` | 让一个 shim 监视 `sessions/` 目录，或增加控制通道 |
| R17 | 错误被吞或形状不一致。`emit` 的 catch-all 连消费者抛出的异常一并吞掉；事件写失败只记日志；`bridge.error` 的 `data` 有时是字符串有时是对象，且不带命令 id；`interrupt` 未先检查会话 | `DirectOpencodeApi.java:172-184`、`SandboxShim.java:58-76,155-169` | 只吞解析异常；统一 `bridge.error` 结构并带 `replyTo` |
| R18 | `createSession` 持有对象锁轮询并 `sleep` 最长 30 秒，期间阻塞其他方法，在 JDK 21 上还会钉住虚拟线程；`commit` 未同步而 `receive` 同步 | `HostBridge.java:31-59,107-113` | 改用 `ReentrantLock` 或把等待移出锁 |
| R19 | 零散问题：`recover()` 两个分支重复；目录中出现非数字名的 `.log` 会抛 `NumberFormatException`；三处各建一个 `JsonMapper`；`request` 在 `body == null` 时忽略 `method`；`Options.parse` 手写解析且 `args[++i]` 可能越界；POM 重复声明 `junit-jupiter-api` | `FileLog.java:60-71,281-284`、`DirectOpencodeApi.java:186-200`、`SandboxShim.java:187-208`、`pom.xml:30-34` | 顺手清理；参数解析交给 CLI 层的 picocli |
| R20 | 文档与构建登记不全。模块未进入 `devpulse-bom`，仓库指令的模块清单也未提及；README 英文部分明显比中文简略，不符合双语一致的约定 | `devpulse-bom/pom.xml`、`README.md` | 补齐登记；英文 README 与中文对齐 |
| R21 | 测试缺口正好落在上述风险上：没有覆盖 shim 重启、重复投递、不可解码记录、对端写入时打开通道、`createSession` 的错误与超时路径 | `src/test` | 按 test-on-touch，在修复 R1–R5 时各补一个最小用例 |

#### 建议顺序

1. R1、R3：会让通道永久卡死，且修复面小。
2. R2、R4、R5、R6：一起定下协议语义（关联 id、幂等、会话恢复、以帧序号为准），并同步修正 README。
3. R9、R12：权限审批链路的可靠性与安全性。
4. 其余按触碰顺序处理。

## English

See the [module README](../../devpulse-opencode/README.md) for usage.

### Position

```text
devpulse-opencode ──→ devpulse-server (OpencodeService) ──→ devpulse-cli (opencode subcommand)
```

The module depends only on Jackson 3 and slf4j-api, and on no other internal module. `devpulse-server` uses it to reach opencode; the CLI's `opencode sandbox` calls `SandboxShim.main` through the server's transitive dependency.

### Layers

Every class lives in the single package `io.github.devpulse.opencode.bridge`, which logically holds four layers:

| Layer | Classes | Responsibility |
|---|---|---|
| Log storage | `FileLog`, `CursorJournal`, `LogPosition`, `LogRecord`, `ReadBatch` | Single-writer segmented append-only log and consumer cursor |
| Channel protocol | `BridgeEnvelope`, `BridgeCodec`, `FileBridgeChannel` | JSON envelope; one log per direction and one cursor per role in each channel |
| opencode client | `OpencodeApi`, `DirectOpencodeApi` | The slice of the opencode HTTP/SSE API and its JDK `HttpClient` implementation |
| Roles | `HostBridge`, `SandboxShim` | The host writes commands and reads events; the sandbox reads commands, calls opencode, and writes events back |

### On-disk format

```text
<root>/sessions/<channel>/
  host-to-sandbox/<20-digit first sequence>.log
  sandbox-to-host/<20-digit first sequence>.log
  cursors/{HOST,SANDBOX}.cursor.log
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
| sandbox → host | `session.created`, `opencode.event`, `permission.result`, `bridge.error`, `pong` |

`HostBridge.createSession` writes `session.create` and polls for `session.created` (30 seconds). After creating the session, the shim starts a virtual thread that subscribes to opencode SSE and writes that session's events back as `opencode.event`. Both sides read a batch, handle it, then append the cursor, which gives at-least-once delivery.

### Review findings (2026-12-11)

Baseline commit `00a10a3`. The findings come from reading all of `devpulse-opencode` plus the call sites in `OpencodeService` and `OpencodeCommand`; no tests were run, nothing was reproduced, and nothing was checked against a real opencode server. This review proposes changes only and modifies no code.

#### P0: correctness and data loss

| ID | Problem | Location | Recommendation |
|---|---|---|---|
| R1 | The reader also "recovers" the peer's log. `FileBridgeChannel.open` calls `FileLog.open` for both directions, and `recover()` opens the inbound log for writing and truncates it to the last complete frame. If the peer is appending at that moment, the in-flight frame (or one just completed) is cut off while the peer's writer continues from its in-memory `position`, leaving a hole; the reader then stops at the bad frame forever. The window exists only while a channel is being opened, but the result is a permanently stuck channel. It also breaks the one-writer-per-direction premise and rules out read-only mounts for one direction | `FileBridgeChannel.java:42-45`, `FileLog.java:49-75` | Split out a read-only `FileLogReader`; the inbound side must not recover, create segments, or hold a write handle |
| R2 | The shim is unusable after a restart. `session` and the SSE follower are set up only while handling `session.create`, and both live in memory. After a restart the cursor is already past that command, so every later `prompt` fails with `create a session first` and SSE is never resubscribed. The README's claim that the shim resubscribes after a restart does not match the code. `eventSeq` also restarts from 0 | `SandboxShim.java:22-23,78-89,116-124` | Persist the channel-to-session binding (or recover it from each command's `session` field) and restore the follower on startup |
| R3 | Poison records. Jackson 3 parse failures and the `BridgeEnvelope` version check are unchecked exceptions, while the shim loop and the host poller catch only `IOException`. One undecodable record (for example a peer upgraded to `v=2`) makes the shim process exit and the host poller thread end silently; the cursor has not advanced, so a restart hits the same record | `FileBridgeChannel.java:78-81`, `SandboxShim.java:43-56`, `OpencodeService.java:276-300` | Isolate decode failures per record: log, report `bridge.error`, skip, and advance the cursor; give a clear error for an incompatible version |
| R4 | At-least-once delivery meets non-idempotent commands. The cursor is committed per batch, so a shim crash mid-batch replays the whole batch: `prompt` is sent to the model twice and `session.create` creates a second session. The envelope `id` is not used for deduplication. The README's claim that the host deduplicates by event seq is also untrue; `OpencodeService` renumbers events itself | `SandboxShim.java:46-50`, `OpencodeService.java:378-381` | Commit the cursor per record, or persist handled command ids on the shim; correct the README |
| R5 | `createSession` drops events and correlates nothing. Batches read while waiting are committed whole, so other events arriving with or before `session.created` are discarded; any `session.created` is accepted (possibly a stale one on a reused channel); `bridge.error` is ignored, so an unreachable opencode only surfaces as the 30-second timeout; and after the timeout the command stays in the log, so the shim later creates an orphan session | `HostBridge.java:31-59` | Carry `replyTo` (the command id) on events; consume only the matching reply and leave the rest to the normal poller; fail at once on the matching `bridge.error` |

#### P1: reliability, performance, and security

| ID | Problem | Location | Recommendation |
|---|---|---|---|
| R6 | The envelope `seq` is both racy and redundant. `incrementAndGet()` and `get()` are two steps, so the command thread and the SSE thread can mismatch `id` and `seq`, and numbering order can differ from append order. The log frame already carries a durable, monotonic `seq` that survives restarts, yet `receive()` discards it | `SandboxShim.java:155-165`, `FileBridgeChannel.java:78-82` | Drop the envelope `seq`, expose the frame `seq`/`timestamp` to consumers, and deduplicate on it |
| R7 | The cursor and the log only grow. Every `receive()` rescans the whole cursor file (one allocation and one `pread` per entry) at 10–20 polls per second, and each non-empty batch appends 32 bytes plus an fsync. Cost grows linearly with history in long sessions. Log segments have no retention or cleanup at all | `CursorJournal.java:58-88`, `FileBridgeChannel.java:72-74` | Cache the latest cursor in memory (this process is its only writer) and compact periodically; define retention and cleanup for segments |
| R8 | One fsync per event. Channels hard-code `syncEachAppend=true`, so streamed token events are flushed one by one, which is especially slow on shared mounts | `FileBridgeChannel.java:42-45`, `FileLog.java:95-97` | Flush the event direction in groups or on a timer; keep per-record sync for commands |
| R9 | An SSE disconnect loses events, and bridge mode cannot recover. The `after` argument of `follow` is ignored, so reconnects carry no resume position. Direct mode falls back on `refreshPermissions`, but the bridge protocol has no command to list permissions. One lost `permission.asked` leaves the session waiting for approval forever | `DirectOpencodeApi.java:125-170`, `OpencodeService.java:302-311` | Add a `permission.list` command; have the shim resync pending approvals after reconnecting; remove `after` or implement it |
| R10 | Commands never expire. A `prompt` or `interrupt` written while the shim is offline runs as-is when it comes back, possibly much later | `HostBridge.java:61-105` | Put a deadline in the envelope; the shim drops expired commands and reports them |
| R11 | Corruption is indistinguishable from waiting. On a CRC or sequence mismatch the reader simply stops, with no log line and no metric; when the cursor's segment is missing it silently jumps to the next one | `FileLog.java:118-125,177-191` | Tell an unfinished tail from mid-log corruption; report the latter instead of staying silent |
| R12 | The bridge root is a trust boundary with no protection. Directories get default permissions; any local user who can write there can forge `prompt` or `permission.reply` (including `always`), which bypasses approval. Prompts and events are kept in plaintext indefinitely. `--password` shows up in the process list, contradicting the README's environment-only guidance. Plain HTTP Basic to a non-loopback URL is not checked | `FileBridgeChannel.java:38-41`, `SandboxShim.java:187-208`, `DirectOpencodeApi.java:37-52` | Create directories as 0700 and document the threat model; remove `--password`; require HTTPS for non-loopback addresses |
| R13 | The opencode API contract is not pinned. Paths such as `/api/session` and `/api/event`, the event fields, and `OPENCODE_PASSWORD` are tested only against a hand-written fake, and no target opencode version is stated. This review did not verify them against a real server either | `DirectOpencodeApi.java`, `DirectOpencodeApiTest.java` | State the target opencode version in the docs and add an optional contract test against a real server |

#### P2: design and structure

| ID | Problem | Location | Recommendation |
|---|---|---|---|
| R14 | One package holds four layers and everything is `public`. `DirectOpencodeApi` has nothing to do with the bridge yet sits in the `bridge` package | Whole module | Split into `log`, `bridge`, and `client` packages; make storage types package-private |
| R15 | The two transports share no seam. `HostBridge` does not implement `OpencodeApi`, so `OpencodeService` branches on the mode in four places; `kind` is a string scattered across classes | `OpencodeService.java:113,144,162,193` | Provide a bridge-backed `OpencodeApi`; model commands and events with sealed types or enums |
| R16 | One shim process serves one channel, so each session needs a manually started shim in the sandbox with a matching channel id | `SandboxShim.java:31-41` | Let one shim watch the `sessions/` directory, or add a control channel |
| R17 | Errors are swallowed or shaped inconsistently. The catch-all in `emit` also swallows exceptions thrown by the consumer; a failed event write is only logged; `bridge.error` carries a string in one place and an object in another, and never the command id; `interrupt` does not check for a session first | `DirectOpencodeApi.java:172-184`, `SandboxShim.java:58-76,155-169` | Swallow parse failures only; give `bridge.error` one shape that includes `replyTo` |
| R18 | `createSession` polls and sleeps for up to 30 seconds while holding the object monitor, blocking the other methods and pinning the virtual thread on JDK 21; `commit` is unsynchronized while `receive` is synchronized | `HostBridge.java:31-59,107-113` | Use a `ReentrantLock` or move the wait outside the lock |
| R19 | Small items: the two branches in `recover()` are duplicates; a `.log` file with a non-numeric name throws `NumberFormatException`; three separate `JsonMapper` instances; `request` ignores `method` when `body == null`; `Options.parse` is hand-rolled and `args[++i]` can run past the end; the POM declares `junit-jupiter-api` redundantly | `FileLog.java:60-71,281-284`, `DirectOpencodeApi.java:186-200`, `SandboxShim.java:187-208`, `pom.xml:30-34` | Clean up in passing; leave argument parsing to picocli in the CLI layer |
| R20 | Documentation and build registration are incomplete. The module is not in `devpulse-bom` and is absent from the module lists in the repository instructions; the English half of the README is much shorter than the Chinese half, against the bilingual-consistency rule | `devpulse-bom/pom.xml`, `README.md` | Register the module; bring the English README in line with the Chinese one |
| R21 | The test gaps sit exactly on the risks above: nothing covers a shim restart, duplicate delivery, an undecodable record, opening a channel while the peer is writing, or the error and timeout paths of `createSession` | `src/test` | Following test-on-touch, add one minimal case with each fix for R1–R5 |

#### Suggested order

1. R1 and R3: they stall a channel permanently and the fixes are small.
2. R2, R4, R5, and R6: settle the protocol semantics together (correlation ids, idempotency, session recovery, frame sequence as the source of truth) and correct the README at the same time.
3. R9 and R12: reliability and security of the permission-approval path.
4. Handle the rest as the code is touched.
