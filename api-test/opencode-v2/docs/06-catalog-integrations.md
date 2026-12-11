# 06 · Agent/模型目录与集成

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

本分类回答两个问题：OpenCode 当前“能用什么”（agent/model/provider/project/command/skill/form），以及“如何连接外部能力”（integration/MCP/credential/plugin/config）。

## 目录类资源

### Agent

`GET /api/agent` 返回当前 location 下所有已注册 agent；`GET /api/agent/{agentID}` 返回单个 agent 详情。agent 决定工具集、权限策略和提示词风格；创建 session 时通过 `agent` 字段选择。

#### 响应结构

```json
{
  "location": {"directory": "/workspace"},
  "data": [
    {"id": "build", "name": "Build", "...": "..."},
    {"id": "plan", "name": "Plan", "...": "..."}
  ]
}
```

- `location.directory`：本次查询实际使用的目录；不传 `location[directory]` 时使用服务默认目录；
- `data`：`Agent.Info[]`，没有分页；
- 顺序不代表优先级，按 `id` 查找；
- 列表会随配置/插件变化，收到 `agent.updated` 后重新拉取。

#### Agent.Info 字段

| 字段 | 必填 | 含义 |
|---|---|---|
| `id` | 是 | 稳定标识，创建 session 时传 `"agent": "build"` |
| `name` | 是 | 展示名称，可能变化，不要当主键 |
| `request` | 是 | provider 请求覆盖：`settings/headers/body` |
| `mode` | 是 | `primary` / `subagent` / `all` |
| `hidden` | 是 | 是否内部 agent，不应出现在普通选择器 |
| `permissions` | 是 | `Permission.Rule[]` 权限规则表 |
| `model` | 否 | `{providerID,id,variant?}`；缺省使用默认模型 |
| `system` | 否 | agent 的系统提示词 |
| `instructions` | 否 | 字符串，或 `{selected,unselected}` |
| `description` | 否 | 给用户看的说明 |
| `color` | 否 | UI 颜色标识 |
| `steps` | 否 | 最大步数/轮数限制 |

#### request

```json
"request": {
  "settings": {},
  "headers": {},
  "body": {}
}
```

这是该 agent 对 provider 请求的覆盖项，通常为空；可能包含 provider 相关配置。展示时不要假设一定为空。

#### instructions

两种形态：

```json
"instructions": "普通字符串"
```

```json
"instructions": {
  "selected": "进入该 agent 时使用的提示",
  "unselected": "离开该 agent 时使用的提示"
}
```

例如 `plan` agent 用 `selected` 进入 Plan 模式，用 `unselected` 在切走时解除限制。

#### mode

| 值 | 含义 |
|---|---|
| `primary` | 可直接作为主 session agent |
| `subagent` | 主要供其他 agent 派生/委派 |
| `all` | 两种场景都可用 |

#### permissions

```json
"permissions": [
  {"action": "*", "resource": "*", "effect": "allow"},
  {"action": "read", "resource": "*.env", "effect": "ask"},
  {"action": "edit", "resource": "*", "effect": "deny"}
]
```

| 字段 | 含义 |
|---|---|
| `action` | 工具/动作，例如 `read`、`edit`、`bash`、`question` |
| `resource` | 资源/路径/命令模式，支持 `*` 通配 |
| `effect` | `allow` / `deny` / `ask` |

规则按顺序叠加，后面的规则可覆盖前面的默认值。例如：

```json
[
  {"action": "*", "resource": "*", "effect": "allow"},
  {"action": "read", "resource": "*.env", "effect": "ask"}
]
```

整体允许，但读取 `.env` 需要审批。

Plan agent 的规则则是：

```json
[
  {"action": "*", "resource": "*", "effect": "allow"},
  {"action": "edit", "resource": "*", "effect": "deny"},
  {"action": "edit", "resource": "/home/jack/.opencode/plan/*", "effect": "allow"}
]
```

大多数操作允许，但编辑默认拒绝，只允许写 plan 目录。

`permissions` 是 agent 级默认规则，不是当前 session 的最终审批状态；实际执行仍可能触发 permission 请求。

#### 真实 agent 示例

