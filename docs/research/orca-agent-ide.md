# Orca 研究 / Orca research

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

**状态 / Status**：外部观察，未采纳 / External observation, not adopted（2026-12-09）

本文回答四个问题：Orca 是什么；它怎样把多个 CLI agent 变成可管理的执行面；它的证据与边界有多强；对 devpulse（个人执行工作台）意味着什么。

## 中文

### 1. 结论

1. **定位**：Orca（[stablyai/orca](https://github.com/stablyai/orca)）是 Stably 团队的开源（MIT）**agent 开发环境 / agent IDE**。它把 Claude Code、Codex、Cursor CLI 等命令行 agent 放进各自独立的 git worktree，在一个桌面窗口里同时运行、观察状态、评审 diff、提交和推送；再向上扩展出远程 runtime、移动端、bots、定时自动化和一套多 agent 编排协议。它不提供模型，不替代 git，也不做托管 VPS。
2. **数据**：2026-03-17 建仓，截至 2026-12-09 最新版本 v1.4.301；GitHub 约 168,632 stars、10,825 forks、12,395 open issues；MIT 协议；桌面支持 macOS/Windows/Linux，另有 iOS/Android 移动端和 `orca`/`orca-ide` CLI。版本号在约三个月内从 1.4.199（2026-09-09）走到 1.4.301，接近每日发布。
3. **机制**：三层架构——**隔离层**每任务一个 git worktree（创建、setup、评审、归档/删除的生命周期）；**agent 适配层**终端进程 + ACP 结构化聊天 + hooks/OSC 7501 状态通道；**编排层**Run / Task / Dispatch / Message / Decision gate 的持久协议，全部通过 CLI 暴露。终端 PTY 由独立 daemon 持有，关掉 app 不杀 agent。
4. **证据**：工程密度高——daemon socket 归属不变量、OSC 7501 逐 agent 逐版本验证矩阵、20 个 ACP dialect 加逐场景 JSONL fixtures、编排的 settled/ended/destroyed 退场语义，都有文档和测试支撑。但产品仍在快速变化：orchestration、remote servers、hibernation 明确标注 experimental/beta；默认给 agent 全权（跳过权限确认），官方也承认 worktree 不是安全沙箱。
5. **对 devpulse**：不是竞品，而是“agent 侧控制台”的参考实现。值得借鉴 worktree 生命周期、状态双通道、编排权威与退场语义、版本匹配的 skills 交付、MCP 统一注入、纯文件记忆；不应跟随其全权默认、多端/云中继范围和 Electron 的复杂度。devpulse 的差异化仍是确定性 DAG、运行证据和单用户本地优先。
6. **一句话**：Orca 证明多 agent 并行的瓶颈不在模型，而在隔离、状态与收尾；devpulse 恰好在这三件事上有确定性执行与证据，两者可以组合而不是互斥。

### 2. 它是什么

Orca 把自己称为 **agent development environment**（ADE），宣传语是“Bots inside your agent IDE”。核心形态：

| 表面 | 内容 |
|------|------|
| 桌面 app | Electron + React：worktree 侧栏、终端分屏、内置编辑器/diff、浏览器、手机模拟器 |
| 移动端 | iOS/Android 配对桌面或远程 runtime，查看/接管 agent |
| 远程 runtime | 桌面 app 或 `orca serve` 作为 server，笔记本/浏览器/手机作为客户端 |
| CLI | `orca`（Linux 为 `orca-ide`）控制 worktree、终端、agent、文件和浏览器 |
| 编排 | coordinator/worker 多 agent Run，任务 DAG、消息、决策门 |
| Bots | 在 Slack / Linear / GitHub / 聊天里接活的“AI 同事”，跑在你自己电脑上 |
| 自动化 | cron/RRULE 定时跑 prompt，带 precheck 和运行历史 |
| 技能与 MCP | 版本匹配的 skills 分发；按 host/repo/bot 统一注入 MCP server |

它支持“任何 CLI agent”，官方预置并深度集成的有三十多个（Claude Code、Codex、Grok、Cursor、Copilot、OpenCode、Gemini、Antigravity、Kimi、Qoder、DeepSeek Harness 等），其中一部分走结构化 Chat UI，一部分只做终端加状态检测。

**DSH 关系**：官方支持 DeepSeek Harness，使用 `dsh --profile acp` 作为结构化聊天入口；终端模式则通过 `dsh-tui` 加 hooks/status/questions/resume。`src/main/dsh/dsh-acp-launch-spec.ts` 是一个完整的 ACP 接入样例（见 3.2）。

**同名区分**：Linux 桌面环境自带的 GNOME Orca 是屏幕阅读器；[kimtth/agent-orca-cli](https://github.com/kimtth/agent-orca-cli) 是另一个技能管理 CLI；微软研究院 2023 年的 Orca 是小模型项目。本文均不指它们。

安装：`brew install --cask stablyai/orca/orca`（macOS）、AUR `stably-orca-bin`、官网下载 AppImage/exe/dmg；移动端走 App Store / Google Play。个人使用免费，模型订阅与 API key 自备。

### 3. 核心机制

#### 3.1 Worktree：隔离单元与生命周期

Orca 把“一个任务”直接落成一个真实的 `git worktree`，这是它和普通终端多开工具的分水岭：

- **创建**：对话框立即关闭，`git fetch` + `git worktree add` 在后台执行，带进度、取消和重试；失败可恢复，不阻塞 UI。
- **起点**：base ref（通常 `origin/main`）加 start-from ref（本地分支、commit SHA、远端分支）；分支名可从任务名或关联的 GitHub PR / GitLab MR / Linear / Jira 条目推导，冲突时自动加数字后缀。
- **初始化**：`orca.yaml` 的 `scripts.setup`（如 `pnpm install`）在新建 worktree 里执行，失败默认阻塞，可配 `wait-for-setup`；`.worktreeinclude` 把 gitignored 的文件原样复制进新 worktree；共享目录（`worktree.sharedDirectories`）用 APFS clone 或符号链接避免重复安装依赖。
- **评审**：diff 以 start-from 为基准；支持 Annotate AI Diff（把行内评论批量发回 agent）、Attribution（逐行标记 AI/人类来源），以及 commit/push/PR。
- **收尾**：archive/delete 删除 worktree，单分支工作树会连分支一起删；`orca workspace cleanup preview|run|report` 可按规则批量清理；未合并的分支默认保留。
- **边界**：worktree 隔离的是文件与分支，不是安全边界。官方明确说“worktree 是隔离的 checkout，不是安全沙箱：agent 仍能访问进程可访问的文件和网络”，并且默认给 agent 传全权参数（Claude `--dangerously-skip-permissions`、Codex `--dangerously-bypass-approvals-and-sandbox`、Gemini `--yolo`）。

这套流程的可迁移点是：**创建/初始化/评审/归档是一条有状态的生命周期**，而不是一次 `git worktree add` 命令；状态要能被 UI 查询、被 CLI 操作、被清理规则审计。

#### 3.2 Agent 接入：终端、ACP 与状态通道

Orca 对 agent 的接入有三层，彼此可降级：

1. **终端进程**：任何 CLI 都能跑；Orca 负责 cwd、环境、启动参数、凭据转发和 PTY。PTY 归 daemon 所有，所以 Cmd-Q、自动更新重启、app 崩溃都不杀 agent；机器重启才丢进程，布局和 scrollback 仍能恢复。
2. **ACP 结构化聊天**：实现了 Agent Client Protocol（ACP，JSON-RPC over stdio），自己写 transport、JSON-RPC peer 和生成的协议类型，没有依赖 ACP SDK；`src/main/acp/` 下有 20 个 per-agent dialect（Grok、Gemini、DSH、OpenCode、Copilot、Cursor、Kimi、Qoder 等），每个 dialect 声明能力差异：能否原地 steer、是否有独立 permission 配置、effort 如何映射、子 agent/后台任务怎么停、usage 何时可信。Claude Code 和 Codex 另有各自的 JSON 流适配（`src/main/claude/`、`src/main/codex/`、`src/main/jsonl-rpc/`）。
3. **状态通道**：两条来源写进同一个状态存储——(a) 托管 hooks 向回环 hook server POST 状态、prompt、工具名/入参、回复、provider session id、模型、子 agent；(b) **OSC 7501**（Program Status Protocol）从 PTY 输出里读 agent 自报状态，必要时回答 `OSC 7501 ; ?` 探测。hooks 优先，OSC 兜底，OSC 的 progress/message 作为 facet 附加展示。hooks 端点写盘并在每次调用时重新加载，所以长会话跨 app 重启仍能回报。

**DSH 接入样例**（`src/main/dsh/dsh-acp-launch-spec.ts`）值得单独看：

- 启动命令固定为官方 `dsh --profile acp`，忽略“终端命令”设置（终端模式用 `dsh-tui`），最低版本 0.2.0；
- 按 `DSH_HOME` 做账号绑定，安装目录在 macOS 下找 `DeepSeek Harness.app/Contents/Resources/runtime/cli/bin`、`~/.local/bin`、`/usr/local/bin`；
- 启动前清洗 `DSH_PERMISSION_MODE`，权限由 Orca 的聊天权限模式决定；
- 模型发现用临时 listing 会话，并通过 `--patch` 把该会话的持久化重定向到临时目录，不污染用户历史；
- 会话恢复用 `-r/--resume`；DSH 的 `session/resume` 不回放 transcript，所以恢复策略是 resume 而不是 replay。

这套“launch spec + dialect + transport”的分层很清楚：**每个 agent 的差异收敛在声明式配置里，主流程（会话、turn、steer、权限、时间线）保持统一**。对准备做 ACP 宿主的 devpulse，这是最直接可抄的结构。

#### 3.3 编排协议：Run / Task / Dispatch / Message / Gate

这是 Orca 最值得研究的部分。它把“多 agent 协作”做成了一个**持久、可恢复、以 CLI 为接口的协议**，而不是 prompt 技巧：

- **Run**：持久命名空间和收件箱，不调度 worker；
- **Task**：带 spec、依赖和状态（`pending`、`ready`、`dispatched`、`completed`、`failed`、`blocked`）；
- **Dispatch**：一个 Task 在某个终端上的一次尝试，是 `worker_done` 的生命周期权威；
- **Message**：`status`、`dispatch`、`worker_done`、`escalation`、`question`、`heartbeat` 等邮件；
- **Decision gate**：coordinator 拥有的阻塞问题，解决前任务不能前进。

一个受监督的循环大致是：

```bash
orca orchestration run-create --objective "Split checkout QA and summarize blockers"
orca orchestration task-create --spec "Audit billing settings for mobile layout" --task-title "Billing audit"
orca orchestration worker-start --task <taskId> --worktree new-child --name billing-audit --agent codex --setup run
# coordinator 结束本轮；worker 完成/提问/退出时 Orca 会唤醒它
orca orchestration check --run <runId>
orca orchestration send --type worker_done --subject "…" --body "…" \
  --task-id <taskId> --dispatch-id <dispatchId> --outcome succeeded --files-modified "src/…"
```

关键语义：

- **完成权威**：worker_done 必须同时带 `taskId` 和 `dispatchId`，过期重试不会把旧任务标成完成；terminal 退出但没报告时，Orca 失败该 Dispatch 并给 coordinator 发信。
- **停止三态**：settled（有结果）、ended（会话休眠但记录在）、destroyed（证明进程已退出）。只有确认退出才算停止；静默、超时、`unverifiable` 都不构成证明，`worker-stop` 在无法确认时返回 `stop_unknown`，`worker-abandon` 只做围栏、不杀进程。
- **问题与门**：worker 用 `ask` 问 coordinator（`pending: true`，可 `--wait`），coordinator 用 `gate-create`/`gate-resolve` 阻塞任务；首次 resolution 生效，重复同值成功，不同值报 `answer_conflict`。
- **联邦与嵌套**：`--on <host>` 把 worker 派到已配对的远程 runtime；worker 可再开子 worker，默认嵌套深度 4。
- **可观测**：`task-list`、`dispatch-show`、`worker-show/read`，终端里的 task ID 可点击跳转到对应终端。

这和 devpulse 的 DAG 调度处在不同层：Orca 的“任务”由 agent 自己创建和推进，人只做门与收尾；devpulse 的 DAG 由 workflow 预先定义、确定性执行。但**权威关联、三态退场、门控决策**这些语义可以直接对齐到 devpulse 的 RunService/daemon 取消路径。

#### 3.4 Bots 与自动化

Bot 是“用你自己的 Claude/Codex 账号、在你自己的电脑上、替别人接活”的封装：名字、目的、记忆（`SOUL.md`、`MEMORY.md` 纯 Markdown 文件）、自动化，住在一个文件夹里。它从聊天、Slack、Linear、GitHub、webhook 或定时任务接活，把写代码的活交给 worker（独立 worktree 的 agent 会话），PR 回到 bot。默认权限是 **Full access**；安全页把限制分成“Orca 强制”（谁能问、look-around 只读、记忆整理无工具、导入跳过密钥、新 bot 需人工创建）和“只是告知模型”（合并 PR 需用户同意、邮件先草稿、外部内容当数据而非指令），并明确说后者不是保证。Slack/GitHub/Linear 经 **Orca Cloud** 中继，本机不需要开端口；请求最多挂一天，webhook 正文最多留 7 天。

自动化（`orca automations`）是同一执行面的定时入口：cron/RRULE、`--disabled` 先建后启、`--precheck` 以退出码决定是否跳过、可复用已有 workspace/session、有运行历史和“Run now”。对 devpulse 的启示是“**预检 + 定时 + 历史资产**”这一组合，而不是 bot 平台本身。

#### 3.5 运行处处：本地、SSH、远程 runtime 与云 VM

Orca 把“文件与 agent 在哪台机器上”做成四选一：

| 模式 | 执行位置 | 特点 |
|------|----------|------|
| 本地 | 你的桌面 | 默认路径，最快 |
| SSH target | 任意 SSH 主机 | agent 和 worktree 在远端，编辑器/diff/UI 在本地 |
| Remote Orca Server | 你控制的机器（桌面 app 或 `orca serve`） | server 拥有项目、worktree、终端、agent；客户端只做 UI；Tailscale 配对 |
| Cloud VM | 每 workspace 一个一次性 VM/容器 | `orca.yaml` recipe 启动/挂起/恢复/销毁，BYO 云账号 |

远程模式的架构要点：**执行事实在 server，客户端可重连**；`orca serve --port 6768 --bind <ip> --pairing-address <ip>` 起无头 runtime，`--supervise` 和 `serve service install` 交给 LaunchAgent/systemd，`orca serve restore resume` 恢复自动终端。Linux 上二进制名是 `orca-ide`，因为 `orca` 被 GNOME 屏幕阅读器占用。它明确不做托管 VPS。

devpulse 的单机回环 HTTP 服务端与 Orca 的“server 拥有执行、客户端展示”是同一方向，但 devpulse 目前刻意不做远程执行与多端；这里可借鉴的是**执行事实的所有权划分**，不是照搬其部署形态。

#### 3.6 Skills、MCP 与插件

- **Skills**：`npx skills add https://github.com/stablyai/orca --skill orca-cli --global` 安装的是“混合桩”——很短，只教 agent 何时用 Orca、如何 `orca skills get <topic>` 取完整指南；完整命令与说明随二进制版本走，避免文档漂移。Orca 只自动更新“未被修改且版本匹配”的副本，从不删除自己没创建的目录，替换前备份到 `~/.agents/.orca-skill-backups/`。技能首页扫描 Claude、Codex、Agent Skills 和 OMP 的目录；任何带 `skills/<name>/SKILL.md` 的仓库都能安装。
- **MCP**：Settings → MCP servers 按 host 维护一份列表，可粘贴 URL、启动命令、其他工具的 `mcpServers` 块或 `claude/codex mcp add` 行；需要登录的 server 由 Orca 登录一次、所有 agent 共用；按 agent、workspace、bot 开关；仓库自带的 `.mcp.json` 只读展示；命令行 `orca mcp list --json`。对 command server 还有“多个 agent 共享一个进程”的高级选项。
- **插件**：主题、语法、编辑器、面板和 TSX 组件，另有 `orca-plugin-authoring` skill 指导生成/调试/发布。

#### 3.7 代码结构

仓库规模不小（约 4.5 GB，含演示资产）：`src/main` 约 1.7 万个文件、`src/renderer` 约 1.4 万、`src/shared` 约 5 千；另有 `mobile/`、`cloud/`、`native/computer-use-macos/`、`config/scripts/`、`examples/plugins/` 等。技术栈是 Electron 45、React 19、TypeScript 7、Node 24（engines 限定）、pnpm 12、Vite 8、Monaco、xterm、node-pty；持久化用 Node 内置 `node:sqlite`（`src/main/sqlite/`）；MCP 用官方 SDK 1.32.2，ACP 则自研 transport，不依赖 ACP SDK。开发依赖 138 个、运行时依赖只有 13 个，依赖面控制得很克制。

`src/main` 按职责分包：`acp/`（结构化聊天全栈）、`native-chat/`（约 1,400 个文件的聊天 UI 后端）、`daemon/`（PTY 与终端）、`agent-hooks/`（状态 hook）、`workspaces/`（worktree 目录与元数据）、`orchestration/` 相关的 `automations/`、`bots/`、`remote-*`、`pty/`、`sqlite/`、`ssh/`、`server/`、`skills/`、`mcp-skills/`、`provider-relay/`、`jsonl-rpc/`，以及按 agent 命名的 `claude/`、`codex/`、`gemini/`、`dsh/` 等。

读源码的建议顺序：`docs` 的 first-session → `src/main/daemon/AGENTS.md`（daemon socket 归属的硬约束）→ `src/main/agent-hooks/README.md`（状态双通道与 OSC 7501 矩阵）→ `src/main/acp/launch/acp-launch-contract.ts` 与任一 dialect → `src/main/dsh/dsh-acp-launch-spec.ts` → 编排指南 `cli/orchestration`。

### 4. 证据、成熟度与风险

**支持成熟度的证据**：

- 发布节奏：2026-09-09 的 1.4.199 → 2026-12-09 的 1.4.301，约 100 个版本，README 自述“ship daily”；
- 文档纪律：支持的 agent 表标注“已验证的版本和日期”，OSC 7501 支持矩阵注明哪些是其自报、哪些没跑过；
- 工程不变量：`daemon/AGENTS.md` 记录 socket 路径归属协议，以及 23 个同源缺陷的教训（“不能把‘无法判断’当成‘已死’”“rename 而不是 unlink+link”“不要加清理器”）；
- 协议测试：ACP 目录下有 40 多个 JSONL fixture（subagent、background、resume、plan、deny、stall 等），说明边界场景被当成一等公民。

**边界与风险**：

| 风险 | 现状 |
|------|------|
| 默认全权 | 启动即传 skip-permissions/yolo；官方文档同时承认 worktree 不是沙箱 |
| 实验特性 | orchestration、Remote Orca Servers、hibernation 都标注 experimental/beta，语义仍在变 |
| 平台差异 | `orca serve` 的 service/supervisor 命令在 Windows 不可用；Linux 二进制改名 `orca-ide` |
| 云依赖 | bots 的 Slack/GitHub/Linear 走 Orca Cloud，长期在线依赖厂商中继 |
| 无公开基准 | 没有 benchmark 或第三方对照数据；star 数不能当工程质量指标 |
| 流量噪声 | 约 1.24 万 open issues 与 1.08 万 forks，9 个月的高流量项目，issue 数不宜直接解读为质量 |
| 体积 | Electron 多端 + 云中继 + 大量 agent 适配，代码体量与维护成本都很高 |

### 5. 对 devpulse 的意义

**先分清层次**：Orca 是“agent 决定做什么、人审结果”的控制台；devpulse 是“workflow 决定做什么、系统确定性执行并留证据”的工作台。两者不冲突，甚至可以组合：Orca 里的 agent 通过 MCP 调 devpulse 启动 workflow；devpulse 未来作为 ACP 宿主时，agent 也用同一套 MCP 触碰执行。

| 维度 | Orca | devpulse |
|------|------|----------|
| 定位 | agent IDE / 多 agent 控制台 | 个人执行工作台（DAG 工作流 + run 证据） |
| 执行单元 | agent 会话（终端或 ACP 聊天） | Bash task / daemon（DAG 节点） |
| 谁决定下一步 | agent + coordinator 编排协议 | workflow 定义，DAG 就绪队列 |
| 状态来源 | hooks + OSC 7501 + ACP 事件 | RunService 事件日志与存储 |
| 隔离 | 每任务 git worktree | workspace + 进程；不承诺沙箱 |
| 协作 | bots、Slack/Linear/GitHub、多端 | 单用户、本地优先、无账号体系 |
| 远程 | Remote Server / SSH / 云 VM | 回环 HTTP 单机（暂不做远程执行） |
| 模型接入 | 宿主主流 CLI agent；MCP host | MCP server（计划）+ ACP 宿主（计划） |
| 许可 | MIT（客户端） | 单二进制内部工具 |

**可借鉴**：

1. **状态通道有主有备**：hooks 权威、OSC 7501 兜底、facet 只做装饰。devpulse 若观测外部 agent 会话，可让 ACP 事件为主、终端探测为兜底，二者写同一份事件日志。
2. **worktree 生命周期是一等对象**：创建/初始化/评审/归档/清理都有状态和 CLI 入口；devpulse 可为需要写文件的 agent 节点分配 worktree，把 run 记录与 branch/commit 关联。
3. **编排权威与退场语义**：Dispatch 是完成报告的唯一权威；不能证明停止就不算停止，settled/ended/destroyed 三态分明。devpulse 的停止/取消/daemon 健康检查路径可以对齐这套三态，并把无法确认写进事件而不是猜。
4. **版本匹配的技能交付**：stub 指向 CLI 取完整指南，二进制升级时指南同步升级；devpulse 的 MCP 工具说明与 CLI help 可以同源生成，避免文档比代码旧。
5. **MCP 统一注入**：一次配置、签名一次、按 host/repo/bot 开关，凭证不进 agent 配置文件；devpulse 作为 MCP server 时坚持工具少而语义化、默认只读或只提案。
6. **文件即记忆**：`SOUL.md`/`MEMORY.md` 可读可改可撤销；devpulse 的本地记忆同样应可审计。
7. **执行事实的所有权**：server 拥有运行、锁、事件序号，客户端只消费——这正是 devpulse 的 client-server 模型。

**不跟随**：

- 默认全权模式与“worktree 即沙箱”的叙事：devpulse 的动作默认需要确认并留记录；
- Bot 平台、多人 who-can-ask、云中继：单用户本地优先，团队/组织不是现行范围；
- Electron 桌面 + 移动端 + 插件的复杂度：单二进制工具不复制这套表面；
- 用 agent 自主编排替代 DAG：确定性执行仍是 devpulse 的核心，agent 只能作为执行者的补充。

### 6. 观察清单

- ACP 协议与 permission 模式是否成为跨 agent 的事实标准（Orca 已用它接 20 个 agent，还自研 transport）。
- Remote Orca Server 从 beta 转正式、Windows service 补齐的进度。
- orchestration 的 gate/退场语义是否稳定，是否会影响第三方实现（可对照 devpulse 的取消语义）。
- bots 的 Orca Cloud 中继与隐私模型是否变化（请求/正文保留期、企业部署）。
- 是否出现公开基准或第三方评测；star/issue 流量是否退潮。
- Orca 对 DSH 的接入是否随 `dsh --profile acp` 演进，能否作为 devpulse ACP 宿主的兼容性样本。
- 插件 API 与 skills 分发是否保持版本匹配、可审计。

### 7. 参考资料

- [stablyai/orca](https://github.com/stablyai/orca)（README、package.json、目录结构）
- [Orca Docs](https://orca.dev/docs)：[First session](https://orca.dev/docs/first-session)、[Worktrees](https://orca.dev/docs/model/worktrees)、[Orchestration](https://orca.dev/docs/cli/orchestration)、[Native chat](https://orca.dev/docs/agents/native-chat)、[Supported agents](https://orca.dev/docs/agents/supported)、[Bots security](https://orca.dev/docs/bots/security)
- [daemon/AGENTS.md](https://github.com/stablyai/orca/blob/main/src/main/daemon/AGENTS.md)
- [agent-hooks/README.md](https://github.com/stablyai/orca/blob/main/src/main/agent-hooks/README.md)（hooks 与 OSC 7501 矩阵）
- [dsh-acp-launch-spec.ts](https://github.com/stablyai/orca/blob/main/src/main/dsh/dsh-acp-launch-spec.ts)
- [Releases](https://github.com/stablyai/orca/releases)
- [OSC 7501 Program Status Protocol](https://www.superlogical.com/rex/docs/build/program-status)
- [同时跑三个 AI 编程 Agent 不再打架：开源工作台 Orca 的 Worktree 隔离实践](https://developer.aliyun.com/article/1783132)（第三方介绍）
- [ai-agent-map: Orca](https://github.com/weijt606/ai-agent-map/blob/main/zh/agents/orca.md)（第三方整理）

## English

### 1. Conclusions

1. **What it is**: Orca ([stablyai/orca](https://github.com/stablyai/orca)) is Stably's open-source (MIT) **agent development environment / agent IDE**. It puts Claude Code, Codex, Cursor CLI and other terminal agents into their own git worktrees, and lets one desktop window run, watch, review, commit and push them together. It extends this into remote runtimes, mobile, bots, scheduled automations and a multi-agent orchestration protocol. It ships no model, does not replace git, and sells no managed VPS.
2. **Numbers**: repository created 2026-03-17; latest release v1.4.301 on 2026-12-09; about 168,632 stars, 10,825 forks, 12,395 open issues; MIT; macOS/Windows/Linux desktop, iOS/Android mobile, `orca`/`orca-ide` CLI. The version line went from 1.4.199 (2026-09-09) to 1.4.301 in about three months, close to daily releases.
3. **Mechanisms**: three layers — **isolation** (one git worktree per task, with create/setup/review/archive lifecycle), **agent adaptation** (terminal process + ACP structured chat + hooks/OSC 7501 status), **orchestration** (durable Run / Task / Dispatch / Message / Decision gate protocol exposed through the CLI). A separate daemon owns PTYs, so quitting the app does not kill agents.
4. **Evidence**: engineering depth — daemon socket-ownership invariants, an OSC 7501 support matrix verified per agent and version, 20 ACP dialects with per-scenario JSONL fixtures, and precise settled/ended/destroyed teardown semantics. But the product is still moving fast: orchestration, remote servers and hibernation are explicitly experimental/beta; agents launch with permission-bypass flags by default, and the docs admit a worktree is not a security sandbox.
5. **For devpulse**: not a competitor but a reference implementation of an agent-side control plane. Borrow the worktree lifecycle, dual status channel, dispatch authority and teardown semantics, version-matched skill delivery, unified MCP injection and file-based memory. Do not copy the full-access default, the multi-device/cloud-relay scope, or the Electron footprint. devpulse's differentiation stays deterministic DAGs, run evidence and single-user local-first execution.
6. **One line**: Orca shows that the bottleneck of parallel agents is not the model but isolation, status and cleanup; devpulse is strong exactly there, so the two compose rather than compete.

### 2. What it is

Orca calls itself an **agent development environment** (ADE), with the tagline "Bots inside your agent IDE". Its surfaces:

| Surface | Content |
|---------|---------|
| Desktop app | Electron + React: worktree sidebar, terminal splits, editor/diff, browser, mobile emulators |
| Mobile | iOS/Android companion paired to the desktop or a remote runtime |
| Remote runtime | desktop app or `orca serve` as the server; laptop, browser or phone as clients |
| CLI | `orca` (`orca-ide` on Linux) drives worktrees, terminals, agents, files, browser |
| Orchestration | coordinator/worker Runs with task DAGs, mail and decision gates |
| Bots | Slack / Linear / GitHub / chat "AI teammates" running on your own computer |
| Automations | cron/RRULE prompt runs with prechecks and run history |
| Skills & MCP | version-matched skill distribution; per-host/repo/bot MCP server injection |

It runs "any CLI agent"; roughly forty are preconfigured and deeply integrated (Claude Code, Codex, Grok, Cursor, Copilot, OpenCode, Gemini, Antigravity, Kimi, Qoder, DeepSeek Harness, and more). Some get the structured Chat UI; others are terminal-only with status detection.

**DSH relationship**: DeepSeek Harness is supported; structured chat launches `dsh --profile acp`, while terminal mode uses `dsh-tui` with hooks/status/questions/resume. `src/main/dsh/dsh-acp-launch-spec.ts` is a complete ACP integration sample (see 3.2).

**Name collision**: GNOME Orca is a screen reader; [kimtth/agent-orca-cli](https://github.com/kimtth/agent-orca-cli) is an unrelated skills CLI; Microsoft Research's 2023 Orca is a small-model project. None of them is this Orca.

Install: `brew install --cask stablyai/orca/orca` (macOS), AUR `stably-orca-bin`, AppImage/exe/dmg downloads; mobile via App Store / Google Play. Free for personal use; you bring your own model subscription or API keys.

### 3. Core design

#### 3.1 Worktrees as a first-class unit

Orca turns "one task" into a real `git worktree`:

- **Create**: the dialog closes immediately; `git fetch` + `git worktree add` run in the background with progress, cancel and retry.
- **Starting point**: a base ref (usually `origin/main`) plus a start-from ref (local branch, commit SHA, remote branch); branch names derive from the task name or a linked GitHub PR / GitLab MR / Linear / Jira item, with numeric suffixes on collision.
- **Setup**: `orca.yaml` `scripts.setup` (e.g. `pnpm install`) runs in the new worktree, failing closed by default unless `wait-for-setup` applies; `.worktreeinclude` copies gitignored files; shared directories use APFS clones or symlinks to avoid duplicate dependency installs.
- **Review**: diffs are against start-from; Annotate AI Diff batches inline comments back to the agent; Attribution marks AI vs human lines; commit/push/PR are built in.
- **Finish**: archive/delete removes the worktree and its branch; `orca workspace cleanup preview|run|report` applies cleanup rules; unmerged branches are preserved by default.
- **Boundary**: a worktree isolates files and branches, not security. The docs say plainly that "a worktree is an isolated checkout, not a security sandbox: the agent can still access files and network resources available to its process", and launches agents with full-access flags by default (Claude `--dangerously-skip-permissions`, Codex `--dangerously-bypass-approvals-and-sandbox`, Gemini `--yolo`).

The transferable point: **create/setup/review/archive is a stateful lifecycle**, not one `git worktree add` call; the state must be queryable by the UI, operable by the CLI and auditable by cleanup rules.

#### 3.2 Agent adaptation: terminal, ACP, and status channels

Three layers that degrade gracefully:

1. **Terminal process**: any CLI runs; Orca owns cwd, environment, launch flags, credentials and the PTY. The PTY belongs to a daemon, so Cmd-Q, updater relaunches and app crashes do not kill agents; only a machine reboot does, and layout/scrollback still restore.
2. **ACP structured chat**: Orca implements the Agent Client Protocol (JSON-RPC over stdio) with its own transport, JSON-RPC peer and generated protocol types — no ACP SDK dependency. `src/main/acp/` holds 20 per-agent dialects (Grok, Gemini, DSH, OpenCode, Copilot, Cursor, Kimi, Qoder, etc.), each declaring capability differences: in-place steering, separate permission config, effort mapping, subagent/background-task stop, when usage counts are trustworthy. Claude Code and Codex use their own JSON stream adapters (`src/main/claude/`, `src/main/codex/`, `src/main/jsonl-rpc/`).
3. **Status channels**: two producers write one status store — (a) managed hooks POST state, prompt, tool name/input, replies, provider session id, model and subagents to a loopback hook server; (b) **OSC 7501** (Program Status Protocol) reports from the PTY stream, answering the `OSC 7501 ; ?` probe when needed. Hooks win; OSC fills gaps; its progress/message rides along as a facet. Hook endpoints are written to disk and re-sourced on each invocation, so long sessions outlive app restarts.

**The DSH sample** (`dsh-acp-launch-spec.ts`) is worth reading: the command is pinned to the official `dsh --profile acp` (ignoring the terminal Command setting, which runs `dsh-tui`), minimum version 0.2.0; accounts bind through `DSH_HOME`; install directories include the macOS app bundle's `runtime/cli/bin`, `~/.local/bin` and `/usr/local/bin`; `DSH_PERMISSION_MODE` is scrubbed so permissions come from Orca; model discovery runs a temporary listing session whose persistence is redirected with `--patch`; resume uses `-r/--resume` because DSH ACP `session/resume` does not replay transcripts.

The layering is clean: **per-agent differences live in declarative configuration, while the main flow (session, turns, steering, permissions, timeline) stays shared**. That is the structure devpulse should copy when it builds its ACP host.

#### 3.3 Orchestration: Run / Task / Dispatch / Message / Gate

This is the most interesting part. Orca turns multi-agent collaboration into a **durable, recoverable, CLI-shaped protocol**:

- **Run**: a durable namespace and inbox; it never schedules workers.
- **Task**: spec + dependencies + status (`pending`, `ready`, `dispatched`, `completed`, `failed`, `blocked`).
- **Dispatch**: one attempt of a task on a terminal; the lifecycle authority for `worker_done`.
- **Message**: `status`, `dispatch`, `worker_done`, `escalation`, `question`, `heartbeat`.
- **Decision gate**: a coordinator-owned question that blocks a task until resolved.

A supervised loop looks like:

```bash
orca orchestration run-create --objective "Split checkout QA and summarize blockers"
orca orchestration task-create --spec "Audit billing settings for mobile layout" --task-title "Billing audit"
orca orchestration worker-start --task <taskId> --worktree new-child --name billing-audit --agent codex --setup run
# coordinator ends its turn; Orca wakes it when the worker reports, asks or exits
orca orchestration check --run <runId>
orca orchestration send --type worker_done --subject "…" --body "…" \
  --task-id <taskId> --dispatch-id <dispatchId> --outcome succeeded --files-modified "src/…"
```

Key semantics:

- **Completion authority**: `worker_done` must carry both `taskId` and `dispatchId`, so stale retries cannot complete the wrong dispatch; a terminal that exits without reporting fails its Dispatch and mails the coordinator.
- **Teardown in three states**: settled (has an outcome), ended (session dormant, records persist), destroyed (process gone is proven). Silence, timeouts and `unverifiable` prove nothing; `worker-stop` returns `stop_unknown` when it cannot confirm, and `worker-abandon` only fences the assignment.
- **Questions and gates**: workers `ask` the coordinator (`pending: true`, `--wait` optional); coordinators `gate-create`/`gate-resolve`; the first resolution wins, repeats succeed, conflicts return `answer_conflict`.
- **Federation**: `--on <host>` dispatches to a paired remote runtime; workers may spawn nested workers, default depth 4.
- **Observability**: `task-list`, `dispatch-show`, `worker-show/read`; task IDs printed in terminals are clickable links to the owning terminal.

This sits at a different layer from devpulse's DAG scheduler: Orca's tasks are created and advanced by agents, with humans only at gates and review; devpulse's DAG is defined up front and executed deterministically. But **authority correlation, three-state teardown and gate decisions** map directly onto devpulse's RunService/daemon cancellation paths.

#### 3.4 Bots and automations

A bot is a wrapper for "use your own Claude/Codex account, on your own computer, to take work from others": a name, purpose, memory (`SOUL.md`, `MEMORY.md` plain Markdown files) and automations, living in one folder. It takes jobs from chat, Slack, Linear, GitHub, webhooks or schedules, hands coding work to workers (agent sessions in fresh worktrees), and returns PRs to the bot. The default permission is **Full access**; the security page splits limits into "enforced by Orca" (who can ask, read-only look-around, tool-free memory upkeep, import skipping keys, new bots need a human) and "rules the bot is told" (merge only when asked, draft mail, treat external content as data, never save instructions to memory) — and says plainly that the latter are not guarantees. Slack/GitHub/Linear go through **Orca Cloud**, so no inbound port is needed; requests can be held for up to a day and webhook bodies up to 7 days.

Automations (`orca automations`) are the scheduled entry point: cron/RRULE, create disabled first, `--precheck` exit codes that skip a run, reuse of existing workspaces/sessions, run history, "Run now". The lesson for devpulse is the **precheck + schedule + history** combination, not the bot platform itself.

#### 3.5 Run anywhere

Orca offers four execution locations:

| Mode | Where files and agents live | Notes |
|------|-----------------------------|-------|
| Local | your desktop | default, fastest |
| SSH target | any SSH host | agents and worktrees remote; editor/diff/UI local |
| Remote Orca Server | a machine you control (app or `orca serve`) | server owns projects, worktrees, terminals, agents; clients are UI; Tailscale pairing |
| Cloud VM | one disposable VM/container per workspace | recipe-driven start/suspend/resume/destroy; bring your own cloud account |

The architectural point: **execution facts live on the server, clients reconnect**. `orca serve --port 6768 --bind <ip> --pairing-address <ip>` starts a headless runtime; `--supervise` and `serve service install` integrate with LaunchAgent/systemd; `orca serve restore resume` restores automatic terminal restores. On Linux the binary is `orca-ide` because `orca` is the GNOME screen reader. There is no managed VPS offering.

devpulse's loopback HTTP server follows the same "server owns execution, clients display" direction, though devpulse deliberately avoids remote execution and multi-device for now; what to borrow is the **ownership split**, not the deployment shape.

#### 3.6 Skills, MCP and plugins

- **Skills**: `npx skills add https://github.com/stablyai/orca --skill orca-cli --global` installs a hybrid stub that teaches when to use Orca and how to load the full guide with `orca skills get <topic>`; commands and docs track the binary version, so they cannot drift. Orca only auto-updates copies it considers untouched (backing replaced copies up to `~/.agents/.orca-skill-backups/`) and never deletes a folder it did not create. Discovery scans Claude, Codex, Agent Skills and OMP homes; any repo with `skills/<name>/SKILL.md` is installable.
- **MCP**: Settings → MCP servers keeps one list per host; paste a URL, a launch command, another tool's `mcpServers` block or `claude/codex mcp add` lines; Orca signs in once and every agent shares it; per-agent, per-workspace and per-bot switches; a repository's `.mcp.json` is shown read-only; `orca mcp list --json`. Command servers have an optional "share one process across agents" mode.
- **Plugins**: themes, grammars, editors, panels and TSX components, with an `orca-plugin-authoring` skill.

#### 3.7 Code structure

The repo is large (about 4.5 GB including demo assets): roughly 17k files in `src/main`, 14k in `src/renderer`, 5k in `src/shared`, plus `mobile/`, `cloud/`, `native/computer-use-macos/`, `config/scripts/` and `examples/plugins/`. The stack is Electron 45, React 19, TypeScript 7, Node 24 (engines), pnpm 12, Vite 8, Monaco, xterm and node-pty; persistence uses the built-in `node:sqlite` (`src/main/sqlite/`); MCP uses the official SDK 1.32.2 while ACP is a home-grown transport with no ACP SDK. Only 13 runtime dependencies against 138 dev dependencies — a controlled dependency surface.

`src/main` is split by responsibility: `acp/` (structured chat stack), `native-chat/` (~1,400 files of chat UI backend), `daemon/` (PTYs and terminals), `agent-hooks/` (status hooks), `workspaces/` (worktree catalog), `automations/`, `bots/`, `pty/`, `sqlite/`, `ssh/`, `server/`, `skills/`, `mcp-skills/`, `provider-relay/`, `jsonl-rpc/`, plus per-agent folders such as `claude/`, `codex/`, `gemini/`, `dsh/`.

Suggested source-reading order: docs first-session → `src/main/daemon/AGENTS.md` → `src/main/agent-hooks/README.md` → `src/main/acp/launch/acp-launch-contract.ts` and one dialect → `src/main/dsh/dsh-acp-launch-spec.ts` → the orchestration guide.

### 4. Evidence, maturity and risks

**Evidence of maturity**:

- Release cadence: 1.4.199 (2026-09-09) to 1.4.301 (2026-12-09), about 100 releases; the README says "we ship daily".
- Documentation discipline: the supported-agent table records verified versions and dates; the OSC 7501 matrix marks which rows were run live and which were merely reported.
- Engineering invariants: `daemon/AGENTS.md` documents the socket-ownership protocol and the 23 same-origin defects behind it ("never collapse 'can't tell' into 'dead'", "rename, not unlink-then-link", "do not add a sweeper").
- Protocol tests: 40+ ACP JSONL fixtures covering subagents, background work, resume, plans, denials and stalls.

**Boundaries and risks**:

| Risk | Current state |
|------|---------------|
| Full access by default | launches pass skip-permissions/yolo flags; the docs also say a worktree is not a sandbox |
| Experimental features | orchestration, Remote Orca Servers and hibernation are labeled experimental/beta and still change |
| Platform gaps | `orca serve` service/supervisor commands are unavailable on Windows; Linux binary is `orca-ide` |
| Cloud dependency | bots' Slack/GitHub/Linear traffic goes through Orca Cloud, so availability depends on a vendor relay |
| No public benchmarks | no benchmark or third-party comparison; stars are not a quality metric |
| Traffic noise | ~12.4k open issues and 10.8k forks in 9 months; issue counts should not be read as quality |
| Size | Electron multi-device plus cloud relay plus many agent adapters is a large maintenance surface |

### 5. What it means for devpulse

**Keep the layers apart**: Orca is a console where agents decide what to do and humans review results; devpulse is a workbench where workflows decide what to do and the system executes deterministically with evidence. They compose: an Orca agent can call devpulse over MCP to start a workflow; once devpulse hosts ACP agents, those agents use the same MCP surface.

| Dimension | Orca | devpulse |
|-----------|------|----------|
| Positioning | agent IDE / multi-agent console | personal execution workbench (DAG + run evidence) |
| Execution unit | agent session (terminal or ACP chat) | Bash task / daemon (DAG node) |
| Who decides the next step | agent + coordinator protocol | workflow definition, DAG ready queue |
| Status source | hooks + OSC 7501 + ACP events | RunService event log and storage |
| Isolation | one git worktree per task | workspace + processes; no sandbox promise |
| Collaboration | bots, Slack/Linear/GitHub, multi-device | single user, local-first, no accounts |
| Remote | Remote Server / SSH / cloud VM | loopback HTTP on one machine (remote execution out of scope) |
| Model access | hosts mainstream CLI agents; MCP host | MCP server (planned) + ACP host (planned) |
| License | MIT (client) | single-binary internal tool |

**Borrow**:

1. **A primary status channel with a fallback**: hooks authoritative, OSC 7501 fallback, facets decorative. When devpulse observes external agent sessions, ACP events can be primary and terminal probing the fallback, both written to one event log.
2. **Worktree lifecycle as a first-class object**: create/setup/review/archive/cleanup have state and CLI entry points; devpulse can allocate a worktree to agent nodes that write files, tying the run record to branch/commit.
3. **Dispatch authority and teardown semantics**: a Dispatch is the only authority for completion reports; stopping must be proven, and settled/ended/destroyed are distinct. devpulse can align its stop/cancel/daemon-health paths to that three-state model and write "unconfirmed" into the event log instead of guessing.
4. **Version-matched skill delivery**: a stub that tells the agent to fetch the full guide from the CLI, so docs move with the binary; devpulse can generate MCP tool docs and CLI help from one source.
5. **Unified MCP injection**: configure once, sign in once, toggle per host/repo/bot, and keep credentials out of agent config files; as an MCP server, devpulse should keep its tool surface small, semantic, read-only by default or proposal-only.
6. **Files as memory**: `SOUL.md`/`MEMORY.md` are readable, editable and undoable; devpulse's local memory should be equally auditable.
7. **Execution-fact ownership**: the server owns runs, locks and event sequence numbers while clients only consume — exactly devpulse's client-server model.

**Do not follow**:

- The full-access default and the "worktree as sandbox" narrative: devpulse actions need confirmation and records by default;
- The bot platform, multi-user who-can-ask and cloud relay: single-user local-first, teams are out of scope;
- The Electron desktop + mobile + plugin surface: a single-binary tool should not copy it;
- Replacing deterministic DAGs with agent self-orchestration: devpulse keeps workflows as the source of execution truth, with agents as an added executor.

### 6. Watch list

- Whether ACP and its permission modes become the cross-agent standard (Orca already uses it for 20 agents with a home-grown transport).
- Remote Orca Server leaving beta and the Windows service gaps closing.
- Whether orchestration gates and teardown semantics stabilize enough for third-party implementations (compare with devpulse's cancellation semantics).
- Changes to the bots' Orca Cloud relay and privacy model (request/body retention, enterprise deployment).
- Whether public benchmarks or third-party reviews appear, and whether the star/issue traffic settles.
- How Orca's DSH integration evolves with `dsh --profile acp` — a compatibility sample for devpulse's ACP host.
- Whether the plugin API and skill distribution stay version-matched and auditable.

### 7. References

- [stablyai/orca](https://github.com/stablyai/orca) (README, package.json, tree)
- [Orca Docs](https://orca.dev/docs): [First session](https://orca.dev/docs/first-session), [Worktrees](https://orca.dev/docs/model/worktrees), [Orchestration](https://orca.dev/docs/cli/orchestration), [Native chat](https://orca.dev/docs/agents/native-chat), [Supported agents](https://orca.dev/docs/agents/supported), [Bots security](https://orca.dev/docs/bots/security)
- [daemon/AGENTS.md](https://github.com/stablyai/orca/blob/main/src/main/daemon/AGENTS.md)
- [agent-hooks/README.md](https://github.com/stablyai/orca/blob/main/src/main/agent-hooks/README.md) (hooks and the OSC 7501 matrix)
- [dsh-acp-launch-spec.ts](https://github.com/stablyai/orca/blob/main/src/main/dsh/dsh-acp-launch-spec.ts)
- [Releases](https://github.com/stablyai/orca/releases)
- [OSC 7501 Program Status Protocol](https://www.superlogical.com/rex/docs/build/program-status)
- [Running three coding agents without conflicts: Orca's worktree isolation](https://developer.aliyun.com/article/1783132) (third-party)
- [ai-agent-map: Orca](https://github.com/weijt606/ai-agent-map/blob/main/zh/agents/orca.md) (third-party)
