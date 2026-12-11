# 06 · Agent/模型目录与集成

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

本分类回答两个问题：OpenCode 当前“能用什么”（agent/model/provider/project/command/skill/form），以及“如何连接外部能力”（integration/MCP/credential/plugin/config）。

## 目录类资源

### Agent

`GET /api/agent` 返回可用 agent；`GET /api/agent/{agentID}` 返回详情。agent 决定工具集、权限策略和提示词风格。创建 session 时通过 `agent` 字段选择。

### Model / Provider

- `GET /api/model`：模型列表；
- `GET /api/model/default`：默认模型；
- `GET /api/provider`：provider 列表；
- `GET /api/provider/{providerID}`：单个 provider，含可用状态/认证信息。

`Model.Ref` 通常是 `{providerID, id}`。切换模型用 `POST /api/session/{id}/model`。

### Project / Command / Skill / Form

| 资源 | 用途 |
|---|---|
| `/api/project` | 项目/目录列表；`PATCH` 更新项目元数据 |
| `/api/command` | slash command 目录 |
| `/api/skill` | skill 目录；session 激活用 experimental `/skill` |
| `/api/form` | 待处理表单列表；session 内创建/回复表单 |
| `/api/websearch` | web 搜索；`/provider` 查看可用 provider |

目录接口主要给 UI 做选择器，不直接执行任务。

## 集成

### Integration

`GET /api/integration` 列出集成与认证方式；`GET /api/integration/{id}` 查看详情。连接方式：

| 方式 | 接口 | 说明 |
|---|---|---|
| key | `POST /connect/key` | 直接提交 API key/secret |
| external | `POST /connect/external` | 引用外部 credential source |
| oauth | `POST /connect/oauth` | 返回授权 URL/attempt |
| oauth status | `GET /connect/oauth/{attemptID}` | 轮询授权状态 |
| oauth complete | `POST /connect/oauth/{attemptID}/complete` | 完成 code 交换 |
| command | `POST /connect/command` | 运行外部认证命令 |
| command status | `GET /connect/command/{attemptID}` | 轮询命令输出 |

### MCP

- `GET /api/mcp`：server 与连接状态；
- `GET /api/mcp/resource`：resources/templates；
- experimental：`PUT/DELETE /api/experimental/mcp/{server}`、`connect/disconnect`、MCP App resource/call；
- `POST /api/experimental/client-mcp/token` + `GET /api/experimental/client-mcp`：客户端 MCP WebSocket。

MCP server 的添加/连接会执行外部进程或网络访问，默认应要求用户确认。

### Credential / Plugin / Config

- `/api/credential`：凭证列表、创建、更新、删除、激活；响应不应返回明文 secret；
- `/api/plugin`：插件列表、GUI bundle、检查更新、安装更新；
- `/api/config`、`/api/config/shell`：只读配置和可用 shell；
- 实验 `/api/experimental/config` 可 PATCH 全局配置，风险较高。

## 使用顺序

1. 先列 provider/model/agent，确认能力；
2. 创建 session 时指定 agent/model；
3. 需要外部工具时再配置 integration/MCP；
4. 插件和全局配置修改应放在最后，并显式确认。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/agent` | `agent.list` | List agents |
| `GET` | `/api/agent/{agentID}` | `agent.get` | Get agent |
| `GET` | `/api/model` | `model.list` | List models |
| `GET` | `/api/model/default` | `model.default` | Get default model |
| `GET` | `/api/provider` | `provider.list` | List providers |
| `GET` | `/api/provider/{providerID}` | `provider.get` | Get provider |
| `GET` | `/api/project` | `project.list` | List projects |
| `PATCH` | `/api/project/{projectID}` | `project.update` | Update project |
| `GET` | `/api/form` | `form.list` | List pending forms |
| `GET` | `/api/command` | `command.list` | List commands |
| `GET` | `/api/skill` | `skill.list` | List skills |
| `GET` | `/api/websearch/provider` | `websearch.providers` | List web search providers |
| `POST` | `/api/websearch` | `websearch.query` | Search the web |
| `GET` | `/api/plugin` | `plugin.list` | List plugins |
| `GET` | `/api/plugin/gui` | `plugin.gui` | Read plugin GUI bundle |
| `POST` | `/api/plugin/check` | `plugin.check` | Check plugin updates |
| `POST` | `/api/plugin/update` | `plugin.update` | Update plugins |
| `GET` | `/api/integration` | `integration.list` | List integrations |
| `GET` | `/api/integration/{integrationID}` | `integration.get` | Get integration |
| `POST` | `/api/experimental/integration/wellknown` | `experimental.integration.wellknown.add` | Add wellknown integration |
| `POST` | `/api/integration/{integrationID}/connect/key` | `integration.connect.key` | Connect with key |
| `POST` | `/api/integration/{integrationID}/connect/external` | `integration.connect.external` | Connect with external credentials |
| `POST` | `/api/integration/{integrationID}/connect/oauth` | `integration.oauth.connect` | Begin OAuth connection |
| `GET` | `/api/integration/{integrationID}/connect/oauth/{attemptID}` | `integration.oauth.status` | Get OAuth attempt status |
| `DELETE` | `/api/integration/{integrationID}/connect/oauth/{attemptID}` | `integration.oauth.cancel` | Cancel OAuth connection |
| `POST` | `/api/integration/{integrationID}/connect/oauth/{attemptID}/complete` | `integration.oauth.complete` | Complete OAuth connection |
| `POST` | `/api/integration/{integrationID}/connect/command` | `integration.command.connect` | Begin command connection |
| `GET` | `/api/integration/{integrationID}/connect/command/{attemptID}` | `integration.command.status` | Get command attempt status |
| `DELETE` | `/api/integration/{integrationID}/connect/command/{attemptID}` | `integration.command.cancel` | Cancel command connection |
| `GET` | `/api/mcp` | `mcp.list` | List MCP servers |
| `PUT` | `/api/experimental/mcp/{server}` | `experimental.mcp.add` | Add MCP server |
| `DELETE` | `/api/experimental/mcp/{server}` | `experimental.mcp.remove` | Remove MCP server |
| `POST` | `/api/experimental/mcp/{server}/connect` | `experimental.mcp.connect` | Connect MCP server |
| `POST` | `/api/experimental/mcp/{server}/disconnect` | `experimental.mcp.disconnect` | Disconnect MCP server |
| `GET` | `/api/mcp/resource` | `mcp.resource.catalog` | List MCP resources |
| `POST` | `/api/experimental/mcp/{server}/app/resource` | `experimental.mcp.app.resource` | Read MCP App resource |
| `POST` | `/api/experimental/mcp/{server}/app/call` | `experimental.mcp.app.call` | Call MCP tool from an MCP App |
| `POST` | `/api/experimental/client-mcp/token` | `experimental.mcp.client.token` | Create client MCP WebSocket token |
| `GET` | `/api/experimental/client-mcp` | `experimental.mcp.client` | Attach client MCP server |
| `GET` | `/api/credential` | `credential.list` | List credentials |
| `POST` | `/api/credential` | `credential.create` | Create credential |
| `PATCH` | `/api/credential/{credentialID}` | `credential.update` | Update credential |
| `DELETE` | `/api/credential/{credentialID}` | `credential.remove` | Remove credential |
| `POST` | `/api/credential/{credentialID}/activate` | `credential.activate` | Activate credential |


