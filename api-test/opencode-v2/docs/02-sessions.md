# 02 · Sessions 与消息

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


Session 是 OpenCode 的核心执行单元。一个 session 绑定一个 location、agent、model 和消息历史；prompt 只是把用户消息放入 inbox 并触发执行，**返回 200 不代表回答完成**。

## 生命周期

```text
create -> prompt/enqueue -> execution.started -> text/tool events
       -> execution.succeeded/failed/interrupted -> idle
       -> message list / export
```

- 用 `/api/event` 或 message 接口获取结果；
- `prompt` 的 `delivery=steer` 可在当前 step 前插入，`queue` 等当前工作结束；
- `resume=false` 只入队，不启动执行；
- `POST /api/session/{id}/interrupt?resume=false` 中断当前执行；
- `fork` 复制历史到子 session；`move` 切换 location；`revert` 回滚文件/消息边界。

## 关键请求

```json
POST /api/session
{"title":"demo","agent":"build","model":{"providerID":"deepseek","id":"deepseek-flash"},
 "location":{"directory":"/workspace"}}
```

```json
POST /api/session/{id}/prompt
{"id":"msg_optional_for_idempotency","text":"fix the login bug",
 "delivery":"steer","resume":true}
```

```json
POST /api/session/{id}/interrupt?resume=false
```

## 消息和 inbox

- `GET /api/session/{id}/message`：分页历史，支持 `type`、`order`、`cursor`；
- `GET /api/session/{id}/message/{messageID}`：单条消息；
- `GET /api/session/{id}/inbox`：待投递队列；
- `DELETE /api/session/{id}/inbox/{inboxID}`：取消待投递项；
- `POST /api/session/{id}/compact`：压缩历史；
- `POST /api/session/{id}/background`：把阻塞工具移到后台。

## 子资源

`context`、`diff`、`environment`、`view`、`generate`、`shell`、`form` 都是 session 作用域资源，分别用于上下文、文件差异、环境变量、视图、生成动作、shell 命令和交互表单。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/session` | `session.list` | List sessions |
| `POST` | `/api/session` | `session.create` | Create session |
| `GET` | `/api/session/active` | `session.active` | List active sessions |
| `GET` | `/api/session/{sessionID}` | `session.get` | Get session |
| `DELETE` | `/api/session/{sessionID}` | `session.remove` | Delete session |
| `PATCH` | `/api/session/{sessionID}` | `session.update` | Update session |
| `POST` | `/api/session/{sessionID}/fork` | `session.fork` | Fork session |
| `POST` | `/api/session/{sessionID}/agent` | `session.switchAgent` | Switch session agent |
| `POST` | `/api/session/{sessionID}/model` | `session.switchModel` | Switch session model |
| `POST` | `/api/session/{sessionID}/move` | `session.move` | Move session |
| `POST` | `/api/session/{sessionID}/prompt` | `session.prompt` | Send message |
| `POST` | `/api/session/{sessionID}/command` | `session.command` | Run command |
| `POST` | `/api/session/{sessionID}/synthetic` | `session.synthetic` | Add synthetic message |
| `POST` | `/api/session/{sessionID}/shell` | `session.shell` | Run shell command |
| `POST` | `/api/session/{sessionID}/compact` | `session.compact` | Compact session |
| `POST` | `/api/session/{sessionID}/revert/stage` | `session.revert.stage` | Stage session revert |
| `DELETE` | `/api/session/{sessionID}/revert` | `session.revert.clear` | Clear staged revert |
| `POST` | `/api/session/{sessionID}/revert/commit` | `session.revert.commit` | Commit staged revert |
| `GET` | `/api/session/{sessionID}/context` | `session.context` | Get session context |
| `GET` | `/api/session/{sessionID}/diff` | `session.diff` | Diff session turns |
| `GET` | `/api/session/{sessionID}/inbox` | `session.inbox.list` | List session inbox |
| `DELETE` | `/api/session/{sessionID}/inbox/{inboxID}` | `session.inbox.cancel` | Cancel inbox input |
| `PATCH` | `/api/session/{sessionID}/inbox/{inboxID}` | `session.inbox.update` | Update inbox item |
| `POST` | `/api/session/{sessionID}/generate` | `session.generate` | Generate text from session context |
| `POST` | `/api/session/{sessionID}/interrupt` | `session.interrupt` | Interrupt session execution |
| `POST` | `/api/session/{sessionID}/background` | `session.background` | Background blocking session tools |
| `GET` | `/api/session/{sessionID}/message/{messageID}` | `session.message.get` | Get session message |
| `GET` | `/api/session/{sessionID}/form` | `session.form.list` | List session forms |
| `POST` | `/api/session/{sessionID}/form` | `session.form.create` | Create session form |
| `GET` | `/api/session/{sessionID}/form/{formID}` | `session.form.get` | Get session form |
| `DELETE` | `/api/session/{sessionID}/form/{formID}` | `session.form.cancel` | Cancel form |
| `POST` | `/api/session/{sessionID}/form/{formID}/reply` | `session.form.reply` | Reply to form |
| `PUT` | `/api/session/{sessionID}/environment` | `session.environment` | Set session environment |
| `POST` | `/api/session/{sessionID}/view` | `session.view` | View session |
| `GET` | `/api/session/{sessionID}/message` | `session.message.list` | Get session messages |


