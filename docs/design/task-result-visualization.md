# Task result visualization / 任务结果可视化

[中文](#中文) | [English](#english)

## 中文

任务执行结果分三层展示，避免把“状态”和“原始日志”混在一起：

```text
Details  -> 任务是什么、何时运行、依赖、耗时、错误、daemon 健康
Result   -> 语言层结果：outcome、返回值、输出、stdout/stderr、跳过原因、循环项
Log      -> 持久化的完整任务日志（受 64 KiB 预览窗口限制）
```

### Result 面板

选中 DAG / Timeline / Tasks 中的任务后，右侧 Task details 的 **Result** 标签展示：

```text
┌ Outcome: SUCCESS   Attempts: 3 ┐
│ Exit: 0             Duration: 2s │
├ Outputs ────────────────────────┤
│ key = value                     │
├ stdout ─────────────────────────┤
│ 0 lines · 0 B                   │
├ stderr ─────────────────────────┤
│ ...                             │
└─────────────────────────────────┘
```

- **Outcome**：`SUCCESS`、`SKIPPED`、`FAILED`、`CANCELLED`，使用与 DAG 节点一致的颜色。
- **Attempts / Exit / Duration / Daemon**：实际尝试次数、退出码、耗时和 daemon 健康。
- **Outputs**：声明的任务输出键值；空结果不显示伪造的 `0`。
- **stdout / stderr**：分别显示预览、行数/字节数和截断标记。展示的是结果记录中的 64 KiB UTF-8 前缀；完整输出仍在 Log 标签和磁盘日志中。
- **Error**：失败原因；`failed_when`、断言、表达式错误和 daemon 丢失会保留。
- **Skipped**：用可读文案区分 `CONDITION_FALSE`、`DEPENDENCY_FAILED`、`EMPTY_LOOP`、`ALL_ITEMS_SKIPPED`、`ARGUMENT_SKIP`、`END_PLAY`。
- **Loop results**：每个 item 一张卡片，显示 item 值、outcome、attempts、exit、跳过原因、该 item 的 stdout/stderr 和 outputs；不会把 loop 展开成 DAG 节点。
- **no_log**：stdout/stderr 为空；Result 面板只显示“No output captured”，不会展示敏感文本。

### 图、时间线和任务表

- **Graph**：节点颜色/描边表示 state；tooltip 显示 action、outcome 和可读的 skip reason。
- **Timeline**：保持每个任务一行，时间条表示耗时；结果细节进入 Result 面板。
- **Tasks**：增加 `Action` 和 `Outcome` 列，便于按失败/跳过原因扫描。
- **Run stats**：统计 Done / Running / Failed / Skipped / Cancelled / Pending；主动跳过与依赖阻断分开。

### 前端文件结构

```text
devpulse-workbench/src/
├── components/         # 工作台、DAG/时间线/任务表、任务详情、对话
├── data/workbench.ts   # API 类型、运行/任务适配、结果条目
└── lib/devpulse.ts     # 同源 /api 客户端
devpulse-server/src/main/resources/static/
├── index.html          # `npm run build:server` 生成的 Next.js 静态入口
└── _next/              # 生成的 JS、CSS 与字体资源
```

MuServer 的 `ResourceHandlerBuilder.classpathHandler("/static")` 在 `/` 返回生成的 `index.html`，并通过 `/_next/...` 提供静态资源；页面直接调用同源的 `/api`。

### 数据边界

- 完整结果只在 `GET /api/runs/{id}` 的详情快照中返回；列表快照省略 result JSON 以保持轻量。
- `stdout`/`stderr` 是每次尝试最多 64 KiB 的 UTF-8 前缀，带截断标记；完整任务日志单独提供。
- 当前只保留最终结果，不保存每个 attempt 的 stdout/stderr；retry 次数和最终结果可查。
- `no_log` 的任务不写入输出文本，但声明的 `outputs` 仍可供下游 register 使用。
- daemon 的 stdout 由其日志文件管理；`no_log` 不适用于 daemon。

### 仍可扩展

- 每个 attempt 的可展开时间线（当前只保留最终结果）。
- 历史运行的结果 diff / 并排比较。
- stdout/stderr 搜索、行号、下载和复制按钮。
- 循环项的筛选、失败项优先排序和大结果虚拟列表。
- 自定义结果 schema 的渲染（例如表格、JSON tree、Markdown）。

## English

Task results are presented in three layers so state, structured result, and raw logs do not blur together:

```text
Details  -> what the task is, when it ran, dependencies, duration, errors, daemon health
Result   -> language result: outcome, return values, outputs, stdout/stderr, skip reason, loop items
Log      -> persisted full task log (preview window remains 64 KiB)
```

### Result panel

Selecting a task in Graph, Timeline, or Tasks opens the Task details inspector; the **Result** tab shows:

```text
┌ Outcome: SUCCESS   Attempts: 3 ┐
│ Exit: 0             Duration: 2s │
├ Outputs ────────────────────────┤
│ key = value                     │
├ stdout ─────────────────────────┤
│ 0 lines · 0 B                   │
├ stderr ─────────────────────────┤
│ ...                             │
└─────────────────────────────────┘
```

- **Outcome**: `SUCCESS`, `SKIPPED`, `FAILED`, or `CANCELLED`, using the same badge styling as the graph.
- **Attempts / Exit / Duration / Daemon**: actual attempts, exit code, elapsed time, and daemon health.
- **Outputs**: declared task outputs; missing values are not fabricated.
- **stdout / stderr**: separate previews with line/byte counts and truncation markers. They show the recorded 64 KiB UTF-8 prefixes; the complete output remains in Log and on disk.
- **Error**: failure reason, including `failed_when`, assertion, expression, and daemon-loss failures.
- **Skipped**: human-readable labels for `CONDITION_FALSE`, `DEPENDENCY_FAILED`, `EMPTY_LOOP`, `ALL_ITEMS_SKIPPED`, `ARGUMENT_SKIP`, and `END_PLAY`.
- **Loop results**: one card per item with item value, outcome, attempts, exit, skip reason, per-item stdout/stderr, and outputs; loops never add DAG nodes.
- **no_log**: stdout/stderr is empty; the Result panel shows only “No output captured” and never renders sensitive text.

### Graph, timeline, and task table

- **Graph**: node color/stroke reflects state; the tooltip carries action, outcome, and a readable skip reason.
- **Timeline**: one row per task remains; the Result panel owns result details.
- **Tasks**: adds `Action` and `Outcome` columns for faster failure/skip scanning.
- **Run stats**: Done / Running / Failed / Skipped / Cancelled / Pending; intentional skips and dependency blocking stay distinct.

### Frontend file layout

```text
devpulse-workbench/src/
├── components/         # workbench, graph/timeline/task table, task detail, chat
├── data/workbench.ts   # API types, run/task adapters, result entries
└── lib/devpulse.ts     # same-origin /api client
devpulse-server/src/main/resources/static/
├── index.html          # Next.js export entry generated by `npm run build:server`
└── _next/              # generated JS, CSS, and font assets
```

MuServer's `ResourceHandlerBuilder.classpathHandler("/static")` serves the generated `index.html` at `/` and the static assets under `/_next/...`; the page calls the same-origin `/api` directly.

### Data boundaries

- Full results are returned only by `GET /api/runs/{id}` detail snapshots; list snapshots omit result JSON to stay lightweight.
- `stdout`/`stderr` are up to 64 KiB UTF-8 prefixes per attempt with truncation flags; full task logs are separate.
- Only the final result is retained; per-attempt stdout/stderr is not stored. Retry counts and the final result remain visible.
- `no_log` tasks write no output text, while declared `outputs` remain available to downstream registers.
- Daemon stdout is managed by its log file; `no_log` does not apply to daemons.

### Future extensions

- Per-attempt expandable timelines (currently only the final result is kept).
- Result diff/side-by-side comparison across runs.
- stdout/stderr search, line numbers, download, and copy actions.
- Loop item filtering, failure-first ordering, and virtualized large result lists.
- Custom result schemas (table, JSON tree, Markdown).
