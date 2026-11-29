# REST API 风格规范 / REST API style guide

**状态 / Status**：约定，非实现清单 / Conventions, not an implementation checklist

[工作区首页](../../readme.MD) | [中文](#中文) | [English](#english)

服务端接口见 [server-api.md](server-api.md)，产品形态见 [product-shape.md](product-shape.md)。本文只规定"怎么写"，不规定"有哪些接口"。

## 中文

### 1. 适用范围

适用于 `devpulse-server` 的 `/api` 接口，以及未来 Web 端与 CLI 共用同一份 HTTP 契约。这是本地单用户、回环地址上的工具，**企业级重仪式不做**（OAuth、API 网关、HATEOAS、复杂媒体类型版本化）。

### 2. 五条原则

1. **契约稳定**：字段只加不改；删字段或改语义必须走弃用流程。
2. **语义标准**：用 HTTP 方法和状态码表达结果，不发明自己的 `ok: false`。
3. **错误可编程**：机器读 `code`，人读 `message`；两者都要稳定。
4. **显式优先**：请求/响应体用 record DTO，字段名即契约；不靠反射猜测。
5. **少而一致**：全站一种命名、一种时间格式、一种 null 策略、一种错误信封。

### 3. 资源与 URL

- URL 是名词，复数，层级只表达归属：`/api/workflows/{id}/revisions`。
- 不用动词做 CRUD：`GET /api/workflows/{id}` 而不是 `/getWorkflow`。
- 只有无法用状态表达的动作才用动作端点，例如 `POST /api/runs/{id}/cancel`，并在文档中说明它不是 CRUD。
- ID 稳定、不透明；不暴露数据库自增或内部路径语义。
- 资源集合用 query 做过滤/分页：`?state=SUCCESS&limit=50`。

### 4. 方法与状态码

| 方法 | 语义 | 安全 | 幂等 | 成功码 |
|---|---|---|---|---|
| GET | 读取 | 是 | 是 | 200 / 304 |
| POST | 创建或非幂等动作 | 否 | 否 | 201 + `Location` / 202 / 204 |
| PUT | 整体替换 | 否 | 是 | 200 / 204 |
| PATCH | 局部更新 | 否 | 否 | 200 / 204 |
| DELETE | 删除 | 否 | 是 | 204 / 404 |

常用状态码：

| 码 | 什么时候用 |
|---|---|
| 400 | 请求格式错（JSON 解析失败、参数类型不对） |
| 401 / 403 | 未认证 / 已认证但无权限 |
| 404 | 资源不存在 |
| 409 | 业务状态冲突（唯一键、状态机不允许、版本冲突） |
| 412 | `If-Match` / `If-None-Match` 前置条件不满足 |
| 415 | `Content-Type` 不受支持 |
| 422 | 格式正确但语义校验失败 |
| 428 | 缺少必需的前置条件（如 `If-Match`） |
| 429 | 限流 |
| 500 / 503 | 服务端错误 / 暂时不可用 |

**409 vs 412**：前置条件失败用 412；业务状态冲突用 409。两者不要混用。

### 5. 并发控制

- 读单资源返回 `ETag`；更新带 `If-Match`，冲突返回 412，并回当前 `ETag`。
- 没有 ETag 时，用 `baseRevision`/`version` 字段做乐观锁也可以；冲突语义必须写清楚，且不要和 412 同时表达同一件事。
- 覆盖式更新（`PUT`）必须要求前置条件，或明确声明"最后写入者获胜"。

### 6. 错误模型

当前信封：

```json
{"error": {"code": "CONFIG_GRAPH", "message": "cycle: a -> b -> a", "currentRevision": 3}}
```

约定：

- `code` 是稳定契约，复用 CLI 的失败分类；新增 code 要登记。
- `message` 面向人，不承诺稳定；不要把堆栈、SQL、内部路径放进去。
- 可选字段（如 `currentRevision`）缺省时省略，不发 `null`。
- 需要更标准时可迁移到 [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) 的 `application/problem+json`（`type/title/status/detail/instance`），但保留 `code`。
- 每个响应带 `requestId`（或日志里可关联的 id），便于排查。

### 7. 表示与演进

- JSON 字段 camelCase，全站统一。
- 时间一律 ISO-8601 UTC（`2026-11-29T05:00:00Z`），不用本地时区、不用 epoch 秒。
- 枚举用字符串，不用序号；新增值属于兼容变更，客户端必须能忽略未知值。
- **null 策略**：可选字段缺省即省略（`NON_NULL`）；不要用 `null` 表示"没有"和"未提供"两种语义。
- 读方忽略未知字段；写方不依赖字段顺序。
- 兼容性：加字段、加枚举值、加可选参数是兼容的；删字段、改类型、改语义不兼容。

### 8. 分页、过滤与排序

- 优先游标分页：`?limit=50&after=<cursor>`，返回 `next` 游标或 `Link` 头。
- offset 分页只用于小数据量、可接受漂移的场景。
- 过滤/排序参数做白名单；非法值返回 400，不静默忽略。
- 集合接口必须有上限，默认值与最大值写进文档。

### 9. 幂等与长任务

- `PUT`/`DELETE` 天然幂等；重复调用结果一致。
- `POST` 创建或提交用 `Idempotency-Key`（客户端生成），服务端按 key 去重并返回同一结果。
- 长任务：`202 Accepted` + `Location` 指向状态资源；进度通过查询或 SSE 事件流获取，不阻塞请求。

### 10. 安全与运维

- 回环绑定 + `Host` 校验；浏览器用启动 token 换 HttpOnly Cookie，CLI 用客户端头。不做账号体系不等于不做输入校验。
- 请求体大小、数组长度、分页 `limit` 都要有上限。
- 日志不记录敏感内容；错误响应不泄露内部路径。
- `/api/health` 只回答"进程是否活着"；依赖健康（数据库、Bash）放 `/api/doctor` 或独立 readiness 端点。

### 11. 版本与文档

- 内部工具可暂不 `/v1`；一旦对外，版本化策略必须提前定：URI 前缀或媒体类型二选一。
- OpenAPI 作为契约源；MuServer 的 `RestHandlerBuilder` 可直接生成 `/openapi.json`。
- 每个端点的示例请求/响应进测试；兼容性变更要有 contract test。

### 12. devpulse 现状与差距

| 主题 | 现状 | 目标 |
|---|---|---|
| 工作区定位 | 每个请求传绝对路径 `?workspace=` | `POST/GET /api/workspaces` 解析 path → workspaceId，资源路径用 `/api/workspaces/{workspaceId}/workflows` |
| revision 读取 | `GET /api/workflows/{id}/revisions/{revision}`；`?revision=` 保留为别名 | 别名在客户端全部迁移后移除 |
| 并发控制 | HTTP 原生：`If-Match` 更新、`If-None-Match: *` 创建；缺失 428，失败 412 | 已完成，无自定义版本字段 |
| 错误模型 | `{"error":{"code","message",...}}` | 保持；补 `requestId`，需要时再迁 RFC 9457 |
| 分页 | `limit` | `limit` + `after` 游标 |
| 版本化 | `/api` 无版本 | 只做加法；对外前再决定 `/v1` |
| OpenAPI | 已生成 `/openapi.json` + `/openapi.html` | 补齐 record schema、错误响应与 ETag header，并加 contract test |
| 幂等 | `PUT` 幂等 | `POST /api/runs` 增加 `Idempotency-Key` |

### 13. 明确不做

OAuth/OIDC、多租户权限、API 网关、HATEOAS、GraphQL、gRPC、复杂媒体类型版本化。理由：本地单用户工具，收益低于维护成本。

## English

### 1. Scope

Applies to `devpulse-server`'s `/api` surface and the contract the CLI and a future web UI share. This is a single-user loopback tool: **no enterprise ceremony** (OAuth, gateways, HATEOAS, media-type versioning).

### 2. Five principles

1. **Stable contract**: fields are additive; removal or a semantic change needs a deprecation path.
2. **Standard semantics**: HTTP methods and status codes carry the result; no custom `ok: false`.
3. **Programmable errors**: a stable `code` for machines, a `message` for humans.
4. **Explicit first**: request/response bodies are record DTOs; field names are the contract, not reflection guesses.
5. **Few and consistent**: one naming style, one time format, one null policy, one error envelope.

### 3. Resources and URLs

- Nouns, plural, hierarchy for ownership only: `/api/workflows/{id}/revisions`.
- No verbs for CRUD: `GET /api/workflows/{id}`, not `/getWorkflow`.
- Verbs only where state cannot express the action, such as `POST /api/runs/{id}/cancel`, and document it as non-CRUD.
- IDs are stable and opaque; never expose database sequence or internal path semantics.
- Collections use query parameters for filtering and paging.

### 4. Methods and status codes

GET is safe and idempotent; POST creates or performs a non-idempotent action (201 + `Location`, 202, or 204); PUT replaces and is idempotent; PATCH is partial; DELETE is idempotent (204/404).

Use 400 for malformed requests, 401/403 for auth, 404 for a missing resource, 409 for a business-state conflict, 412 for a failed `If-Match`/`If-None-Match`, 415 for an unsupported media type, 422 for semantic validation, 428 for a missing required precondition, 429 for rate limits, and 500/503 for server faults. **409 vs 412**: preconditions use 412; state conflicts use 409.

### 5. Concurrency

Return `ETag` on single-resource reads; updates send `If-Match`, and a mismatch returns 412 with the current `ETag`. A `baseRevision`/`version` field is an acceptable alternative, but document which mechanism is authoritative. `PUT` must declare a precondition or explicitly state last-writer-wins.

### 6. Error model

```json
{"error": {"code": "CONFIG_GRAPH", "message": "cycle: a -> b -> a", "currentRevision": 3}}
```

`code` is the stable contract and reuses the CLI's failure classes; new codes are registered. `message` is for humans and not promised stable; never include stack traces, SQL, or internal paths. Omit optional fields instead of sending `null`. RFC 9457 `application/problem+json` is the upgrade path, keeping `code`. Include a `requestId` that correlates with logs.

### 7. Representation and evolution

camelCase JSON; ISO-8601 UTC timestamps; string enums that clients may extend; a single null policy (omit absent optional fields); readers ignore unknown fields; additive changes are compatible, removals and type changes are not.

### 8. Paging, filtering, sorting

Prefer cursor paging (`limit` + `after`, a `next` cursor or `Link` header). Offset paging only for small, drift-tolerant sets. Whitelist filter and sort parameters; reject unknown values with 400. Every collection has a default and maximum limit.

### 9. Idempotency and long tasks

`PUT`/`DELETE` are idempotent by definition. `POST` creation/submission accepts an `Idempotency-Key` and returns the same result for a replay. Long tasks answer 202 with a `Location` to the status resource; progress comes from polling or an event stream, not a blocked request.

### 10. Security and operations

Loopback bind and `Host` check; a browser exchanges the per-boot token for an HttpOnly cookie, and the CLI sends a client header. No accounts does not mean no validation. Cap request size, array length, and page size. Do not log secrets; do not leak internal paths in errors. `/api/health` says whether the process is alive; dependency health belongs to `/api/doctor` or a readiness endpoint.

### 11. Versioning and documentation

An internal tool may skip `/v1`; before exposing it, decide between a URI prefix and media-type versioning. OpenAPI is the contract source and MuServer can serve `/openapi.json` from `RestHandlerBuilder`. Every endpoint gets example requests/responses in tests, and compatibility changes get a contract test.

### 12. Current devpulse gaps

| Topic | Today | Target |
|---|---|---|
| Workspace addressing | Absolute path as `?workspace=` on every call | `POST/GET /api/workspaces` resolving path to workspaceId, then `/api/workspaces/{workspaceId}/workflows` |
| Revision read | `GET /api/workflows/{id}/revisions/{revision}`; `?revision=` stays as an alias | Remove the alias once clients migrate |
| Concurrency | HTTP-native: `If-Match` to update, `If-None-Match: *` to create; 428 when missing, 412 on mismatch | Done; no custom version field |
| Error model | `{"error":{"code","message",...}}` | Keep; add `requestId`; move to RFC 9457 only if needed |
| Paging | `limit` | `limit` + `after` cursor |
| Versioning | `/api` unversioned | Additive only; decide `/v1` before external exposure |
| OpenAPI | `/openapi.json` and `/openapi.html` served | Fill in record schemas, error responses and ETag headers; add contract tests |
| Idempotency | `PUT` is idempotent | `POST /api/runs` accepts `Idempotency-Key` |

### 13. Explicitly out of scope

OAuth/OIDC, multi-tenant permissions, API gateways, HATEOAS, GraphQL, gRPC, and media-type versioning. A single-user local tool does not earn their maintenance cost.
