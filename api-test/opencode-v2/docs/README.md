# OpenCode V2 API 规范梳理

[中文](#中文) | [English](#english)

## 中文

本目录按**功能**梳理 OpenCode V2 的 HTTP API，源数据来自官方 OpenAPI 3.1 文档：

- 来源：<https://opencode.ai/docs/openapi.json>
- 生成日期：2026-12-11
- 规模：**171 个 path、212 个 operation、612 个 schema**
- 目标版本：OpenCode V2（`opencode v2.5.1` 实测）

### 文档结构

| 文档 | 内容 |
|---|---|
| [01-conventions.md](01-conventions.md) | Base URL、认证、location、响应、错误、SSE、分页 |
| [02-sessions.md](02-sessions.md) | session 生命周期、prompt、消息、中断、fork/move/revert |
| [03-events.md](03-events.md) | 全局事件流、session log、wait、导入导出、上下文 |
| [04-permissions.md](04-permissions.md) | permission 请求、审批、保存规则、事件 |
| [05-files-pty-shell.md](05-files-pty-shell.md) | 文件系统、PTY、持久 PTY、shell、VCS/worktree |
| [06-catalog-integrations.md](06-catalog-integrations.md) | agent/model/provider/project/command/skill/form、integration/MCP/credential/plugin/config |
| [07-platform-experimental.md](07-platform-experimental.md) | automation、artifacts、blob、machine、push、space、generate 等实验接口 |
| [08-endpoint-index.md](08-endpoint-index.md) | 全部 212 个 operation 的完整索引 |

### 功能分组

| 分组 | path | operation |
|---|---:|---:|
| Server/Location/Config | 11 | 12 |
| Sessions | 29 | 35 |
| Events/Context | 13 | 15 |
| Permissions | 6 | 8 |
| Files/PTY/Shell/VCS | 26 | 36 |
| Catalog/Integration | 39 | 44 |
| Platform Experimental | 47 | 62 |

### 快速开始

```bash
OPENCODE_PASSWORD=secret opencode serve --hostname 127.0.0.1 --port 4096
curl -u opencode:secret http://127.0.0.1:4096/api/info
```

```bash
# 创建 session
curl -u opencode:secret -X POST http://127.0.0.1:4096/api/session \
  -H 'Content-Type: application/json' \
  -d '{"title":"demo","location":{"directory":"/workspace"}}'

# 发 prompt（返回的是入队结果，不是最终回答）
curl -u opencode:secret -X POST http://127.0.0.1:4096/api/session/<sessionID>/prompt \
  -H 'Content-Type: application/json' \
  -d '{"text":"Explain this repo"}'

# 实时事件流
curl -N -u opencode:secret http://127.0.0.1:4096/api/event
```

### 重要约定

- 认证默认是 HTTP Basic，用户名为 `opencode`，密码来自 `OPENCODE_PASSWORD`，未设置时启动生成。
- 多数资源返回 `{"data": ...}`，集合还会带 `cursor`；错误是带 `_tag` 的扁平对象，不是统一 envelope。
- 所有实验接口都标记为 `experimental`，字段可能变化，生产接入前应固定 OpenCode 版本。
- 实时对话用 `/api/event`；`/api/experimental/session/{id}/log` 提供 durable log 和 `after` 水位，但在 v2.5.1 实测可能只返回 `log.synced` 标记，不能替代实时流。

## HTTP Client 测试

按功能分类的 IDEA `.http` 文件在[上一级目录](../README.md)，默认只读或 `resume:false`，副作用请求已注释。

## English

This directory organizes the OpenCode V2 HTTP API by feature, generated from the official OpenAPI 3.1 document (171 paths, 212 operations, 612 schemas; OpenCode 2.5.1). Start with [conventions](01-conventions.md), then sessions, events and permissions. The [endpoint index](08-endpoint-index.md) contains every operation. Experimental routes may change; pin the OpenCode version before integrating.