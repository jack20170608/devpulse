# OpenCode V2 HTTP Client 测试

[API 文档](docs/README.md)

## 配置

在 IDEA 中打开本目录，选择 `local` environment：

- `http-client.env.json`：公开变量 `opencode_host`、`opencode_directory`
- `http-client.private.env.json`：被 `.gitignore` 忽略，保存 `opencode_auth`

`opencode_auth` 生成方式：

```bash
printf 'opencode:%s' '<OPENCODE_PASSWORD>' | base64
```

不要把 private env 提交到仓库，也不要直接写进 `.http` 文件。

## 文件

| 文件 | 分类 |
|---|---|
| `01-conventions.http` | info、location、config、shell |
| `02-sessions.http` | session 生命周期、prompt（默认只入队）、消息 |
| `03-events.http` | 实时事件、durable log、wait、stats、context |
| `04-permissions.http` | pending 列表、permission reply、saved |
| `05-files-pty-shell.http` | fs、PTY、shell、VCS |
| `06-catalog-integrations.http` | agent/model/provider、MCP、plugin、credential |
| `07-platform-experimental.http` | automation、artifacts、machine、usage 等实验接口 |

## 创建 session 后解析 ID

`02-sessions.http`、`03-events.http`、`04-permissions.http` 都在创建 session 后用响应处理器解析 `data.id`，写入全局变量：

```http
# @name create_session
POST {{opencode_host}}/api/session
Authorization: {{opencode_auth}}
Content-Type: application/json

{
  "title": "http-client demo {{$timestamp}}",
  "location": {"directory": "{{opencode_directory}}"}
}

> {%
    client.test("session created", function() {
        client.assert(response.status === 200 || response.status === 201,
            "expected HTTP 200/201, got " + response.status);
        var body = typeof response.body === "string" ? JSON.parse(response.body) : response.body;
        client.assert(body && body.data && body.data.id, "response missing data.id");
        client.global.set("session_id", body.data.id);
        client.global.set("session_title", body.data.title || "");
    });
%}
```

后续请求直接写：

```http
GET {{opencode_host}}/api/session/{{session_id}}
Authorization: {{opencode_auth}}
```

要点：

- `response.body` 在 JSON 响应下已经是对象；兼容字符串的分支是防御性写法；
- `client.global.set` 的变量在当前文件后续请求可用，也可跨文件复用，但每个文件创建时会覆盖它；
- 先运行创建请求，再运行使用 `{{session_id}}` 的请求；
- 如果 session 创建失败，处理器会先断言失败，不会把空 id 带到后续请求；
- 每个分类文件会重新创建并覆盖 `session_id`，不要跨文件混用旧值。

## 安全默认

- `02` 的 prompt 使用 `"resume": false`，只入队，不调用模型；
- 真实模型调用、创建 automation、写 secret、push 设置等有副作用请求都注释掉了；
- PTY/SHELL 请求会创建本地进程，但同一文件末尾会 DELETE 清理；
- `/api/event` 是长连接，IDEA 里可能一直等待；用文件里给出的 `curl --max-time 5` 或在终端执行。

## 顺序

每个文件可以单独运行。带 `{{xxx.response.body...}}` 引用的请求依赖同文件里前面的 `# @name` 请求；按文件中的编号顺序执行。运行前先执行 `01` 确认服务、认证和目录可用。
