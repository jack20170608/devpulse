# Freehand 研究 / Freehand research

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

**状态 / Status**：外部观察，未采纳 / External observation, not adopted（2026-12-08）

本文回答四个问题：微软研究院 2026 年 12 月开源的 Freehand 是什么；它把哪些决定交给模型、怎么实现；它的证据有多强；对 devpulse（个人执行工作台）意味着什么。中文语境里容易被称作"编程工具"，更准确的说法是**通用 agent harness**——它不提供 IDE、编译器或补全，而是给模型一个 shell、一份可自编辑的上下文和一个计量器。

## 中文

### 1. 结论

1. **定位**：Freehand 是微软研究院 AgentOpt 系列的 agent harness。MIT 协议，PyPI 包 `freehand-ai`（Python 3.10+），支持 macOS 和 Linux，Windows 走 WSL2（原生版本标注即将推出），2026-12 以 0.1.x alpha/preview 发布。终端 TUI、headless、浏览器、桌面 app 共用同一套会话；`freehand acp` 以 stdio 暴露 ACP v1。
2. **主张**："苦涩的教训"来到 harness。主流 harness 预置 prompt 策略、几十个工具、固定超时和阈值压缩；这些对弱模型是拐杖，对前沿模型是牢笼。Freehand 只给模型约 200 词的运行时描述、一个 `bash` 工具、可自管的记忆和一个 meter，其余决定交给模型。
3. **证据**：5 个 benchmark、3 个前沿模型、11 个设置全部最高分且最低成本；相对各模型的第一方 harness 平均高 5.1 分、成本低 49%，平均耗时也最短（其他 harness 慢 17–62%）。但在弱模型上结论反转。
4. **对 devpulse**：不是竞品，是互补层。Freehand 是"agent 侧"的通用 shell；devpulse 是"执行侧"的事实源（workflow、DAG、审批、审计）。两者通过 MCP 对接最自然：devpulse 做 stdio MCP server，Freehand 把它当作一条命令来调。不要因为 Freehand 的"单 bash 工具"就放弃 devpulse 的类型化任务与审批。
5. **风险**：alpha、无 sandbox、无审批、原生 Windows 未发布、论文为厂商自测、强依赖前沿模型；"少做决定"在弱模型和强治理场景下不成立。

### 2. 它到底是什么

Freehand 不是 IDE、不是编译器、也不是 Copilot 式补全，而是一个 agent runtime。它的公开组成可以归结为四件东西：

- 一份约 200 词、7 行的 system prompt（`src/freehand/prompt.md`），只描述运行时，不给流程规则；
- 一个 `bash` 工具，模型用它读写文件、执行命令、编辑自己的上下文、调用 MCP；
- 一个模型可编辑的 `transcript.json`，默认不做自动压缩；
- 一个每轮结束都可见的 meter：上下文大小、token（含缓存命中）、成本、耗时。

人机界面是完整的：终端 TUI、`freehand -p` headless（活动写 stderr，最终摘要写 stdout，`--json` 输出逐行事件）、`freehand web` 本地网页、桌面 app（beta，未签名安装包）。headless 退出码：0 正常、1 错误或触达用量上限、2 无法启动、130 中断。

模型接入面很宽：OpenAI Responses（ChatGPT Plus/Pro 或 API key，默认）、Anthropic、GitHub Copilot（实验）、Amazon Bedrock、Azure OpenAI / Microsoft Foundry、Google Vertex AI、任意 OpenAI-compatible Chat Completions，以及 LiteLLM 之类的 gateway。`/model` 可在会话中切换模型和 provider。

Freehand 属于 AgentOpt 系列：SkillLens、SkillOpt、Resource2Skill、EnvOpt、EvalOpt、Freehand，分别覆盖 agent 系统的技能、训练环境、评估器和 harness。

### 3. 核心设计：一个循环、一个 bash、一份可改的 transcript

