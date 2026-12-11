# 01 · 通用约定

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


## Base URL

`opencode serve` 默认只监听 loopback。显式指定端口：

```bash
OPENCODE_PASSWORD='<your-password>' opencode serve --hostname 127.0.0.1 --port 4096
```

Base URL 之后所有路径以 `/api` 开头；`/auth/connect/{code}` 是例外。

## 认证

HTTP Basic：

```http
Authorization: Basic base64("opencode:${OPENCODE_PASSWORD}")
```

用户名固定 `opencode`，密码来自 `OPENCODE_PASSWORD` 或服务启动时输出。未认证返回 `401 UnauthorizedError`。

## location

很多路由接受 `location[directory]` 查询参数，用来把请求绑定到某个目录。缺省使用服务器默认 location：

```http
GET /api/session?location[directory]=/workspace/project
```

创建 session 时也可以传 body：

```json
{"title":"demo","location":{"directory":"/workspace/project"}}
```

## 响应形态

- 单对象：`{"data": {...}}`
- 集合：`{"data": [...], "cursor": {"previous": ..., "next": ...}}`，或无 cursor 的 `{"location":..., "data":[...]}`
- 无内容：`204`
- 错误：`{ "_tag": "InvalidRequestError", "message": "...", "kind": ..., "field": ... }`

错误不是统一的 `error` 包装；应按 `_tag` 分类，不要只依赖 HTTP status。

## SSE

`/api/event` 和部分 `/api/experimental/.../log` 返回 `text/event-stream`：

```text
data: {"id":"evt_...","type":"session.text.delta","data":{...}}

: heartbeat

```

- 每个 `data:` 是一段 JSON；以空行分隔事件；
- `: heartbeat` 是注释，可忽略；
- 断线重连时要重新同步状态（permission 用 list 接口，message 用 message 接口）。

## 分页

session 和 message 接口使用 opaque cursor：

```json
{"cursor":{"previous":"...","next":"..."}}
```

把 `cursor.next` 原样传回 `cursor` 参数，不要自己拼接。

## 版本和实验性

- 规范是 OpenAPI 3.1，operationId 可直接用于生成客户端；
- 50 个 operation 带 `experimental` tag；
- `/api/experimental/session/{id}/log`、terminal、persistent PTY、automation、space、machine 等属于实验接口；
- 本文以 `opencode v2.5.1` 为实测基线。


