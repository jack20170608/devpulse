# 02 · Sessions 与消息

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

Session 是 OpenCode 的核心执行单元。一个 session 绑定 location、agent、model 和消息历史。理解它的关键是：

> **prompt 返回 200 只表示消息已入队，不表示模型已经回答。**

## Session 模型

`Session.Info` 主要字段：

| 字段 | 含义 |
|---|---|
| `id` | `ses_...` |
| `title` | 显示标题 |
| `parentID` | 子 session 的父 session |
| `location.directory` | 绑定的工作目录 |
| `agent` | 当前 agent id |
| `model` | `providerID` + model id |
| `time.created/updated/busy/idle` | 时间戳 |
| `outcome` | succeeded/failed/interrupted |
| `tokens`、`cost` | 累计用量 |
| `permissions` | session 级规则 |
| `revert` | 当前 staged revert 状态 |

## 生命周期

```text
create
  -> prompt (resume=true)
    -> session.inbox.enqueued
    -> session.execution.started
    -> session.step.* / session.text.* / session.tool.*
    -> session.execution.succeeded | failed | interrupted
    -> idle
  -> message list / export / delete
```

`resume=false` 只入队，不启动执行；这适合预先准备消息或测试 inbox。`delivery` 决定消息如何插入：

| delivery | 行为 |
|---|---|
| `steer` | 在下一个模型 step 前插入，即使 agent 正在工作 |
| `queue` | 等当前工作结束后再投递 |

## 创建、查询、更新、删除

```http
POST /api/session
Content-Type: application/json

{"title":"demo","agent":"build","model":{"providerID":"deepseek","id":"deepseek-flash"},
 "location":{"directory":"/workspace/project"}}
```

- `id` 可选；带 id 的重试是幂等的；
- `parentID` 创建子 session，子 session 完成后把最后一条回复作为 `<background-result>` 唤醒父 session；
- `PATCH /api/session/{id}` 可改 `title`、`metadata`、`permissions`、`archived`；
- `DELETE` 删除 session；归档用 `PATCH archived=true/false`，不是删除。

IDEA HTTP Client 可以在创建响应里直接解析并赋值，后续不再写长 JSONPath：

```http
> {%
    client.test("session created", function() {
        client.assert(response.status === 200 || response.status === 201,
            "expected HTTP 200/201, got " + response.status);
        var body = typeof response.body === "string" ? JSON.parse(response.body) : response.body;
        client.assert(body && body.data && body.data.id, "response missing data.id");
        client.global.set("session_id", body.data.id);
    });
%}
```

之后使用 `{{session_id}}`。创建请求必须先运行，否则后续变量为空。

## prompt 与 inbox

```http
POST /api/session/{id}/prompt
Content-Type: application/json

{"id":"msg_optional","text":"fix the login bug","delivery":"steer","resume":true}
```

- `text`：必填；
- `files`：`file:`/`data:` URI 附件，最多 20 MB，支持目录和文本行范围；
- `agents`、`skills`：把 agent/skill 作为附件带入该消息；
- `metadata`：不发送给模型，只存入消息；
- `id`：消息幂等键；
- `resume=false`：只入队。

相关接口：

- `GET /api/session/{id}/inbox`：待投递队列；
- `PATCH /api/session/{id}/inbox/{inboxID}`：修改投递参数；
- `DELETE /api/session/{id}/inbox/{inboxID}`：取消待投递项；
- `GET /api/session/{id}/message`：历史消息，支持 `type`、`order`、`limit`、`cursor`；
- `GET /api/session/{id}/message/{messageID}`：单条消息。

## 解读一条 assistant 消息

`GET /api/session/{id}/message` 返回的消息数组里会混合 user、assistant、idle、tool 等类型。下面是一条真实的短回答：

```json
{
  "id": "msg_2652e59e700184iTtj2qjXsh2S",
  "time": {
    "created": 1796993866220,
    "firstToken": 1796993866737,
    "streamed": 1796993866751,
    "completed": 1796993866842
  },
  "type": "assistant",
  "agent": "build",
  "model": {"id": "deepseek-flash", "providerID": "deepseek"},
  "content": [{"type": "text", "text": "OK"}],
  "snapshot": {
    "start": "e183f2ffdc49ea5df361a05b39391a60ff96189b",
    "end": "e183f2ffdc49ea5df361a05b39391a60ff96189b",
    "files": []
  },
  "finish": "stop",
  "rawFinish": "stop",
  "cost": 0.000056117999999999994,
  "tokens": {
    "input": 169,
    "output": 2,
    "reasoning": 0,
    "cache": {"read": 9856, "write": 0}
  }
}
```

### 身份