`build`：默认主 agent，用于实际修改代码。

```json
{
  "id": "build",
  "name": "Build",
  "description": "The default agent. Executes tools based on configured permissions.",
  "mode": "primary",
  "hidden": false,
  "permissions": [
    {"action": "*", "resource": "*", "effect": "allow"},
    {"action": "read", "resource": "*.env", "effect": "ask"}
  ]
}
```

`plan`：只读规划 agent，默认禁止编辑，只允许写 plan 目录。

```json
{
  "id": "plan",
  "name": "Plan",
  "mode": "primary",
  "hidden": false,
  "instructions": {
    "selected": "You are in Plan mode...",
    "unselected": "You are no longer the Plan agent..."
  }
}
```

`explore`：代码搜索子 agent。

```json
{
  "id": "explore",
  "name": "Explore",
  "mode": "subagent",
  "system": "You are a file search specialist..."
}
```

`compaction`、`title`、`summary`：内部 agent。

```json
{"id": "compaction", "hidden": true}
{"id": "title", "hidden": true}
{"id": "summary", "hidden": true}
```

#### 使用方式

- UI 选择器：过滤 `hidden=false`，通常只展示 `mode=primary` 或 `all`；
- 创建 session：`{"agent":"build"}`，值来自 `data[].id`；
- 检查能力：读 `description`、`model`、`permissions`；
- 不要在客户端硬编码 agent 列表，配置可能增加/删除 agent。

#### 错误

- 401：Basic 认证失败；
- 404 `LocationNotFoundError`：`location[directory]` 不存在或不可用；
- 400 `InvalidRequestError`：location 参数格式错误。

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

### Web Search

Web 搜索分两步：先发现 provider，再用 `providerID` 发起查询。

```http
GET /api/websearch/provider
```

```json
{
  "location": {"directory": "/workspace"},
  "data": [
    {"id": "exa", "name": "Exa"},
    {"id": "tavily", "name": "Tavily"}
  ]
}
```

搜索：

```http
POST /api/websearch
Content-Type: application/json

{
  "query": "opencode serve API",
  "providerID": "exa"
}
```

响应：

```json
{
  "location": {"directory": "/workspace"},
  "data": {
    "providerID": "exa",
    "results": [
      {
        "url": "https://...",
        "title": "...",
        "content": "...",
        "time": {"published": 1760000000000}
      }
    ]
  }
}
```

重要：OpenAPI 里 `providerID` 标为可选，但 **v2.5.1 实测会要求它**。不传时返回：

```json
{
  "_tag": "InvalidRequestError",
  "message": "Web search provider is required",
  "kind": "websearch_provider_required",
  "field": "providerID"
}
```

因此测试顺序必须是：

1. `GET /api/websearch/provider`，取 `data[0].id`；
2. `POST /api/websearch`，body 带 `providerID`；
3. 如果 provider 列表为空，说明当前环境没有配置搜索 provider，不能硬编码一个 ID。

`providerID` 不要写死；不同环境、插件和配置可能不同。

### Form

`form` 不是 HTML 的 `<form>` 标签，也不是 permission 审批。它是 OpenCode 的**结构化提问/收集输入**机制：

> agent 需要用户补充结构化信息时，创建一个 form；UI 渲染字段，用户填写后 reply；agent 拿到答案继续执行。

| | Permission | Form |
|---|---|---|
| 目的 | 询问“允不允许执行” | 询问“具体要什么/选哪个” |
| 回答 | `allow` / `deny` / `ask` | 任意结构化答案 |
| 典型场景 | 是否允许 `rm -rf` | 选环境、选分支、填参数 |
| 结果 | 决定工具是否执行 | 把数据交给 agent |

#### 接口

| 接口 | 作用 |
|---|---|
| `GET /api/form` | 列出当前 location 的 pending form |
| `GET /api/session/{id}/form` | 列出某个 session 的 form |
| `POST /api/session/{id}/form` | 创建 form |
| `GET /api/session/{id}/form/{formID}` | 读取 form 和当前状态 |
| `POST /api/session/{id}/form/{formID}/reply` | 提交答案 |
| `DELETE /api/session/{id}/form/{formID}` | 取消 form |

