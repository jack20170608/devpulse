# 03 · 事件流、日志与上下文

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

事件是 OpenCode 的实时观察面。UI、bridge、监控都应该以事件流为主，而不是轮询 message 作为唯一来源。

## 两类读取方式

| 方式 | 路径 | 特点 |
|---|---|---|
| 全局实时流 | `GET /api/event` | 所有 session 的事件，SSE；适合 UI 和 bridge |
| durable session log | `GET /api/experimental/session/{id}/log` | 带 `after` 水位；适合恢复与重放 |

**v2.5.1 实测注意**：durable log 可能只返回 `log.synced` 标记，不包含文本 delta。需要实时文本时必须订阅 `/api/event`，不能只依赖 session log。

## `/api/event` 事件结构

```json
{
  "id": "evt_...",
  "created": 1760000000000,
  "type": "session.text.delta",
  "data": {
    "sessionID": "ses_...",
    "assistantMessageID": "msg_...",
    "ordinal": 0,
    "delta": "OK"
  }
}
```

不是所有事件都有 `sessionID`：

- `server.connected`、部分 `project.updated` 是全局事件；
- 客户端应按 `data.sessionID` 过滤自己关心的 session；
- 事件可能带 `durable.aggregateID/seq/version`，用于 durable 恢复；
- permission 事件通常没有 durable 字段，必须用 pending 列表兜底。

## 常用事件类型

| 类型 | 含义 | 典型用途 |
|---|---|---|
| `server.connected` | SSE 建立 | 标记连接就绪 |
| `session.created` | session 创建 | 建立本地映射 |
| `session.inbox.enqueued` | 消息入队 | 显示 pending |
| `session.inbox.delivered` | 消息投递 | 开始执行 |
| `session.inbox.cancelled` | 入队取消 | 清理 pending |
| `session.execution.started` | 执行开始 | 置 running |
| `session.execution.succeeded` | 成功结束 | 置 idle/成功 |
| `session.execution.failed` | 失败结束 | 显示错误 |
| `session.execution.interrupted` | 中断结束 | 置 idle/中断 |
| `session.step.started` | 模型 step 开始 | 进度 |
| `session.text.delta` | 文本增量 | 流式输出 |
| `session.text.ended` | 文本结束 | 收尾 |
| `session.reasoning.*` | reasoning | 可折叠展示 |
| `session.tool.called/success/failed` | 工具调用 | 工具时间线 |
| `permission.asked` | 等待审批 | 弹审批 |
| `permission.replied` | 审批已处理 | 关闭审批 |
| `session.usage.updated` | token/费用 | 统计 |
| `session.idle` | 空闲 | 结束等待 |

事件字段以 OpenAPI schema 为准，不同版本可能新增 type。

## durable log 与恢复

```http
GET /api/experimental/session/{id}/log?after=42&follow=true
```

- `after` 是排他 aggregate seq；
- `follow=true` 保持连接；
- `log.synced` 表示读到了服务端水位；
- 断线后用最后处理的 seq 重连；
- 如果 log 只返回 synced，就用 `GET /message`、`GET /permission` 补齐最终状态。

## wait、统计、导出

- `POST /api/experimental/session/{id}/wait`：等待 agent 空闲；空闲时立即 204；
- `GET /api/experimental/session/stats`：按时间范围聚合 session、usage、工具可靠性；
- `GET /api/experimental/session/{id}/export?sanitize=true`：导出 transcript，可脱敏；
- `POST /api/experimental/session/import`：导入旧 transcript；
- `GET /api/experimental/session/{id}/context/raw|usage`：上下文索引和 token 构成；
- `GET/PUT/DELETE /instructions/entries`：session 级指令；
- `GET /terminal`、`GET /terminal/read`：最近终端输出。

## 客户端实现建议

1. 启动时先 `GET /api/session/{id}` 获取当前状态；
2. 建立 `/api/event`；
3. 按 `data.sessionID` 过滤；
4. 收到 `permission.asked` 后立即 `GET /permission` 同步 pending；
5. 断线重连后先刷新 permission 和 message，再继续接收；
6. UI 不要假设事件顺序跨 session 全局一致；每个 session 内按 `created`/持久 seq 排序。