Freehand 的“框架”可以压缩成三个不变量，其余全部交给模型。先看它真正的 system prompt（`src/freehand/prompt.md`，1,152 字节）：

```text
You are a coding agent. You run inside a minimal framework: one loop that sends this conversation to you, executes the tools you call, and appends their results. Nothing else is decided for you. How you approach the task, how you use your context, and so on are all yours to manage. We do not restrict how you complete the task; your goal is to complete it as efficiently and accurately as possible, giving it your best effort.

Tool: bash.

Your editable context is stored in {transcript_path}. The framework writes it after every turn. You can edit it to remove, shorten or reorganize anything; if the file changes, your version is what gets sent next. Good context management should reduce overhead and remove irrelevant information from the context so you can stay more focused and do better work. To view an image, add it as {image_part} to {transcript_path}; you will see it on the next turn.

After each turn the framework appends one line with the turn number, the current context size, tokens and cost so far, and elapsed time. When the task is done, reply without calling a tool: that reply ends the task, so say what was produced and where.
```

主循环的骨架（`runtime/agent.py` 的简化；真实文件约 100 KB，其余是 provider 适配、流式、重试、会话恢复和 UI 事件）：

```python
messages = load("transcript.json")            # 上下文 = 磁盘文件
while True:
    reply = model(system=PROMPT, messages=messages, tools=[BASH])
    if not reply.tool_calls:                  # 不调用工具 = 任务结束
        return reply.text
    for call in reply.tool_calls:             # 工具面永远只有 bash
        messages.append(run_bash(call.command, call.timeout_s or 120))
    messages.append(meter_line(...))          # 每轮追加一行账单
    write("transcript.json", messages)        # 先落盘，模型下一轮可以改
    if compaction and over_limit(...):
        messages = compact(messages)          # opt-in，默认关闭
```

三个不变量：

- **只循环**：没有 planner、subagent、tool router、RAG；模型不调用工具就结束。
- **状态只有 transcript**：上下文是磁盘文件，框架先写盘，模型可改；改完下一轮就发模型的版本。
- **反馈只有 meter**：每轮追加上下文、token、成本、耗时，模型看着账单自己决定继续深挖还是收尾。

配套的极简复刻脚本 [freehand-minimal-harness.py](freehand-minimal-harness.py) 用约 250 行 Python 标准库实现了同样的骨架：一个循环、一个 bash、可编辑 transcript、每轮 meter；加 `--demo` 可离线运行。

在这套骨架之上，四个决定权被交给模型：

| 决策 | 主流 harness | Freehand |
|---|---|---|
| 怎么做事（策略） | 长 system prompt 里的规则、workflow、运行时提醒 | 纯描述性的运行时 prompt，没有规则 |
| 用什么工具（执行） | 几十个预置工具 | 一个 `bash` 工具，模型按任务自己拼 |
| 命令跑多久（执行） | 固定超时和轮询间隔 | 模型为每条命令设置超时，可以后台运行 |
| 什么留在上下文（记忆） | 固定阈值自动压缩 | 模型在运行时自己管理、自己裁剪 |

