# devpulse-server 使用说明 / devpulse-server usage

[中文](#中文) | [English](#english)

## 中文

### 这个模块是什么

本地常驻服务端的实现：一个只绑定回环地址的 HTTP 服务，负责执行任务、写中央数据库并向客户端广播事件。

它不注册 CLI 命令；`devpulse server run|status|stop` 由统一入口提供。

### 已实现（阶段 3 第一刀）

| 项 | 内容 |
|---|---|
| 端点 | `GET /api/health`、`GET /api/doctor` |
| 认证 | 启动 token 换 HttpOnly Cookie（浏览器）；`X-Devpulse-Client` 头（CLI）；Host 校验防 DNS rebinding |
| Host 校验 | 只接受 `127.0.0.1:<port>`、`localhost:<port>`、`[::1]:<port>` |
| 端口 | 默认 **12580**；被占用时报错并提示 `--port` |
| 状态文件 | `{pid, port, bootId, version, startedAt}`，`devpulse server status` 读取 |
| OpenAPI | `GET /openapi.json`、`GET /openapi.html`；Host 校验通过即可访问 |

### 认证为何不用 SSO

参考实现 host-helper 面向多用户部署，需要 zora-sso；devpulse 首版只有"本机同一用户"，因此不引入账号、角色与 SSO。浏览器使用每次启动生成的 token 换取 HttpOnly 会话 Cookie；CLI 使用 `X-Devpulse-Client` 头。Token 只打印在服务端日志里，重启即失效。

### 运行

```bash
devpulse server start        # 后台启动，就绪后返回（默认 12580）
devpulse server run          # 前台运行（调试用）
devpulse server status       # 是否在运行、端口、版本
devpulse server stop         # 请求停止（SIGTERM）
```

### 原生镜像

服务端依赖 MuServer（Netty）。原生镜像已在 GraalVM CE 25.0.2 下验证过一次，但 **native 已推迟且不作为 server 的目标**（`native.sh` 保留，不在发布路径）：

| 检查 | 结果 |
|---|---|
| `bash native.sh --verify` | 11 项冒烟全过（含 MuServer 类链接进镜像） |
| 原生 `server run` | 启动、写状态文件、`/api/health` 200、缺凭证 401、`/api/doctor` 正常、`server stop` 退出 |

实现约定：

1. HTTP JSON 用 Jackson 3：资源是 MuServer JAX-RS 的 record DTO，`JacksonJsonProvider` 同时负责读写。
2. 状态文件是固定小对象，字段逐个读写。
3. 若恢复 native，需要重新录制反射元数据；新增 record 也必须在录制路径里覆盖。

## English

### What this module is

The implementation of the local daemon: an HTTP server bound to loopback that executes tasks, owns the central database and broadcasts events.

It registers no CLI command; `devpulse server run|status|stop` come from the unified entry point.

### Implemented (first slice of phase 3)

`GET /api/health` and `GET /api/doctor`. There are no accounts: a browser exchanges the per-boot token from the server log for an HttpOnly `devpulse_session` cookie, while the CLI sends `X-Devpulse-Client`. The server binds port 12580 by default, validates the `Host` header against the loopback names and port, and records pid, port, boot id, version and start time in `~/.devpulse/server.json`, which `devpulse server status` reads.

The reference project authenticates with zora-sso because it serves multiple users; this version serves one local user, so a loopback bind plus those two checks is the boundary.

### Native image

The server uses MuServer (Netty). The native image was verified once under GraalVM CE 25.0.2, but it is deferred and is not a server goal (`native.sh` stays off the release path).

Implementation notes: HTTP JSON uses Jackson 3 — resources are MuServer JAX-RS record DTOs, with `JacksonJsonProvider` reading and writing. The state file is a tiny fixed object written field by field. Resuming native would require re-recording the reflection metadata, including for new records.
