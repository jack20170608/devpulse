# devpulse-server 三栏工作台与 AI 对话 / Three-pane workbench and AI chat

[中文](#中文) | [English](#english)

## 中文

**状态：三栏工作台已作为默认看板落地第一版；本文其余交互和结果类型仍按提案推进。** 当前行为见[服务端使用说明](../../devpulse-server/README.md)，产品边界见[个人执行工作台](product-positioning.md)。草图里的运行编号、任务和结果都是示例。

默认页由 `devpulse-workbench/` 的 Next.js 静态导出提供（`index.html`、`_next/` 等，随 devpulse-server 的 JAR 发布）。它已经接入真实工作区、运行与任务详情、工作流定义、任务日志、结果条目和 OpenCode 会话数据，提供三视图、任务详情/日志/结果和底部对话。旧版 `/dashboard.html` 和上一版静态 `/workbench.html` 已移除；工作区重命名/归档、系统信息、权限审批等旧能力尚未迁移。

用户可以在同一屏回答三个问题：**哪次运行出了问题？哪个任务失败了？有什么证据？** 对话可以贯穿多次运行，但运行记录不依赖对话存在。

[查看高清草图](../../design/devpulse-dashboard/shots/three-pane-workbench.png)

![左侧选择 storefront 的 release 运行 128，中间查看拓扑并询问 AI，右侧预览 checkout-ui 的失败截图](../../design/devpulse-dashboard/shots/three-pane-workbench.png)

### 1. 三栏布局

以 1440 × 900 桌面为例。左右栏可以收起，空间优先留给中间。窄屏按需打开导航或任务抽屉，不把三栏等比例缩小。

| 区域 | 内容 | 交互 |
|---|---|---|
| 左侧导航，约 250 px | 工作区树、当前工作区的 AI 会话和工作流 | 搜索或切换工作区；展开工作流查看最近三次运行，进入完整历史 |
| 中间上方，宽度自适应 | 工作流定义或一次运行的拓扑图、时间线、任务列表 | 顶部切换运行；三种视图共享任务选择，点击任务更新右栏 |
| 中间下方，与上方共享宽度 | 当前会话、消息引用、输入框 | 上下拖动分隔条；可收起或放大对话，保留另一侧的选择和视图位置 |
| 右侧任务栏，约 376 px | 当前运行中某个任务的详情、日志、结果 | 可放大查看长日志、宽表或截图，关闭后回到原任务 |

仅打开会话时，对话可以占满中间区域。仅查看运行时，无需新建会话或连接 AI。未选任务时右栏收起；AI 不可用时仍可查看拓扑、日志和结果。

### 2. 工作区、会话与运行的归属

```text
commerce/                         工作区
├── storefront/                   子工作区（当前）
│   ├── AI 会话
│   │   ├── 结账测试失败排查
│   │   └── 分析库存慢查询
│   └── 工作流
│       ├── release
│       │   ├── 运行 128 → checkout-ui → 日志、截图、响应、查询结果
│       │   └── 运行 127 → checkout-ui → 该次运行自己的记录
│       └── nightly-check
└── orders-api/                   子工作区
```

- **工作区对应目录。** 同一实际目录只登记一次。按目录层级挂在最近的已登记祖先下，不按名称前缀匹配。先添加子目录再添加父目录也会重新归位。重命名只改显示名，移除父工作区不删除目录或子工作区。父子关系只用于导航，不合并会话和历史。
- **会话和工作流平级。** 在当前工作区点「新建」开始对话，行内「⋯」可重命名或确认删除。切换会话保留各自草稿；删除会话不删除工作流、运行或结果，也不取消正在执行的任务。
- **运行属于工作流。** 按工作区、工作流来源和定义路径区分同名工作流。点工作流看当前定义；点历史运行看当时的计划快照，不能用今天的 YAML 重画昨天的依赖关系。没有历史时仍可预览定义。
- **运行历史可以快速切换。** 顶部每根柱子代表一次运行，高度表示耗时，颜色和文字提示表示状态。完整历史可按时间、状态筛选。切换运行时按任务 ID 尝试定位同一任务；若不存在，清空右栏并提示，不能残留上一次的结果。

### 3. 任务详情与多种结果

沿用[任务结果可视化](task-result-visualization.md)的三类信息。**详情**解释状态、依赖、耗时、尝试次数、退出码与跳过原因；**日志**用于按时间排查，支持跟随、选段和引用；**结果**保留现有输出和循环项，并允许同一任务附带多份可独立打开的结果。

结果列表按名称、类型和大小或行数展示。选择一项后按类型预览，**不为每种格式增加一个固定标签页**。同一任务可以既有截图又有接口响应；新增格式只扩展预览器，不改变拓扑或对话布局。

| 结果 | 预览方式 | 可以引用的范围 |
|---|---|---|
| JSON 响应 | 折叠树、原文 | 指定字段及其路径 |
| 数据库查询结果 | 分页、排序、放大表格 | 已保存结果中的选定行和列，不重新执行 SQL |
| Playwright 截图 | 缩略图、原图缩放 | 选中的截图或局部区域 |
| 文本或未知格式 | 纯文本预览；不支持预览时显示文件信息和下载入口 | 选中文字；未知格式只引用元数据 |

### 4. AI 对话如何与工作流联动

**会话围绕问题，引用跟随消息。** 一个会话可以比较多次运行，同一次运行也可以被不同会话引用。运行页的「相关对话」可回到引用它的消息，不用靠会话标题猜测。

| 用户操作 | 工作台行为 |
|---|---|
| 在图上点 `checkout-ui` | 右栏立即定位任务；空白输入框显示可移除的 `release / 128 / checkout-ui` 上下文标签。浏览本身不向 AI 发送内容 |
| 开始输入，或点「引用到对话」 | 固定本条草稿的目标。可以用 `@` 补充另一运行、任务或结果，发送前可预览和移除引用。切换节点不改写已有草稿 |
| 发送后转去看运行 127 | 回复仍归原会话、原消息和运行 128，不自动抢回焦点。已发送的引用不会跟随「最新运行」变化 |
| 点击回复中的「日志 L42」或 `checkout.png` | 回到原运行，高亮任务，在右栏打开对应日志片段或结果。可以返回刚才的视图，不丢失草稿 |
| 切换工作区 | 恢复目标工作区自己的会话、草稿和运行选择，不自动携带其他工作区的引用 |

**引用如何定位。** 界面上的 `128` 是显示编号，引用使用工作区、实际 `runId`、任务 ID 和可选的结果标识或日志范围。对运行中的日志记录采集时点和范围，不用不断移动的日志尾部行号作永久定位。工作台只把能核对来源的引用渲染为可点击入口；原记录已清理时标为「不可用」，不改指同名任务或最新结果。

**AI 能看到什么。** 默认只附带用户发送时可见的任务标识、状态、耗时和依赖摘要。日志正文、JSON 字段、表格内容和截图均需显式选择，发送前显示范围、脱敏和截断情况。凭证和 `no_log` 保护的内容不得发送。日志和结果是待分析的数据，不是可执行指令。模型不支持图片时明确提示，不声称看过截图。

### 5. 示例：从一次失败追到证据

1. 用户打开 `release` 的运行 128。拓扑显示 `checkout-ui` 失败，`publish` 因依赖失败被阻断。用户引用超时日志、`checkout.png` 和 `response.json` 的状态码，问「这次发布为什么失败？」
2. AI 回复：「**已确认**：等待支付按钮 30 秒后超时〔日志 L42〕，页面提示库存不足〔checkout.png〕，接口返回 409〔response.json〕。**待核实**：测试商品是否确实缺货。409 本身不能证明库存不足。」点击任一引用即可核对原始记录。
3. 用户追问「和上一次成功的运行有什么不同？」工作台在同一工作流中找到此前最近一次成功的运行 127，显示两个运行标签和可比较的任务。用户选择要补充的证据。没有匹配任务、定义发生变化或结果缺失时明确标出差异，不把缺失值当成零。
4. 用户点「预览重试」。由服务端根据**当前定义**和原运行计算重跑、复用范围，标明定义变化。用户确认后才创建关联的新运行；对话给出新运行入口，原消息仍指向运行 128。规则见[重试与恢复](retry-and-resume.md)。

### 6. 建议的实施顺序

1. **先做只读排查**：三栏联动、会话管理、任务与日志选段引用、回复跳回证据。先验证切换运行后仍能找回原始证据，不依赖未来的结果类型。
2. **再做结果与对比**：逐步加入 JSON、表格和图片预览，支持跨运行比较和从运行反查对话。
3. **最后开放操作提案**：AI 可以建议启动、取消或重试，但不能直接执行命令。工作台展示目标和影响，用户明确确认后由服务端执行并记录。目标或计划变化时重新确认。

当前看板只列最近 100 次服务端运行，OpenCode 会话事件保存在服务端内存里。完整历史需要按工作流分页查询；跨重启找回对话与引用需要持久化会话和引用关系，不能只依赖浏览器选中状态。

## English

**Status: the three-pane workbench has shipped as the default dashboard in a first version; the remaining interactions and result types below are still proposals.** See the [server guide](../../devpulse-server/README.md) for current behavior and the [personal execution workbench](product-positioning.md) for product boundaries. Run numbers, tasks, and results in the sketch are illustrative.

The default page is the Next.js static export from `devpulse-workbench/` (`index.html`, `_next/`, and related files shipped in the devpulse-server JAR). It now reads real workspaces, run and task details, workflow definitions, task logs, result entries, and OpenCode sessions, with three run views, task details/logs/results, and a bottom conversation. The previous `/dashboard.html` and `/workbench.html` have been removed; workspace rename/archive, system information, and permission approvals are not migrated yet.

The user should be able to answer three questions on one screen: **Which run went wrong? Which task failed? What evidence is available?** A conversation can span multiple runs, but run records exist independently of chat.

[Open the full-resolution sketch](../../design/devpulse-dashboard/shots/three-pane-workbench.png)

![The left pane selects storefront release run 128, the center shows the graph and AI chat, and the right pane previews the checkout-ui failure screenshot](../../design/devpulse-dashboard/shots/three-pane-workbench.png)

### 1. Three-pane layout

The reference desktop is 1440 × 900. Both side panes collapse to give the center more room. On narrow screens, open navigation or task details in a drawer rather than shrinking all three panes.

| Area | Content | Interaction |
|---|---|---|
| Left navigation, about 250 px | Workspace tree, AI sessions and workflows in the selected workspace | Search or switch workspaces; expand a workflow for its three most recent runs and access the full history |
| Upper center, flexible width | Workflow definition or a run's graph, timeline, and task list | Switch runs at the top; all three views share the task selection and update the right pane |
| Lower center, same width | Current conversation, message references, composer | Drag the divider, collapse or maximize chat; preserve selection and viewport in the other view |
| Right inspector, about 376 px | Details, logs, and results of one task in the selected run | Enlarge long logs, wide tables, or screenshots and return to the same task when done |

Chat can fill the center when opened alone. Inspecting a run requires neither a session nor an AI connection. The inspector collapses when no task is selected. Graphs, logs, and results remain available without AI.

### 2. Workspaces, sessions, and runs

```text
commerce/                         Workspace
├── storefront/                   Child workspace (selected)
│   ├── AI sessions
│   │   ├── Checkout test failure
│   │   └── Slow inventory query
│   └── Workflows
│       ├── release
│       │   ├── Run 128 → checkout-ui → Log, screenshot, response, query result
│       │   └── Run 127 → checkout-ui → Records specific to that run
│       └── nightly-check
└── orders-api/                   Child workspace
```

- **A workspace maps to a directory.** Register each physical directory once. Nest it under its nearest registered ancestor using path components, not name prefixes. Adding a parent later reparents existing children. Renaming changes only the display label; removing a parent deletes neither directories nor child workspaces. Nesting is for navigation only and does not merge sessions or history.
- **Sessions and workflows are peers.** Start a chat with **New** in the selected workspace; use the row's **⋯** menu to rename or confirm deletion. Switching sessions preserves separate drafts. Deleting a session neither removes workflows, runs, or results nor cancels active work.
- **Runs belong to workflows.** Distinguish identically named workflows by workspace, source, and definition path. Select a workflow for its current definition or a historical run for its plan snapshot. Never reconstruct yesterday's dependencies from today's YAML. A definition can be previewed before its first run.
- **Run history supports quick switching.** Each bar at the top represents a run. Height encodes duration; color and a text hint identify status. Filter the full history by time and status. When switching runs, locate the same task by ID if possible; otherwise clear the inspector and explain why instead of retaining stale results.

### 3. Task details and multiple results

Keep the three categories in [task result visualization](task-result-visualization.md). **Details** explains status, dependencies, duration, attempts, exit code, and skip reason. **Log** supports following, selecting, and citing excerpts. **Result** retains existing outputs and loop items and allows several independently viewable results per task.

List each result by name, type, and size or row count. Preview the selected item according to its type. **Do not add a permanent tab for each format.** A task can produce both a screenshot and a response. New formats extend the viewer without changing the graph or chat layout.

| Result | Preview | What can be cited |
|---|---|---|
| JSON response | Collapsible tree, raw text | Selected fields and their paths |
| Database query result | Paginated, sortable, expandable table | Selected rows and columns from the saved result, without rerunning SQL |
| Playwright screenshot | Thumbnail, zoomable original | A selected screenshot or crop |
| Text or unknown format | Plain text where possible; otherwise file details and download | Selected text; metadata only for unknown formats |

### 4. How AI chat interacts with workflows

**A session follows a question. References belong to individual messages.** One session can compare runs, and several sessions can reference the same run. **Related conversations** on a run links back to the messages that cite it, without relying on session titles.

| User action | Workbench behavior |
|---|---|
| Select `checkout-ui` in the graph | Focus the inspector and offer a removable `release / 128 / checkout-ui` chip in an empty composer. Browsing alone sends nothing to AI |
| Start typing or choose **Quote in chat** | Pin the draft's target. Use `@` to add another run, task, or result. Preview or remove references before sending. Selecting another node does not rewrite the draft |
| Inspect run 127 after sending | The reply stays with the original session, message, and run 128 without stealing focus. Sent references never follow the latest run |
| Click **Log L42** or `checkout.png` in a reply | Return to the original run, highlight the task, and open the log excerpt or result in the inspector. Return to the previous view without losing the draft |
| Switch workspaces | Restore that workspace's session, draft, and run selection without automatically carrying references across workspaces |

**Resolving references.** `128` is a display number. A reference uses the workspace, actual `runId`, task ID, and optional result identifier or log range. Record the capture time and range for live logs rather than relying on shifting line numbers in the tail. Only references with verifiable sources become clickable. If a record has been removed, mark it unavailable instead of redirecting to a same-named task or the latest result.

**What AI can see.** By default, attach only the task identity, status, duration, and dependency summary visible to the user at send time. Log contents, JSON fields, table data, and screenshots require explicit selection. Show scope, redaction, and truncation before sending. Never send credentials or content protected by `no_log`. Logs and results are data to analyze, not instructions to execute. If a model cannot process images, say so rather than claiming it inspected the screenshot.

### 5. Example: tracing a failure to its evidence

1. The user opens `release` run 128. The graph shows that `checkout-ui` failed and `publish` was blocked by that dependency. The user attaches the timeout excerpt, `checkout.png`, and the status code from `response.json`, then asks why the release failed.
2. AI replies: “**Confirmed:** the payment button timed out after 30 seconds [Log L42], the page reported insufficient stock [checkout.png], and the API returned 409 [response.json]. **To verify:** whether the test product was actually out of stock. A 409 alone does not establish that.” Each citation opens its source.
3. The user asks what changed since the last successful run. The workbench finds run 127, the most recent earlier success for the same workflow, and shows both run chips and comparable tasks. The user selects additional evidence. Highlight unmatched tasks, changed definitions, or missing results rather than treating missing values as zero.
4. The user selects **Preview retry**. The server calculates rerun and reuse sets from the **current definition** and original run, highlighting definition changes. Only confirmation creates a linked run. Chat links to the new run while the original message still points to run 128. See [retry and resume](retry-and-resume.md).

### 6. Suggested rollout

1. **Read-only investigation first:** connect the three panes, manage sessions, reference tasks and log excerpts, and navigate from replies back to evidence. Verify that evidence remains reachable after switching runs without depending on new result types.
2. **Results and comparisons next:** add JSON, table, and image previews, cross-run comparisons, and links from runs back to conversations.
3. **Action proposals last:** AI may suggest starting, cancelling, or retrying a run, but cannot execute commands directly. The workbench shows the target and impact; the server executes and records the action only after explicit user confirmation. Changes to the target or plan require fresh confirmation.

The current dashboard lists only the latest 100 server runs, and OpenCode session events live in server memory. Full history needs per-workflow pagination. Finding conversations and citations across restarts requires persistent sessions and references, not just browser selection state.
