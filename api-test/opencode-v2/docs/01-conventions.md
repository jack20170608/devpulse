# 01 · 通用约定

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

本文件描述所有接口共有的行为。具体资源见 sessions、events、permissions 等分类文档。

## Base URL 与进程模型

`opencode serve` 是前台 HTTP 服务，默认只绑定 loopback。推荐显式指定端口：

```bash
OPENCODE_PASSWORD='<your-password>' opencode serve --hostname 127.0.0.1 --port 4096
```

- Base URL：`http://127.0.0.1:4096`
- 所有 API 路径以 `/api` 开头；
- `/auth/connect/{code}` 是认证入口，不在 `/api` 下；
- `GET /api/info` 返回版本、pid、监听地址和 capabilities，适合做 readiness；
- 用 `GET /api/info` 做 readiness；OpenAPI 当前没有公开的 `/api/health`。

## 认证

HTTP Basic：

```http
Authorization: Basic base64("opencode:${OPENCODE_PASSWORD}")
```

- 用户名固定为 `opencode`；
- 密码来自 `OPENCODE_PASSWORD`；未设置时 `serve` 启动会生成并在终端打印；
- 401 的 body 是 `UnauthorizedErrorEncoded`，不是 HTML；
- 生产环境不要把密码写进脚本或进程参数，使用环境变量或 secret 注入。

## location：请求绑定哪个目录

OpenCode 是“多 location”服务。一个 location 通常对应一个工作目录，session、PTY、shell、VCS 等资源都归属于某个 location。

两种传法：

```http
GET /api/session?location[directory]=/workspace/project
```

```json
POST /api/session
{"title":"demo","location":{"directory":"/workspace/project"}}
```

- 省略 `location` 时使用服务默认目录；
- `location[directory]` 是对象参数的查询串写法，不是普通字符串参数；
- 大部分资源需要 location 才能解析；`LocationNotFoundError` 表示目录不可用或未被加载；
- 同一 location 内的资源才保证共享文件系统视图。

## 请求和响应格式

大多数 JSON 请求要求：

```http
Content-Type: application/json
Accept: application/json
```

响应不是统一 envelope：

| 形态 | 示例 | 说明 |
|---|---|---|
| 单对象 | `{"data": {...}}` | 大多数 create/get |
| 集合 | `{"data": [...], "cursor": {...}}` | session、message 分页 |
| location 集合 | `{"location": {...}, "data": [...]}` | fs、pty、shell 等 |
| 无内容 | `204` | delete、reply、wait |
| 错误 | `{"_tag":"...", "message":"..."}` | 扁平错误对象 |

常见错误 `_tag`：

| `_tag` | 含义 |
|---|---|
| `InvalidRequestError` | body/query 不合法 |
| `UnauthorizedError` | Basic 认证失败 |
| `SessionNotFoundError` | session 不存在 |
| `PermissionNotFoundError` | permission 已处理或不存在 |
| `LocationNotFoundError` | 目录不可用 |
| `FileNotFoundError` | 文件不存在 |
| `ConflictError` | 幂等键冲突或状态冲突 |
| `ServiceUnavailableError` | 依赖服务未就绪 |

不要把 HTTP 200 当成业务成功；要检查 `data`、`effect`、`decision` 等资源字段。

## 幂等性

- `POST /api/session` 可以带 `id`；重复提交同一 id 返回已有 session，而不是新建；
- `POST /api/session/{id}/prompt` 可以带消息 `id`；重复提交同一 id 返回原消息，不重复入队；把同一 id 用在其他 session 会 409；
- 其他写操作大多不是幂等；重试前先 GET 确认，或使用业务侧 request id。

## 分页

session 和 message 使用 opaque cursor：

```json
{"data": [...], "cursor": {"previous": "...", "next": "..."}}
```

- `cursor.next` 原样传回 `cursor` 参数；
- 不要自己计算 offset；
- 传了 cursor 后，部分过滤参数会被 cursor 内嵌的查询覆盖。

## SSE

`/api/event` 和部分 `/api/experimental/.../log` 返回 `text/event-stream`：

```text
data: {"id":"evt_...","type":"session.text.delta","data":{...}}

: heartbeat

```

- 事件以空行分隔；
- `data:` 后是 JSON；
- `: heartbeat` 是注释，可忽略；
- 连接可能因网络或服务重启断开；必须实现重连；
- 重连后不要假设历史事件会自动补齐：permission 用 list 接口，消息用 message 接口，session 状态用 session get。

## 超时和重试

- 普通 CRUD 建议 30s 超时；
- `prompt` 返回的是入队结果，不应等模型完成；
- `wait`、SSE、terminal/PTY connect 是长操作，需要更长超时；
- 对 5xx 使用指数退避；对 4xx 不要盲目重试；
- 写操作重试前先检查资源状态。

## 实验性

50 个 operation 带 `experimental` tag。实验接口的路径、字段和语义都可能变化；接入时固定 OpenCode 版本，并为本项目建立契约测试。