#### 创建示例

```http
POST /api/session/{{sessionID}}/form
Content-Type: application/json

{
  "title": "Deploy configuration",
  "fields": [
    {
      "key": "environment",
      "type": "string",
      "title": "Environment",
      "required": true,
      "options": [
        {"value": "staging", "label": "Staging"},
        {"value": "prod", "label": "Production"}
      ]
    }
  ]
}
```

`title` 和 `fields` 必填；`id` 可省略，服务端生成 `form_...`。创建后状态是 `pending`。

#### Form.Info

```json
{
  "id": "form_...",
  "sessionID": "ses_...",
  "title": "Deploy configuration",
  "metadata": {},
  "fields": [
    {
      "key": "environment",
      "type": "string",
      "title": "Environment",
      "required": true,
      "options": [
        {"value": "staging", "label": "Staging"},
        {"value": "prod", "label": "Production"}
      ]
    },
    {
      "key": "replicas",
      "type": "integer",
      "title": "Replicas",
      "minimum": 1,
      "maximum": 10,
      "default": 2
    }
  ]
}
```

- `id`：form ID；
- `sessionID`：所属 session；
- `title`：表单标题；
- `metadata`：业务自定义元数据，不参与字段校验；
- `fields`：字段数组，至少一个。

#### 字段类型

| type | 值类型 | 说明 |
|---|---|---|
| `string` | string | 文本；支持 email/uri/date/date-time、正则、长度 |
| `number` | number | 浮点数 |
| `integer` | integer | 整数 |
| `boolean` | boolean | 开关 |
| `multiselect` | string[] | 多选，必须有 options |
| `external` | — | 外部 URL/widget，不是普通输入 |

公共字段：

```json
{
  "key": "branch",
  "type": "string",
  "title": "Branch",
  "description": "Target branch",
  "required": true,
  "hidden": false,
  "default": "main",
  "placeholder": "main",
  "options": [],
  "when": [],
  "custom": false
}
```

- `key`：答案里的 JSON key；
- `required`：是否必填；
- `hidden`：是否隐藏；
- `default`：默认值；
- `options`：下拉/多选项，元素是 `{value,label,description?}`；
- `custom`：是否允许用户输入选项之外的值；
- `when`：条件显示，例如只有 `environment=prod` 才显示 `replicas`。

```json
{
  "key": "replicas",
  "type": "integer",
  "when": [
    {"key": "environment", "op": "eq", "value": "prod"}
  ]
}
```

#### 回答

```http
POST /api/session/{id}/form/{formID}/reply
Content-Type: application/json

{
  "answer": {
    "environment": "staging",
    "replicas": 3,
    "confirm": true
  }
}
```

- 成功返回 `204`；
- 答案 key 必须对应字段 `key`；
- 值的类型由字段 type 决定；
- 必填字段缺失、类型错误或选项非法会返回 `400`；
- form 已处理/过期返回 `404` 或 `409`。

#### 状态

`GET /api/session/{id}/form/{formID}` 返回 `Form.Detail`：

```json
{
  "id": "form_...",
  "title": "...",
  "fields": [
    {"key": "environment", "type": "string"}
  ],
  "state": {"status": "pending"}
}
```

| status | 含义 |
|---|---|
| `pending` | 等待回答 |
| `answered` | 已回答，带 `answer` |
| `cancelled` | 已取消，可带 `message` |

#### 使用场景

- agent 缺少参数：目标环境、分支、版本号；
- 需要用户选择方案：A/B/C；
- 多步骤向导：先选服务，再填副本数；
- 危险操作前收集确认信息；
- 前端渲染动态表单，而不是硬编码字段。

#### 注意事项

- form 是 schema 驱动的，UI 端不要假设字段固定；
- 客户端和服务端都应校验类型/必填/选项；
- `metadata` 可能包含业务信息，不要放 secret；
- `external` 字段的 URL 可能是外部页面，展示前要确认可信；
- form 被取消后不要再提交 answer；
- 真实 agent 通常通过内部 question 工具创建 form，手工 `POST` 主要用于测试或自定义 UI。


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


