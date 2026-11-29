# HTTP requests (IntelliJ) | HTTP 请求

[中文](#中文) | [English](#english)

## 中文

这些 `.http` 文件跟踪 devpulse server API 的实际用法，可用 IntelliJ HTTP Client 或 VS Code REST Client 打开。

### 准备

1. 启动服务端：
   ```bash
   devpulse server start
   ```
   用 `devpulse server status` 查看端口。
2. 修改 `http-client.env.json`：
   - `host`：实际端口，默认 `http://127.0.0.1:12580`；
   - `workspace`：一个真实存在的项目目录（服务端要求绝对路径）；
   - `workflowId`：示例 workflow 的 id，默认 `http-demo`。
3. 在编辑器右上角选择 `dev` 环境。

### 文件

| 文件 | 内容 |
|---|---|
| `health.http` | `/api/health`、`/api/doctor`、无凭证 401 |
| `workflows.http` | 列表、head、revision、创建（`If-None-Match: *`）、更新（`If-Match`）、缺前置条件 428 |
| `openapi.http` | `/openapi.json`、`/openapi.html` |
| `auth.http` | 无凭证、自动取 token 并种 Cookie、Cookie 访问 |

### 认证

- API 请求用 `X-Devpulse-Client: {{client}}`，值任意非空；
- `/openapi.*` 只做 Host 校验，不需要凭证；
- token 流程：直接运行 `auth.http`，先请求 `GET /api/session/token`（需要 `X-Devpulse-Client`）。该响应会同时种下 `devpulse_session`，后续请求由 IntelliJ 的 cookie jar 自动认证；不要把 token 存进 `http-client.env.json`，IDE 可能会把全局变量持久化到该文件。端点只接受回环对端，响应 `Cache-Control: no-store`；同机其他用户仍可能拿到 token，这是本机工具的已知边界。

### 注意

- `workflows.http` 的创建请求在 workflow 已存在时返回 `412`；这是预期结果；
- 更新前先运行一次“read the current head”捕获 ETag；
- 这些文件是人工调试/用法跟踪，不是 CI 契约测试；CI 仍由 JUnit 覆盖。

## English

These `.http` files track how the devpulse server API is used. Open them with IntelliJ HTTP Client or VS Code REST Client.

### Setup

1. Start the server:
   ```bash
   devpulse server start
   ```
   Use `devpulse server status` for the port.
2. Edit `http-client.env.json`:
   - `host`: the actual port, default `http://127.0.0.1:12580`;
   - `workspace`: a real workspace directory (the server requires an absolute path);
   - `workflowId`: the demo workflow id, default `http-demo`.
3. Select the `dev` environment in the editor.

### Files

| File | Contents |
|---|---|
| `health.http` | `/api/health`, `/api/doctor`, and the 401 without credentials |
| `workflows.http` | list, head, revisions, create (`If-None-Match: *`), update (`If-Match`), 428 without a precondition |
| `openapi.http` | `/openapi.json` and `/openapi.html` |
| `auth.http` | no credentials, automatic token fetch with cookie, cookie-only access |

### Authentication

- API requests use `X-Devpulse-Client: {{client}}`; any non-blank value works;
- `/openapi.*` only checks `Host` and needs no credentials;
- token flow: run `auth.http`; it first calls `GET /api/session/token` (requires `X-Devpulse-Client`). That response also sets `devpulse_session`, so IntelliJ's cookie jar authenticates the rest of the file; do not copy the token into `http-client.env.json`, because the IDE may persist global variables there. The endpoint only accepts loopback peers and answers `Cache-Control: no-store`; another local user can still read the token, which is the accepted boundary for this local tool.

### Notes

- The create request in `workflows.http` returns `412` when the workflow already exists; that is expected;
- Run “read the current head” before the update so the ETag is captured;
- These files are for manual use and usage tracking, not CI contract tests; JUnit still owns CI.
