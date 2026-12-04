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
| `workflow-examples.http` | 提交 `E:/workflow` 中的两个示例，检查运行状态并停止长驻服务 |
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
- `workflow-examples.http` 使用服务端机器上的 `E:/workflow/dev-readiness.yaml` 和 `E:/workflow/service-check.yaml`；如路径不同，修改文件顶部的 `workflowDirectory`。`workspace` 必须是服务端上的 Git Maven 项目；Maven 示例会离线运行项目测试并写入构建产物，且要求工作树干净。请使用隔离工作区，确保依赖已缓存；
- 按顺序逐条运行示例请求，重复查询 completion 直到返回 `200` 后再提交下一个运行；服务示例需要 Python 3、curl 和空闲的本机端口 `18765`。服务启动后即使运行失败也不会自动停止；执行最后的 stop 请求清理，如果启动前失败则没有可停止的实例；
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
| `workflow-examples.http` | submit the two examples in `E:/workflow`, inspect runs, and stop the daemon |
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
- `workflow-examples.http` uses `E:/workflow/dev-readiness.yaml` and `E:/workflow/service-check.yaml` on the server machine; change `workflowDirectory` at the top of the file if needed. `workspace` must be a Git Maven project on the server. The Maven example runs project tests offline, writes build outputs, and requires a clean working tree. Use an isolated workspace with dependencies already cached;
- Run the example requests individually in order, repeating the completion request until it returns `200` before submitting the next run. The service example needs Python 3, curl, and free loopback port `18765`. Once started, the service is not stopped automatically even if the run fails; execute the final stop request to clean it up. If startup failed, there is no instance to stop;
- Use the default browser authentication mode; clear any existing HTTP Client cookies for the server before running requests that expect 401 without credentials;
- These files are for manual use and usage tracking, not CI contract tests; JUnit still owns CI.
