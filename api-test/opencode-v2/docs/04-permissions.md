# 04 · Permission 审批

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


OpenCode 在执行敏感工具前会创建 permission 请求。请求先以 `permission.asked` 事件出现，再通过 reply 接口决定是否执行。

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
  "message": "..."
}
```

`decision`：

| 值 | 含义 |
|---|---|
| `once` | 只允许这次 |
| `always` | 允许并保存规则 |
| `reject` | 拒绝，可带 message |

## 审批流程

```text
agent -> permission.asked event
host -> GET /api/session/{id}/permission
host -> POST /api/session/{id}/permission/{requestID}/reply
     {"decision":"once","message":null}
```

成功返回 `204`；请求已过期/已处理返回 `404 PermissionNotFoundError`。

## 保存的权限

`GET /api/permission/saved` 列已保存规则；`PATCH` 修改 action/resource；`DELETE` 删除。`always` 决策会写保存规则，下一次匹配时可能不再询问。

## 审批策略

- 拒绝时给出 `message`，让 agent 知道原因；
- `once` 是默认安全选择；
- `always` 只对确定安全的 action/resource 使用；
- host 应保留原始 `resources` 展示，不要仅显示摘要；
- 审批必须按 `requestID` 幂等，重复 reply 要处理 404。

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