- `type: assistant`：这是模型回答，不是用户输入、工具结果或 idle 标记；
- `agent: build`：本次由 `build` agent 执行；
- `model`：DeepSeek provider 的 `deepseek-flash`；
- `id`：这条 assistant 消息的唯一 ID，可用于 `GET .../message/{messageID}`。

### 时间线

`time` 是 epoch 毫秒：

| 字段 | 含义 | 本例 |
|---|---|---|
| `created` | 消息创建 | `1796993866220` |
| `firstToken` | 首个 token 到达 | `+517ms` |
| `streamed` | 开始流式输出 | 距 firstToken `+14ms` |
| `completed` | 回答完成 | 总耗时约 `622ms` |

`firstToken` 是体验指标，`completed` 才是真正完成。`prompt` 返回时通常只有 `created`，后续字段会随着执行更新。

### 内容与结束原因

- `content` 是数组，一个 assistant 消息可以由多个 part 组成；
- 本例只有一个 `{"type":"text","text":"OK"}`；
- 工具调用通常会产生 tool 类型的 part/事件；
- `finish: stop` 表示自然结束；工具调用可能是 `tool-calls`，长度截断可能是 `length`；
- `rawFinish` 是 provider 返回的原始原因，通常与 `finish` 一致。

### 工作区快照

```json
"snapshot": {
  "start": "e183f2ff...",
  "end": "e183f2ff...",
  "files": []
}
```

- `start` 和 `end` 相同、`files` 为空：这一轮没有修改工作区；
- 如果 agent 改了文件，通常能看到不同的 start/end 或非空 files；
- `snapshot` 不是消息 ID，也不代表一次 git commit；它是工作区状态标识。

### 成本和 token

`cost` 通常以 USD 计。本例约 **$0.000056**。

```json
"tokens": {
  "input": 169,
  "output": 2,
  "reasoning": 0,
  "cache": {"read": 9856, "write": 0}
}
```

- `output: 2`：模型只生成了 `OK`，约 2 token；
- `input: 169`：非缓存输入 token；
- `cache.read: 9856`：从 prompt cache 命中的 token，通常是 system prompt/上下文；
- `cache.write: 0`：没有写入新的缓存；
- `reasoning: 0`：没有 reasoning token；
- 该请求的输入总量通常接近 `169 + 9856 = 10025` token，其中大部分来自缓存，所以成本低、首 token 快。

### 在 lifecycle 测试里意味着什么

如果这是 `"Reply with exactly OK. Do not use tools."` 的结果，说明：

```text
session 创建成功
prompt 已入队并执行
模型返回 OK
没有工具调用
没有文件修改
session 正常完成
```

随后 message list 中通常还会看到 user 消息和 `type: idle` 标记；assistant 消息本身只代表这一轮模型回答。

## 执行控制

| 接口 | 用途 |
|---|---|
| `POST /api/session/{id}/interrupt?resume=false` | 中断当前执行；空闲时 no-op；`resume=true` 继续处理 pending steer/control |
| `POST /api/session/{id}/background` | 把阻塞的前台工具移到后台观察 |
| `POST /api/session/{id}/compact` | 压缩历史，减少上下文 |
| `POST /api/session/{id}/shell` | 在 session 工作目录运行 shell 命令 |
| `POST /api/session/{id}/synthetic` | 插入系统/合成消息 |
| `POST /api/session/{id}/view` | 上报 viewed/idle 状态 |
| `POST /api/session/{id}/generate` | 基于当前上下文生成文本 |

## fork、move、agent、model

- `POST /fork`：复制历史到子 session，可在指定 message 前 fork；
- `POST /move`：把 session 迁到另一个 location，必须提供 `directory`；
- `POST /agent`、`POST /model`：从下一次模型调用起切换 agent/model，不重写历史；
- `GET /api/session/active`：当前正在执行的 session。

## revert：回滚文件与消息边界

```text
POST /revert/stage  {"messageID":"msg_...", "files":true}
POST /revert/commit
DELETE /revert
```

- `stage` 只暂存回滚边界，不立即执行；
- `commit` 应用暂存回滚；
- `DELETE` 清除暂存状态；
- `files=false` 只回滚消息，不动文件。

## 其他 session 子资源

- `GET /context`：当前上下文；
- `GET /diff`：session turn 的文件差异；
- `PUT /environment`：设置 `variables` 环境变量；
- `GET/POST /form`、`POST /form/{id}/reply`：结构化交互表单；
- `POST /command`：运行 slash command；
- `POST /shell`：session 作用域 shell。

## 并发和错误处理

- 同一 session 的 prompt 是串行投递语义；不同 session 可并发；
- 同一消息 id 重复提交是幂等的；不同 session 复用同一 id 会 409；
- session 不存在返回 `SessionNotFoundError`；
- location 无效返回 `LocationNotFoundError`；
- 中断后不要假设没有副作用；已执行的工具调用可能已经改变文件。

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


