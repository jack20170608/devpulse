# HTTP requests (IntelliJ) | HTTP 请求

[中文](#中文) | [English](#english)

## 中文

这些 `.http` 文件跟踪 devpulse server API 的实际用法，使用 IntelliJ HTTP Client 运行其中的断言脚本。

### 准备

1. 启动服务端：
   ```bash
   devpulse server start
   ```
   用 `devpulse server status` 查看端口。
2. 修改 `http-client.env.json`：
   - `host`：实际端口，默认 `http://127.0.0.1:12580`；
   - `workspace`：服务端本机真实存在的项目目录，必须使用绝对路径；
   - `workflowId`：示例 workflow 的 id，默认 `http-demo`。
3. 打开此目录下的请求文件，并在编辑器中选择此目录的 `dev` 环境。

### 文件

| 文件 | 内容 |
|---|---|
| `health.http` | `/api/health`、`/api/doctor`、无凭证 401 |
| `workflows.http` | 文件列表、读取、创建（`If-None-Match: *`）、更新（`If-Match`）、缺前置条件 428 |
| `workflow-examples.http` | 提交两个示例，检查运行、流式日志和重试计划，验证长驻服务已就绪并已清理 |
| `openapi.http` | `/openapi.json`、`/openapi.html` |
| `auth.http` | 无凭证、自动取 token 并种 Cookie、Cookie 访问 |

### 认证

- API 请求用 `X-Devpulse-Client: {{client}}`，值任意非空；
- `/openapi.*` 只做 Host 校验，不需要凭证；
- token 流程：直接运行 `auth.http`，先请求 `GET /api/session/token`（需要 `X-Devpulse-Client`）。该响应会同时种下 `devpulse_session`，后续请求由 IntelliJ 的 cookie jar 自动认证；不要把 token 存进 `http-client.env.json`，IDE 可能会把全局变量持久化到该文件。端点只接受回环对端，响应 `Cache-Control: no-store`；同机其他用户仍可能拿到 token，这是本机工具的已知边界。

### 注意

- `workflows.http` 的创建请求在 workflow 已存在时返回 `412`；这是预期结果；
- 请求会创建或修改工作区 `.workflow/` 中的真实文件；请使用隔离工作区；
- 更新前先运行一次“read the current file”捕获 ETag；
- 修改 `workflow-examples.http` 顶部的路径：`workflowDirectory` 是两个 YAML 所在目录（Windows 服务端用 `E:/workflow`，WSL 服务端用 `/mnt/e/workflow`）；`readinessWorkspace` 是另一个目录，须为已有的干净 Git Maven 项目，依赖已缓存。Maven 示例会离线运行测试并写入构建产物。服务示例使用环境文件中的 `workspace`，任意已有的隔离目录即可；
- 逐条运行示例请求，不要直接运行整个文件。完成查询返回 `202` 时手动重发，直到返回 `200`。服务示例需要 Python 3、curl 和空闲的回环端口 `18765`。服务已启动时，即使后续节点失败也要执行 stop 请求；也可用 `devpulse daemon stop --run <运行ID> --task demo-service` 清理。若启动前就失败，则没有实例可停止；
- 使用默认浏览器认证模式；运行无凭证的 401 请求前，清除 HTTP Client 中该服务的已有 Cookie；
- 这些文件是人工调试/用法跟踪，不是 CI 契约测试；CI 仍由 JUnit 覆盖。

## English

These `.http` files track how the devpulse server API is used. Run their assertion scripts with IntelliJ HTTP Client.

### Setup

1. Start the server:
   ```bash
   devpulse server start
   ```
   Use `devpulse server status` for the port.
2. Edit `http-client.env.json`:
   - `host`: the actual port, default `http://127.0.0.1:12580`;
   - `workspace`: an existing workspace directory on the server machine, expressed as an absolute path;
   - `workflowId`: the demo workflow id, default `http-demo`.
3. Open a request file in this directory and select this directory's `dev` environment in the editor.

### Files

| File | Contents |
|---|---|
| `health.http` | `/api/health`, `/api/doctor`, and the 401 without credentials |
| `workflows.http` | file list, read, create (`If-None-Match: *`), update (`If-Match`), 428 without a precondition |
| `workflow-examples.http` | submit two examples, inspect runs, streamed logs, and retry plans, and verify daemon readiness and cleanup |
| `openapi.http` | `/openapi.json` and `/openapi.html` |
| `auth.http` | no credentials, automatic token fetch with cookie, cookie-only access |

### Authentication

- API requests use `X-Devpulse-Client: {{client}}`; any non-blank value works;
- `/openapi.*` only checks `Host` and needs no credentials;
- token flow: run `auth.http`; it first calls `GET /api/session/token` (requires `X-Devpulse-Client`). That response also sets `devpulse_session`, so IntelliJ's cookie jar authenticates the rest of the file; do not copy the token into `http-client.env.json`, because the IDE may persist global variables there. The endpoint only accepts loopback peers and answers `Cache-Control: no-store`; another local user can still read the token, which is the accepted boundary for this local tool.

### Notes

- The create request in `workflows.http` returns `412` when the workflow already exists; that is expected;
- Requests create or modify real files under the workspace's `.workflow/`; use an isolated workspace;
- Run “read the current file” before the update so the ETag is captured;
- Set the paths at the top of `workflow-examples.http`: `workflowDirectory` contains the two YAML files (`E:/workflow` for a Windows server, `/mnt/e/workflow` for a WSL server); `readinessWorkspace` is a separate, existing clean Git Maven project with cached dependencies. The Maven example runs tests offline and writes build outputs. The service example uses `workspace` from the environment file; any existing isolated directory works;
- Run the requests individually, not the whole file at once. When a completion request returns `202`, resend it manually until it returns `200`. The service example needs Python 3, curl, and free loopback port `18765`. If the service started, send the stop request even if a subsequent task failed, or clean it up with `devpulse daemon stop --run <run-id> --task demo-service`. If startup failed, there is no instance to stop;
- Use the default browser authentication mode; clear any existing HTTP Client cookies for the server before running requests that expect 401 without credentials;
- These files are for manual use and usage tracking, not CI contract tests; JUnit still owns CI.