## 完整事件类型

`/api/event?types=...` 可按事件类型过滤。当前 OpenAPI 枚举如下：

```text
location.shutdown
models-dev.refreshed
credential.updated
credential.switched
integration.updated
provider.updated
model.updated
agent.updated
session.created
session.agent.selected
session.model.selected
session.moved
session.renamed
session.metadata.updated
session.permissions
session.viewed
session.archived
session.unarchived
session.usage.updated
session.deleted
session.forked
session.inbox.delivered
session.inbox.enqueued
session.inbox.cancelled
session.inbox.delivery.changed
session.execution.started
session.execution.succeeded
session.execution.failed
session.execution.interrupted
session.instructions.updated
session.synthetic
session.skill.activated
session.shell.started
session.shell.ended
session.step.started
session.step.first-token
session.step.streamed
session.step.ended
session.step.failed
session.text.started
session.text.delta
session.text.ended
session.reasoning.started
session.reasoning.delta
session.reasoning.ended
session.tool.input.started
session.tool.input.delta
session.tool.input.ended
session.tool.called
session.tool.durable
session.tool.progress
session.tool.success
session.tool.failed
session.retry.scheduled
session.compaction.started
session.compaction.delta
session.compaction.ended
session.compaction.failed
session.revert.staged
session.revert.cleared
session.revert.committed
filesystem.changed
reference.updated
permission.asked
permission.replied
plugin.updated
project.updated
worktree.updated
worktree.resolved
command.updated
config.updated
skill.updated
pty.created
pty.updated
pty.exited
pty.deleted
persistent-pty.added
persistent-pty.removed
persistent-pty.updated
shell.created
shell.exited
shell.deleted
experimental.job.updated
form.created
form.replied
form.cancelled
websearch.updated
experimental.push.updated
artifact.updated
env_secret.updated
session.status
session.idle
tui.prompt.append
tui.command.execute
tui.toast.show
tui.session.select
installation.updated
installation.update-available
vcs.branch.updated
mcp.status.changed
mcp.resources.changed
experimental.mcp.event
```

新增版本可能增加 type；未知 type 应保留原始 JSON，不要丢弃。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/experimental/session/stats` | `experimental.session.stats` | Get session statistics |
| `POST` | `/api/experimental/session/import` | `experimental.session.import` | Import session |
| `GET` | `/api/experimental/session/{sessionID}/export` | `experimental.session.export` | Export session |
| `POST` | `/api/experimental/session/{sessionID}/skill` | `experimental.session.skill` | Activate skill |
| `POST` | `/api/experimental/session/{sessionID}/wait` | `experimental.session.wait` | Wait for session |
| `GET` | `/api/experimental/session/{sessionID}/context/usage` | `experimental.session.contextUsage` | Get session context usage |
| `GET` | `/api/experimental/session/{sessionID}/context/raw` | `experimental.session.contextRaw` | Get ordered raw session context index |
| `GET` | `/api/experimental/session/{sessionID}/instructions/entries` | `experimental.session.instructions.entry.list` | List instruction entries |
| `PUT` | `/api/experimental/session/{sessionID}/instructions/entries/{key}` | `experimental.session.instructions.entry.put` | Put instruction entry |
| `DELETE` | `/api/experimental/session/{sessionID}/instructions/entries/{key}` | `experimental.session.instructions.entry.remove` | Remove instruction entry |
| `GET` | `/api/experimental/session/{sessionID}/log` | `experimental.session.log` | Read the session log |
| `GET` | `/api/event` | `event.subscribe` | Subscribe to events |
| `GET` | `/api/experimental/session/{sessionID}/terminal/read` | `experimental.persistentPty.read` | Read the session's most recently controlled terminal |
| `GET` | `/api/experimental/session/{sessionID}/terminal` | `experimental.persistentPty.list` | experimental.persistentPty.list |
| `POST` | `/api/experimental/session/{sessionID}/terminal` | `experimental.persistentPty.create` | experimental.persistentPty.create |


