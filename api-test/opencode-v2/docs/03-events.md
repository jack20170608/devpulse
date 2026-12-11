# 03 · 事件流、日志与上下文

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


## 实时事件：`GET /api/event`

这是驱动 UI 和 bridge 的推荐入口。返回 SSE，事件体形如：

```json
{"id":"evt_...","created":1760000000000,"type":"session.text.delta",
 "data":{"sessionID":"ses_...","assistantMessageID":"msg_...","ordinal":0,"delta":"OK"}}
```

常用 type：

| type | 含义 |
|---|---|
| `server.connected` | 连接建立 |
| `session.created` | session 创建 |
| `session.inbox.enqueued/delivered` | 消息入队/投递 |
| `session.execution.started/succeeded/failed/interrupted` | 执行状态 |
| `session.step.*` | 模型 step |
| `session.text.delta/ended` | 文本增量 |
| `session.reasoning.*` | reasoning |
| `session.tool.*` | 工具调用 |
| `permission.asked/replied` | 权限请求 |
| `session.usage.updated` | token/费用 |
| `log.synced` | durable log 已同步 |

`data.sessionID` 可用于多 session 过滤；没有 sessionID 的是全局事件。

## durable log：`/api/experimental/session/{id}/log`

```http
GET /api/experimental/session/{id}/log?after=0&follow=true
```

- `after` 是排他聚合序号；
- `follow=true` 保持流；
- `log.synced` 表示已追上水位，不代表全部历史事件都被重新发送。

**v2.5.1 实测注意**：该接口可能只发送 `log.synced` 标记，不包含文本 delta；需要实时输出时使用 `/api/event`。如果只依赖 durable log，应在目标版本上做契约测试。

## 等待和批量操作

- `POST /api/experimental/session/{id}/wait`：等待当前 agent 空闲，返回 204；
- `GET /api/experimental/session/stats`：聚合统计；
- `POST /api/experimental/session/import`：导入 transcript；
- `GET /api/experimental/session/{id}/export`：导出 transcript；
- `/context/raw`、`/context/usage`：上下文构成与 token 使用；
- `/instructions/entries`：session 级指令；
- `/skill`、`/terminal`：session 级技能和终端。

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