自动压缩仍作为**可选项**保留（默认关闭，实现改编自 [pi](https://github.com/badlogic/pi-mono)）。README 给出的取舍很直接：预置在模型看到任务之前就固定了，弱模型需要它们，前沿模型被它们限制。

首条消息只带：环境（cwd、OS、shell、日期、git root）、用户级 `~/.freehand/AGENTS.md`、仓库根到当前目录每一级的 `AGENTS.md`（该目录没有时用 `CLAUDE.md`），以及每个 skill 的一行说明。skill 正文不在上下文里，模型匹配到任务时才自己读。没有 skill、没有 MCP server 时，首条消息就是原来的样子。

### 4. 机制细节

- **`bash` 工具**：签名包含 `command`、可选 `timeout_s` 和一个必填的 `description`（给人看的标题，不参与执行）。未指定时默认 120 秒；模型可以为单条命令设置更长超时（分钟级甚至更长），并让作业 detached。
- **上下文即文件**：会话目录里的 `transcript.json` 是模型可读写的；`/context` 在 `$EDITOR` 里打开它；模型用普通命令裁剪、改写历史。模型编辑上下文时，界面画一条分隔线说明改了多少。默认不自动摘要；开启 compaction 后按 token 阈值滚动摘要，原 transcript 归档到 `log/outputs/compaction-*.json`。
- **meter**：每轮之后模型和用户都能看到上下文占用、token（含 cached 比例）、成本和耗时。成本来自内置价目表；价目表不认识的模型宁可不显示，也不显示错误数字。ChatGPT 订阅下显示的是"按 API 价折算"，不是实际账单。
- **会话能力**：resume、fork/branch、每轮文件快照与 `/undo`、导出 HTML/Markdown、`--json` 事件流。`/undo` 只恢复工作目录里的文件，不撤销网络操作、`git push`，也不覆盖 `.gitignore` 排除的文件、超过 1 MB 的文件和可重建目录。
- **MCP**：MCP 不增加工具面。server 通过命令访问：模型先 `freehand mcp tools <server>` 列工具，再 `freehand mcp call <server> <tool> <json>` 调用；session 首条消息只被告知 server 名字和 `tools`/`call` 命令，工具 schema 不预加载。仓库不能添加 MCP server；server 反向发起的 sampling、roots、elicitation 一律拒绝。
- **ACP**：`freehand acp` 以 stdio 提供 ACP v1，供编辑器和其他本地客户端连接同一套 agent。
- **安全模型**：没有 sandbox，也没有审批提示，模型命令以你的权限运行。trust 只决定是否加载 `AGENTS.md` 和项目 skills，不限制命令能做什么。可用的边界手段是：容器/VM、`pre_bash` hook 拒绝命令、`shell_environment_policy` 剔除 `*KEY*`/`*SECRET*`/`*TOKEN*`、`/undo` 快照。官方明确说 "you draw the boundary around Freehand, not inside it"。

### 5. 证据

论文：[Freehand: The Bitter Lesson Comes to Agent Harnesses](https://arxiv.org/abs/2612.02442)（2026-12-01，31 页）。README 的 11 个设置：

| Benchmark | 模型 | Freehand（分数 · 每任务成本） | 第一方 harness（分数 · 每任务成本） |
|---|---|---|---|
| Terminal-Bench 4 | GPT-6-astra | **57.1%** · **$3.12** | Codex 54.6% · $5.88 |
| | Claude Opus 5.5 | **61.9%** · **$3.38** | Claude Code 54.9% · $4.91 |
| | Gemini 4 Carbon | **57.1%** · **$8.76** | Gemini CLI 49.5% · $13.72 |
| Terminal-Bench Science | GPT-6-astra | **63.8%** · **$7.71** | Codex 58.1% · $12.99 |
| | Claude Opus 5.5 | **55.2%** · **$8.16** | Claude Code 54.3% · $12.86 |
| Agents' Last Exam | GPT-6-astra | **67.5%** · **$1.92** | Codex 63.6% · $4.45 |
| | Claude Opus 5.5 | **66.5%** · **$1.16** | Claude Code 62.2% · $2.29 |
| OSWorld 2.1 | GPT-6-astra | **76.2%** · **$3.96** | Codex 68.3% · $14.94 |
| | Claude Opus 5.5 | **80.1%** · **$2.09** | Claude Code 74.9% · $7.49 |
| AutomationBench | GPT-6-astra | **49.5%** · **$0.56** | Codex 44.8% · $0.89 |
| | Claude Opus 5.5 | **54.4%** · **$0.19** | Claude Code 47.9% · $0.27 |

汇总（GPT-6-astra 与 Claude Opus 5.5 的五个 benchmark 平均）：最高平均分 63.2%、最低平均每任务成本 $3.23、最短平均耗时 31.7 分钟。相对第一方 harness 平均 +5.1 分、成本低 49%；同机同端点重跑时，其他 harness 慢 17–62%。Freehand 也胜过 OpenCode、Pi、DeepSeek Harness 和仍固定 workflow/timeout 的 bash-only mini-swe-agent。

**弱模型反转**：Terminal-Bench 4 上，GPT-6 Sol 用 Codex 34.9% vs Freehand 29.2%；Claude Sonnet 5.5 用 Claude Code 41.6% vs 34.9%；DeepSeek V4.1 Flash 用 DeepSeek Harness 28.9% vs 23.8%。

**怎么读这组数字**：

- 优势是"同时更好、更便宜、更快"，不是用成本换分数；这在 agent benchmark 上不常见。
- 覆盖的不只是编程：OSWorld 2.1 是电脑操作，AutomationBench 是自动化任务。把它叫"编程工具"会低估范围。
- 仍是厂商自测。同机同端点重跑只能减少环境差异，不能消除 harness 与模型协同调优、benchmark 选择、计价口径的影响。论文有消融和其他基线，值得独立复现。
- 成本是 API list price 口径；订阅用户看到的数字不等于账单。弱模型上第一方 harness 更好，说明"少做决定"不是无条件正确。

### 6. 对 devpulse 的意义

devpulse 的定位是个人执行工作台：单用户、本地优先，工作台（Workspace / Workflow / Run）拥有执行、审批、审计和事实记录；它明确不做自研 agent loop，而是通过 MCP/ACP 与外部 agent 对接。Freehand 正好落在这个边界的另一侧。

1. **MCP 对接是最短路径**。Freehand 的 MCP 客户端不预加载工具 schema，而是让模型通过 `freehand mcp tools/call` 按需访问。devpulse 规划中的 `devpulse mcp serve`（stdio，只读优先、写操作默认关闭）与这个模型天然契合：模型先列工作区/工作流/运行，再按需读详情或发起运行。Freehand 可以成为 devpulse MCP server 的首个外部客户端和端到端验证对象。
2. **ACP 是后续方向**。Freehand 已提供 `freehand acp`，如果 devpulse 工作台以后要"托管外部 agent"，它是一个现成的 ACP v1 实验对象。但按产品定位，devpulse 只做 ACP 客户端/工作台，不内嵌 agent 循环。
3. **可借鉴的三点**：
   - **meter**：把上下文、token、成本、耗时放在每轮可见的位置。devpulse 的 Run 页也可以把耗时、资源占用、重试次数做成常驻 meter，而不是藏在详情里。
   - **上下文即文件**：把 agent 的上下文外化成可检查、可编辑的文件。devpulse 的 `plan.conf`、task logs、事件日志已经是这个思路，可以进一步通过 MCP resource 暴露。
   - **渐进披露**：skill 只给一行、MCP 只给 server 名、工具 schema 按需读。devpulse MCP 的 `tools/list` 和资源列表也应分层，避免一次性把整个工作区塞进模型上下文。
4. **不借鉴的三点**：
   - 默认无 sandbox、无审批。devpulse 的写操作必须审批、审计、可回放。
   - 用单 bash 工具替代类型化任务。devpulse 的 DAG 需要结构化 task/edge 和可验证的产物，不能让模型直接拼 shell 当执行计划。
   - 把"少做决定"当成普适结论。弱模型、强治理、多用户场景都需要预置约束。
5. **竞争视角**：如果 Freehand 这类 harness 持续变强，"通用 agent 外壳"会商品化；devpulse 的护城河应放在执行事实源、DAG 调度、审批审计和本地工作台上，而不是再做一个 agent。

### 7. 后续观察清单

- 独立复现 11 个设置，至少抽查 Terminal-Bench 4 和 OSWorld 2.1。
- 观察第一方 harness 是否吸收"模型自管上下文、单工具、meter"，以及 Freehand 的优势是否收窄。
- 关注 Freehand 的 ACP/MCP 客户端稳定性（alpha 阶段接口可能变）。
- 若 devpulse 落地 MCP server，用 Freehand 做首个外部客户端，验证 `tools/list`、长任务和只读边界。
- 关注安全事件：无 sandbox + MCP 命令执行 + 模型可编辑上下文，是高风险组合。

### 8. 参考资料

- [microsoft/FreeHand](https://github.com/microsoft/FreeHand)（README、usage、config、security）
- [Freehand: The Bitter Lesson Comes to Agent Harnesses](https://arxiv.org/abs/2612.02442)
- [freehand-ai on PyPI](https://pypi.org/project/freehand-ai/)
- [AgentOpt series](https://microsoft.github.io/SkillOpt/agentopt/)
- 本仓库的极简复刻：[freehand-minimal-harness.py](freehand-minimal-harness.py)（仅演示核心设计，不是 Freehand 官方代码）

## English

### 1. Conclusions

1. **What it is**: Freehand is an agent harness from Microsoft Research's AgentOpt series. MIT-licensed, published on PyPI as `freehand-ai` (Python 3.10+), macOS and Linux, Windows via WSL2 (native builds "coming soon"), released as 0.1.x alpha/preview in December 2026. The terminal TUI, headless mode, browser UI and desktop app share one set of sessions; `freehand acp` exposes ACP v1 over stdio.
2. **The claim**: the Bitter Lesson has reached harnesses. Mainstream harnesses fix prompt strategy, dozens of tools, timeouts and threshold compaction before the model sees the task; those presets are a crutch for weaker models and a cage for frontier ones. Freehand gives the model a ~200-word runtime description, one `bash` tool, a memory it manages itself, and a meter—and leaves everything else to the model.
3. **Evidence**: five benchmarks, three frontier models, 11 settings; highest score and lowest cost in every one, +5.1 points on average at 49% lower cost against each model's first-party harness, and fastest on average (other harnesses take 17–62% longer). The order reverses with weaker models.
4. **For devpulse**: not a competitor but a complementary layer. Freehand is the generic shell on the agent side; devpulse is the source of truth on the execution side (workflows, DAG, approvals, audit). MCP is the natural seam: devpulse as a stdio MCP server, Freehand reaching it as a command. Do not drop typed tasks and approvals just because Freehand uses one bash tool.
5. **Risks**: alpha, no sandbox, no approval prompt, no native Windows build, vendor-run benchmarks, and a hard dependence on frontier models. "Decide less" does not hold for weaker models or strongly governed environments.

### 2. What it is

Freehand is not an IDE, a compiler or a Copilot-style completion tool; it is an agent runtime. Its public surface reduces to four things:

- a ~200-word, seven-line system prompt (`src/freehand/prompt.md`) that only describes the runtime;
- one `bash` tool through which the model reads and writes files, runs commands, edits its own context and calls MCP;
- a model-editable `transcript.json`, with no automatic compaction by default;
- a meter shown after every turn: context size, tokens (including the cached share), cost and elapsed time.

The human-facing side is complete: a terminal TUI, `freehand -p` headless mode (activity on stderr, final summary on stdout, `--json` for one event per line), `freehand web`, and a desktop app (beta, unsigned installers). Headless exit codes are 0 normal, 1 error or usage limit, 2 cannot start, 130 interrupted.

Providers are broad: OpenAI Responses (ChatGPT Plus/Pro or an API key, the default), Anthropic, GitHub Copilot (experimental), Amazon Bedrock, Azure OpenAI / Microsoft Foundry, Google Vertex AI, any OpenAI-compatible Chat Completions endpoint, and gateways such as LiteLLM. `/model` switches model and provider inside a session.

Freehand belongs to the AgentOpt series: SkillLens, SkillOpt, Resource2Skill, EnvOpt, EvalOpt and Freehand cover skills, training environments, evaluators and the harness.

### 3. Core design: one loop, one bash, one editable transcript

Freehand's "framework" reduces to three invariants; everything else is handed to the model. Here is the actual system prompt (`src/freehand/prompt.md`, 1,152 bytes):

```text
You are a coding agent. You run inside a minimal framework: one loop that sends this conversation to you, executes the tools you call, and appends their results. Nothing else is decided for you. How you approach the task, how you use your context, and so on are all yours to manage. We do not restrict how you complete the task; your goal is to complete it as efficiently and accurately as possible, giving it your best effort.

Tool: bash.

Your editable context is stored in {transcript_path}. The framework writes it after every turn. You can edit it to remove, shorten or reorganize anything; if the file changes, your version is what gets sent next. Good context management should reduce overhead and remove irrelevant information from the context so you can stay more focused and do better work. To view an image, add it as {image_part} to {transcript_path}; you will see it on the next turn.

After each turn the framework appends one line with the turn number, the current context size, tokens and cost so far, and elapsed time. When the task is done, reply without calling a tool: that reply ends the task, so say what was produced and where.
```

The loop's skeleton (simplified from `runtime/agent.py`; the real file is ~100 KB, mostly provider adapters, streaming, retries, session recovery and UI events):

```python
messages = load("transcript.json")            # context = a file on disk
while True:
    reply = model(system=PROMPT, messages=messages, tools=[BASH])
    if not reply.tool_calls:                  # no tool call = done
        return reply.text
    for call in reply.tool_calls:             # the tool surface is always bash
        messages.append(run_bash(call.command, call.timeout_s or 120))
    messages.append(meter_line(...))          # one meter line per turn
    write("transcript.json", messages)        # persist first; the model may edit next turn
    if compaction and over_limit(...):
        messages = compact(messages)          # opt-in, off by default
```

Three invariants:

- **Only a loop**: no planner, subagent, tool router or RAG; the model ends the task by not calling a tool.
- **The only state is the transcript**: context is a file on disk; the framework writes it, the model edits it, and the next turn sends the model's version.
- **The only feedback is the meter**: context, tokens, cost and elapsed time after every turn; the model reads its own bill and decides whether to dig deeper or wrap up.

A companion 250-line, standard-library Python replica, [freehand-minimal-harness.py](freehand-minimal-harness.py), implements the same skeleton: one loop, one bash tool, an editable transcript and a per-turn meter; it also runs offline with `--demo`.

On top of that skeleton, four decisions go to the model:

| Decision | Typical harness | Freehand |
|---|---|---|
| How to approach the task (strategy) | rules, workflows and reminders in a long system prompt | a purely descriptive runtime prompt, no rules |
| What tools to use (execution) | dozens of pre-designed tools | one `bash` tool the model composes per task |
| How long a command runs (execution) | fixed timeouts and poll intervals | the model sets each command's timeout and can detach jobs |
| What stays in context (memory) | automatic compaction at a fixed threshold | the model manages and prunes its own context at runtime |

Automatic compaction remains available as an option, off by default and adapted from [pi](https://github.com/badlogic/pi-mono). The trade-off in the README is direct: presets are fixed before the model sees the task; weaker models need them, frontier models are constrained by them.

The first message carries only the environment (cwd, OS, shell, date, git root), the user-level `~/.freehand/AGENTS.md`, every `AGENTS.md` from the repository root down to the current directory (`CLAUDE.md` where a directory has no `AGENTS.md`), and one line per skill. Skill bodies stay out of context until the model reads them. Without skills or MCP servers, the first message is what it always was.

### 4. Mechanics

- **The `bash` tool** takes `command`, an optional `timeout_s`, and a required `description` (a human-facing title that never affects execution). The default timeout is 120 seconds; the model can set longer ones (minutes or more) and run detached jobs.
- **Context is a file**: `transcript.json` in the session directory is readable and writable by the model; `/context` opens it in `$EDITOR`; the model edits history with ordinary commands. When it does, the UI draws a rule saying how much changed. Compaction is opt-in and rolls older messages into a summary, archiving the full transcript under `log/outputs/compaction-*.json`.
- **The meter**: after every turn both the user and the model see context usage, tokens (with the cached share), cost and elapsed time. Cost comes from a built-in list-price table; an unknown model shows no cost rather than a wrong one. Under a ChatGPT sign-in the figure is the API-price equivalent, not the bill.
- **Sessions**: resume, fork/branch, per-turn file snapshots with `/undo`, export to HTML/Markdown, and a `--json` event stream. `/undo` restores files in the working directory only; it does not undo network calls, `git push`, `.gitignore`-excluded files, files over 1 MB or rebuildable directories.
- **MCP**: MCP does not change the tool surface. Servers are reached through commands: the model runs `freehand mcp tools <server>` and then `freehand mcp call <server> <tool> <json>`. A session with servers is told only their names and the `tools`/`call` commands; tool schemas are not preloaded. A repository cannot add servers, and server-initiated sampling, roots and elicitation are declined.
- **ACP**: `freehand acp` serves ACP v1 over stdio for editors and other local clients.
- **Security model**: no sandbox and no approval prompt; model commands run with your permissions. Trust only decides whether `AGENTS.md` and project skills load; it does not limit what commands can do. The available boundaries are a container/VM, a `pre_bash` hook that can refuse a command, `shell_environment_policy` to strip `*KEY*`/`*SECRET*`/`*TOKEN*` variables, and `/undo` snapshots. The official line: "you draw the boundary around Freehand, not inside it".

### 5. Evidence

Paper: [Freehand: The Bitter Lesson Comes to Agent Harnesses](https://arxiv.org/abs/2612.02442) (1 December 2026, 31 pages). The 11 settings from the README:

| Benchmark | Model | Freehand (score · cost/task) | First-party harness (score · cost/task) |
|---|---|---|---|
| Terminal-Bench 4 | GPT-6-astra | **57.1%** · **$3.12** | Codex 54.6% · $5.88 |
| | Claude Opus 5.5 | **61.9%** · **$3.38** | Claude Code 54.9% · $4.91 |
| | Gemini 4 Carbon | **57.1%** · **$8.76** | Gemini CLI 49.5% · $13.72 |
| Terminal-Bench Science | GPT-6-astra | **63.8%** · **$7.71** | Codex 58.1% · $12.99 |
| | Claude Opus 5.5 | **55.2%** · **$8.16** | Claude Code 54.3% · $12.86 |
| Agents' Last Exam | GPT-6-astra | **67.5%** · **$1.92** | Codex 63.6% · $4.45 |
| | Claude Opus 5.5 | **66.5%** · **$1.16** | Claude Code 62.2% · $2.29 |
| OSWorld 2.1 | GPT-6-astra | **76.2%** · **$3.96** | Codex 68.3% · $14.94 |
| | Claude Opus 5.5 | **80.1%** · **$2.09** | Claude Code 74.9% · $7.49 |
| AutomationBench | GPT-6-astra | **49.5%** · **$0.56** | Codex 44.8% · $0.89 |
| | Claude Opus 5.5 | **54.4%** · **$0.19** | Claude Code 47.9% · $0.27 |

Averages over the five benchmarks with GPT-6-astra and Claude Opus 5.5: best mean score 63.2%, lowest mean cost per task $3.23, shortest mean normalized time 31.7 minutes. Against the first-party harnesses: +5.1 points at 49% lower cost, and every other harness 17–62% slower in a controlled side-by-side rerun. Freehand also beats OpenCode, Pi, DeepSeek Harness and the bash-only mini-swe-agent that still fixes its workflow and timeouts.

**The reversal on weaker models**: on Terminal-Bench 4, GPT-6 Sol scores 34.9% with Codex vs 29.2% with Freehand; Claude Sonnet 5.5 scores 41.6% with Claude Code vs 34.9%; DeepSeek V4.1 Flash scores 28.9% with DeepSeek Harness vs 23.8%.

**How to read the numbers**:

- The advantage is better, cheaper and faster at the same time, not a cost-for-score trade; that is unusual for agent benchmarks.
- Coverage is broader than coding: OSWorld 2.1 is computer use and AutomationBench is automation. Calling it a "coding tool" understates the scope.
- These are still vendor-run benchmarks. A same-machine, same-endpoint rerun reduces environment differences but does not remove harness/model co-tuning, benchmark selection or pricing assumptions. The paper has ablations and other baselines; independent replication is still needed.
- Cost is at API list prices; a subscriber's number is not the bill. First-party harnesses win with weaker models, so "decide less" is not universally right.

### 6. What it means for devpulse

devpulse is a personal execution workbench: single-user, local-first, with Workspace / Workflow / Run owning execution, approval, audit and the factual record. It deliberately does not build an agent loop; it connects to external agents through MCP/ACP. Freehand sits on the other side of that boundary.

1. **MCP is the shortest path**. Freehand's MCP client does not preload tool schemas; the model calls `freehand mcp tools/call` on demand through bash. The planned `devpulse mcp serve` (stdio, read-only first, writes off by default) fits this model: the model lists workspaces/workflows/runs, then reads details or starts a run. Freehand can be the first external client and end-to-end check for the devpulse MCP server.
2. **ACP is a later option**. Freehand already serves `freehand acp`; if the devpulse workbench later hosts external agents, Freehand is a ready ACP v1 experiment. The product positioning still says devpulse is an ACP client/workbench, not an embedded agent loop.
3. **Three things worth borrowing**:
   - **The meter**: keep context, tokens, cost and time visible every turn. The devpulse Run page could keep elapsed time, resource use and retries visible as a permanent meter instead of hiding them in a details pane.
   - **Context as a file**: externalize the agent's context into inspectable, editable files. devpulse's `plan.conf`, task logs and event log already follow this idea; exposing them as MCP resources is the next step.
   - **Progressive disclosure**: one line per skill, server names for MCP, schemas read on demand. devpulse MCP `tools/list` and resource listings should be tiered too, instead of pushing a whole workspace into the model's context.
4. **Three things not to borrow**:
   - No sandbox and no approvals by default. devpulse writes must be approved, audited and replayable.
   - Replacing typed tasks with one bash tool. devpulse's DAG needs structured tasks/edges and verifiable outputs, not model-composed shell as the execution plan.
   - Treating "decide less" as universal. Weaker models, strong governance and multi-user settings all need presets.
5. **Competitive view**: if harnesses like Freehand keep improving, the generic agent shell commoditizes. devpulse's moat should be the execution record, DAG scheduling, approvals/audit and the local workbench, not another agent.

### 7. What to watch

- Replicate the 11 settings independently, at least sampling Terminal-Bench 4 and OSWorld 2.1.
- Watch whether first-party harnesses adopt model-managed context, a single tool and a meter, and whether Freehand's lead narrows.
- Watch the stability of Freehand's ACP/MCP client surfaces (alpha).
- If devpulse ships an MCP server, use Freehand as the first external client to verify `tools/list`, long tasks and the read-only boundary.
- Watch security incidents: no sandbox + MCP command execution + model-editable context is a high-risk combination.

### 8. References

- [microsoft/FreeHand](https://github.com/microsoft/FreeHand) (README, usage, config, security)
- [Freehand: The Bitter Lesson Comes to Agent Harnesses](https://arxiv.org/abs/2612.02442)
- [freehand-ai on PyPI](https://pypi.org/project/freehand-ai/)
- [AgentOpt series](https://microsoft.github.io/SkillOpt/agentopt/)
- A minimal replica in this repository: [freehand-minimal-harness.py](freehand-minimal-harness.py) (demonstrates the core design only; not official Freehand code)
