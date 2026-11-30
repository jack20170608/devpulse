# devpulse-storage 使用说明 / devpulse-storage usage

[中文](#中文) | [English](#english)

## 中文

[项目首页](../readme.MD) | [存储设计](../docs/design/relational-storage.md)

`devpulse-storage` 提供运行状态的关系型持久化：运行、任务、依赖边、daemon 实例与跨运行复用索引，使用 H2 + JDBI，schema 迁移是按版本编号的 SQL 文件，位于 `src/main/resources/db/migration/`，由 `Schema` 按序应用。该模块不注册命令，由 `devpulse-execution` 与 `devpulse-plugin/bash` 使用。

### 包结构

| 包 | 内容 |
|---|---|
| `io.github.devpulse.storage` | 公共端口：`RunStore`、`RunQueries`、`WorkflowStore`、`WorkflowConflictException` |
| `io.github.devpulse.storage.model` | 跨边界传递的 record、key 与 summary，不含 SQL/JDBI |
| `io.github.devpulse.storage.schema` | `Schema`：按顺序应用 SQL 基线并记录版本 |
| `io.github.devpulse.storage.jdbi` | JDBI 实现：`JdbiRunStore`、`JdbiRunQueries`、`Bindings`、`SqlGenerator`、`TableDescription` |
| `io.github.devpulse.storage.jdbi.dao` | 每张表一个 DAO，以及共享的 `BaseDao` |

## English

[Project home](../readme.MD) | [Storage design](../docs/design/relational-storage.md)

`devpulse-storage` provides relational persistence for run state: runs, tasks, dependency edges, daemon instances, and the cross-run reuse index, backed by H2 via JDBI. Migrations are numbered SQL files under `src/main/resources/db/migration/`, applied in order by `Schema`. The module registers no commands; the execution layer and the Bash adapter use it.

### Package layout

| Package | Contents |
|---|---|
| `io.github.devpulse.storage` | Public ports: `RunStore`, `RunQueries`, `WorkflowStore`, `WorkflowConflictException` |
| `io.github.devpulse.storage.model` | Records, keys and summaries crossing the boundary; no SQL or JDBI |
| `io.github.devpulse.storage.schema` | `Schema`: applies the SQL baseline in order and records the version |
| `io.github.devpulse.storage.jdbi` | JDBI implementation: `JdbiRunStore`, `JdbiRunQueries`, `Bindings`, `SqlGenerator`, `TableDescription` |
| `io.github.devpulse.storage.jdbi.dao` | One DAO per table plus the shared `BaseDao` |
