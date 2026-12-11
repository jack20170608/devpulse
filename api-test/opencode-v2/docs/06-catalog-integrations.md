# 06 · Agent/模型目录与集成

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


## 目录类资源

| 资源 | 作用 |
|---|---|
| `/api/agent` | 可用 agent 列表/详情 |
| `/api/model`、`/api/model/default` | 模型列表、默认模型 |
| `/api/provider` | provider 列表/详情/认证状态 |
| `/api/project` | 项目/目录列表 |
| `/api/command` | 命令（slash command）目录 |
| `/api/skill` | skill 目录 |
| `/api/form` | 表单定义与提交 |
| `/api/websearch` | web 搜索与 provider 状态 |

这些接口主要用于 UI 下拉、模型选择和能力发现；实际执行仍通过 session。

## 集成

| 资源 | 作用 |
|---|---|
| `/api/integration` | 外部集成列表/认证方式 |
| `/connect/key`、`external`、`oauth`、`command` | 不同认证流程；OAuth/command 有 attempt 状态轮询 |
| `/api/mcp`、`/api/mcp/resource` | MCP server 状态与资源 |
| `/api/credential` | 凭证列表、详情、激活 |
| `/api/plugin` | 插件列表、GUI bundle、检查更新、安装更新 |
| `/api/config` | 只读配置、shell 配置 |

实验性 MCP 管理（`/api/experimental/mcp/*`）可在运行时添加/连接/断开 server；client-mcp token 供客户端接入。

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


