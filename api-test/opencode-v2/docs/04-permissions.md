# 04 · Permission 审批

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

Permission 是 OpenCode 工具执行的安全闸门。一次审批由“请求 → 待处理 → 回复 → 事件确认”组成；宿主必须按 `requestID` 幂等处理。

## 数据模型

```json
{
  "id": "per_...",
  "sessionID": "ses_...",
  "action": "bash",
  "resources": ["rm -rf build"],
  "save": ["bash"],
  "metadata": {},
  "source": {"type":"tool","messageID":"msg_...","id":"..."},
  "message": "optional explanation"
}
```

| 字段 | 含义 |
|---|---|
| `id` | `per_...`，审批主键 |
| `sessionID` | 所属 session |
| `action` | 工具/动作类别，例如 `bash` |
| `resources` | 具体资源或命令，必须原样展示 |
| `save` | 可保存的规则资源 |
| `source` | 触发来源，通常是 tool + messageID |
| `message` | 请求附带说明 |

`Permission.Effect`：`allow` / `deny` / `ask`。`Permission.Reply`：`once` / `always` / `reject`。

## 状态机

```text
created -> asked -> pending_host
                    -> approved(once) -> replied
                    -> approved(always) -> replied + saved rule
                    -> rejected -> replied
                    -> expired/not found -> 404
```

- 请求先由 `permission.asked` 事件出现；
- 宿主的 pending 列表来自 `GET /api/session/{id}/permission` 或 `GET /api/permission/request`；
- 回复成功返回 204；
- 请求已被处理或过期返回 `404 PermissionNotFoundError`；
- 重复回复同一 requestID 应按 404/幂等处理，不要报致命错误；
- `always` 会写 saved permission，后续同 action/resource 可能不再询问。

## 审批接口

```http
GET /api/session/{id}/permission
GET /api/session/{id}/permission/{requestID}
POST /api/session/{id}/permission/{requestID}/reply
{"decision":"once","message":null}
```

`POST /api/session/{id}/permission` 可以手工创建请求；它的响应是 `{data:{id,effect}}`，`effect=ask` 时才进入 pending。这个接口适合测试审批链路，不是真实 agent 的正常入口。

手工测试时要注意：默认规则可能直接 `allow`/`deny`。先通过 `PATCH /api/session/{id}` 设置 session 级规则，让目标 action 进入 `ask`：

```json
{"permissions":[{"action":"bash","resource":"*","effect":"ask"}]}
```

然后创建 permission，pending 列表才会出现；回复 `once` 后 pending 清空，再 GET 该 request 应返回 404。这个完整链路已在 `04-permissions.http` 中实现。

## saved permissions

- `GET /api/permission/saved`：列出保存规则；
- `PATCH /api/permission/saved/{id}`：修改 action/resource；
- `DELETE /api/permission/saved/{id}`：删除。

`always` 只应在确定安全的 action/resource 上使用；把 `resources` 展示成完整命令行/路径，不要只显示摘要。

## 事件与恢复

- `permission.asked`：新请求；
- `permission.replied`：审批已处理；
- SSE 断线可能丢掉 `permission.asked`，重连后必须重新拉 pending；
- 宿主离线时建议设置审批 TTL，过期自动 reject，避免 agent 永久挂起；
- 审批状态只以 requestID 为准，不要用数组下标做持久关联。

## 安全边界

- `resources` 是安全决策的一部分，不能截断或改写；
- `always` 会持久化规则，必须二次确认；
- bridge 场景下，文件通道的写入者可伪造 reply；不可信 sandbox 需要命令签名或隔离；
- 审批 UI 应展示 action、完整 resources、source message 和风险说明。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/permission/request` | `permission.request.list` | List pending permission requests |
| `GET` | `/api/permission/saved` | `permission.saved.list` | List saved permissions |
| `PATCH` | `/api/permission/saved/{id}` | `permission.saved.update` | Update saved permission |
| `DELETE` | `/api/permission/saved/{id}` | `permission.saved.remove` | Remove saved permission |
| `POST` | `/api/session/{sessionID}/permission` | `session.permission.create` | Create permission request |
| `GET` | `/api/session/{sessionID}/permission` | `session.permission.list` | List session permission requests |
| `GET` | `/api/session/{sessionID}/permission/{requestID}` | `session.permission.get` | Get permission request |
| `POST` | `/api/session/{sessionID}/permission/{requestID}/reply` | `session.permission.reply` | Reply to pending permission request |


