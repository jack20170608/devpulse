# devpulse-server 架构 / devpulse-server architecture

[工作区首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

### 位置

```
devpulse-execution ──┐
devpulse-storage  ───┴─→ devpulse-server ──→ devpulse（server 子命令）
```

服务端是执行与持久化的唯一拥有者。客户端只走 HTTP，不打开数据库、不启动进程。

### 分层

| 层 | 类 | 职责 |
|---|---|---|
| 入口 | `ServerMain` | 独立进程入口：参数解析、打开 context、前台运行（仍随同一个 JAR 发布） |
| 设置 | `ServerSettings` | 绑定地址、端口、状态文件、doctor 目录、中央库路径 |
| 路径 | `ServerPaths` | `~/.devpulse` 下 `server.json` 与 `server.mv.db` 的位置 |
| 认证 | `AuthHandler`、`Auth`、`SessionTokens` | Host 校验；启动 token 换 HttpOnly Cookie；CLI 头兜底 |
| 状态 | `ServerState` | `{pid, port, bootId, version, startedAt}` 的读写 |
| 存储 | `JdbiRunStore`、`WorkflowStore` | 中央库连接池、workflow head 与不可变 revision |
| 上下文 | `ServerContext` | 组合根：打开中央库、固定 boot 身份、向资源提供依赖，close 释放 |
| 接口 | `SystemResource`、`WorkflowResource` | JAX-RS 资源：路径、动词与媒体类型声明在方法上 |
| 序列化 | `Json` | 私有 mapper、`toJson`/`fromJson`/`parse`、`Instant` 固定输出 ISO-8601、`NON_NULL`、`JacksonJsonProvider` 与统一错误体 |
| 日志 | `Logging` | 启动时按 `log.level` 程序化安装 console appender；第三方库固定 WARN |
| 装配 | `ServerBootstrap` | 建 MuServer、装配资源与认证、启动后写状态文件 |

### 包结构

| 包 | 内容 |
|---|---|
| `io.github.devpulse.server` | `ServerMain`、`ServerBootstrap`、`ServerContext`：进程入口、启动装配与生命周期 |
| `.config` | `ServerSettings`、`ServerPaths`：启动参数与文件布局 |
| `.state` | `ServerState`：运行状态文件 |
| `.json` | `Json`：唯一的 Jackson mapper 与 JAX-RS provider |
| `.logging` | `Logging`：程序化 logback 配置 |
| `.http` | `Auth`、`AuthHandler`、`ApiException`、`ErrorEnvelope`：传输层 |
| `.api` | `SystemResource`、`WorkflowResource`、`WorkflowDto`、`Workspaces`：JAX-RS 资源与 DTO |

`Auth` 与 `ServerState` 不依赖 socket，可以在没有网络的测试里覆盖。`ServerContext` 参考 host-helper 的 `AppContext`：集中持有配置、存储与启动信息并管理生命周期；devpulse 用显式字段而不是 string-keyed bean map，因为依赖图只有一个 store，类型化访问更直接。

HTTP 层直接用 MuServer 自带的 JAX-RS（`RestHandlerBuilder`）：资源用 `jakarta.ws.rs` 注解声明路径与动词，请求/响应体是 record DTO，`Json` 是唯一的 Jackson 配置（`NON_NULL` 省略可选字段），`ApiException` 统一映射为错误信封。状态文件仍是固定小对象，字段逐个读写。

### workflow 注册表

启动时打开 `~/.devpulse/server.mv.db`（连接池）并迁移 schema。服务端是 workflow 内容的真相源，工作区里的 `.workflow/<id>.yaml` 是数字孪生：

- `GET /api/workflows`、`GET /api/workflows/{id}`（可带 `revision=`）、`GET /api/workflows/{id}/revisions` 读；
- `PUT /api/workflows/{id}` 写：每次推送追加一条不可变 revision 并前移 head，旧 revision 永不改写；
- `PUT` 用 HTTP 原生乐观锁：`If-Match` 更新、`If-None-Match: *` 创建；缺失 428，失败 412 并返回当前 head。

CLI 本地运行把 workflow id、路径与内容 SHA-256 写入 run 记录；`workflow_revision` 在服务端提交路径接通前为 `null`。

### 与参考实现的关系

结构参考 host-helper（App → AppContext → Bootstrap → Handler + 统一响应体），但：

- 不引入 zora-sso、zora-rdb 等库；
- 认证改为回环 Host 校验 + 启动 token/Cookie；CLI 用客户端头，无账号；
- 配置先由命令行参数承载，HOCON 配置层等出现第二个配置来源时再加。

### 原生镜像

原生镜像已推迟（`native.sh` 保留但不在发布路径）。上一轮曾在 GraalVM CE 25.0.2 下验证通过（11 项冒烟 + 原生 `server run` 端到端）；恢复时仍需重录反射元数据。服务端不是 native 的优先目标，HTTP JSON 因此采用 Jackson 而不是为反射做规避。

### 响应与错误

成功返回业务 JSON；失败统一 `{"error":{"code","message"}}`，`code` 复用 CLI 的失败分类（见 [服务端接口设计](../design/server-api.md)）。HTTP 状态只表达"请求是否成功"，任务失败属于运行结果。

## English

### Position

The server owns execution and persistence. Clients speak HTTP only: they never open the database and never spawn a task process.

### Layers

`ServerContext` is the composition root: it opens the pooled central database, fixes the boot identity, and hands itself to the resources; `ServerBootstrap` builds MuServer, registers the JAX-RS resources and the auth handler, and writes the state file. `ServerSettings` and `ServerPaths` describe startup settings and the files under `~/.devpulse`; `ServerState` reads and writes the state file. `SystemResource` and `WorkflowResource` are the JAX-RS resources, `WorkflowDto` their records, `Json` the single Jackson mapper/provider, and `ApiException` with `ErrorEnvelope` the uniform error contract. `Auth` and `ServerState` touch no socket, so tests cover them without a network.

### Workflow registry

The server opens `~/.devpulse/server.mv.db` pooled and migrates it at startup. It is the source of truth for workflow content; a workspace's `.workflow/<id>.yaml` is a twin: `GET /api/workflows`, `GET /api/workflows/{id}` (optionally `revision=`) and `GET /api/workflows/{id}/revisions` read; `PUT /api/workflows/{id}` appends an immutable revision and moves the head, never rewriting an old one. It uses HTTP-native optimistic locking: `If-Match` for updates and `If-None-Match: *` for creation; a missing precondition returns 428, a failed one 412 with the current head. A local CLI run records the workflow id, path and content SHA-256 on the run; `workflow_revision` stays `null` until the server submission path lands.

### Package layout

| Package | Contents |
|---|---|
| `io.github.devpulse.server` | `ServerBootstrap`, `ServerContext`: startup, assembly and lifecycle |
| `.config` | `ServerSettings`, `ServerPaths`: startup settings and file layout |
| `.state` | `ServerState`: the run-state file |
| `.json` | `Json`: the single Jackson mapper and JAX-RS provider |
| `.logging` | `Logging`: programmatic logback configuration |
| `.http` | `Auth`, `AuthHandler`, `ApiException`, `ErrorEnvelope`: transport layer |
| `.api` | `SystemResource`, `WorkflowResource`, `WorkflowDto`, `Workspaces`: JAX-RS resources and DTOs |

### Relation to the reference implementation

The layering follows host-helper without its company libraries: a Host check plus a per-boot token/cookie for browsers (the CLI keeps a client header) instead of zora-sso, and command-line configuration until a second configuration source appears. `ServerContext` plays the role of the reference `AppContext`: one composition root owns the configuration, store and boot identity, and resources receive it; devpulse uses typed accessors instead of a string-keyed bean map because the graph is a single store. The HTTP layer uses MuServer's built-in JAX-RS (`RestHandlerBuilder`): resources declare paths and verbs with `jakarta.ws.rs` annotations, request and response bodies are record DTOs, `Json` is the single Jackson configuration with a small `toJson`/`fromJson`/`parse` codec surface; the mapper is private, `NON_NULL` omits optional fields, and `Instant` fields are pinned to ISO-8601 strings. `ApiException` maps to the error envelope. The state file remains a tiny fixed object read and written field by field.

### Native image

The native image is deferred (`native.sh` stays but is not on the release path). It was verified once under GraalVM CE 25.0.2 (the smoke suite plus a native `server run` round trip); resuming it still requires re-recording the reflection metadata. The server is not a native priority, which is why its HTTP JSON uses Jackson instead of avoiding reflection.

### Responses and errors

Success returns the business JSON; failures return `{"error":{"code","message"}}` with codes reused from the CLI's failure classes. HTTP status says whether the request succeeded; a failed task is a run outcome.
