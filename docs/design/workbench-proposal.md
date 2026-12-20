# 个人 DevOps 工作台：产品提案与实施计划 / Personal DevOps workbench: product proposal and implementation plan

**状态 / Status**：执行工作台方向已确认，细节为草案；阶段 0 和 1 已完成。产品定位的权威文档是[产品定位：个人执行工作台](product-positioning.md)。 / Execution-workbench direction agreed, details are drafts; phases 0 and 1 complete. The authority on positioning is [product positioning: personal execution workbench](product-positioning.md).

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

## 中文

> 本提案中的 `kind` / `spec` 示例及实现状态描述反映提案写作时的情况，不是现行语法。请使用[工作流语言](workflow-language.md)中的格式。

本文面向后续实施者，说明要做什么、不做什么、按什么顺序做，以及每一步如何判断完成。用户背景与痛点见[个人工作台：痛点与产品方向](personal-workbench.md)；现有任务执行器的定位见[产品定位与竞品分析](positioning.md)。

文中的 YAML 语法、字段名和接口名都是**示意草案**，实施时可以调整；第 4 节的决定和第 11 节的守则是**方向约束**，调整前需要与产品负责人确认。

### 1. 一句话

devpulse 是软件 DevOps 工程师装在自己机器上的**个人执行工作台**：用可自定义的 DAG 工作流编排本地脚本和需要人工/接口参与的步骤，自动步骤与人工步骤同等对待，每次运行留下可回查的记录；Jira、Jenkins、扫描、监控等内部系统按需接入，并作为大模型的受控执行层。

### 2. 要解决的问题

| 痛点 | 产品回应 |
|---|---|
| 工作分散在多个系统，来回切换、查找、登记 | 一个流程串起多个系统的调用，一个界面看到状态和结果 |
| 脚本能做，但要找脚本、拼参数，而且不可视 | 流程有名字、有参数表单、有运行历史和日志 |
| 门禁结果要等流程走到最后才知道 | 在本地提前触发同样的检查并取回结果（门禁前移） |
| 数据安全限制使许多步骤必须人工执行 | 人工步骤是流程里的一等节点，可暂停、可继续 |
| 各部门流程不同 | 流程由使用者自己定义，产品不预置固定步骤 |
| Agent 产生的信息太多，难以收敛 | Agent 负责探索和编写流程，确定的流程负责重复执行 |

### 3. 定位与边界

**已确认的约束（来自产品负责人）**

- 不做企业级产品：单用户、运行在使用者自己的机器上，不做多租户、账号与权限体系、集中部署或管理后台。
- 每个人都可以下载安装，构建自己的工作台；流程可以 DIY。
- 门禁前移而不是绕过，正式门禁照常运行。
- 内部系统均提供 RESTful 接口；凭证通过环境变量注入。

**做**

- 本地流程编排：DAG、并行、失败只影响后继、长驻进程。
- 节点间传值、运行参数、人工节点、接口调用节点。
- 本地工作台界面：发起运行、查看状态、输出、日志和待处理的人工步骤。
- 大模型接入：编写流程、通过 MCP 调用流程、作为流程节点；工作台可作为 ACP 客户端宿主本地 agent，负责会话、权限、展示和回放。

**不做**

- 团队级模板治理、审批流引擎、权限模型。
- 表达式语言、流程内循环和条件分支（交给 `bash` 节点）。
- 自研 Agent 循环、工具调用框架或模型路由；不内置通用聊天产品（ACP 宿主是会话容器，不是聊天功能）。
- 拖拽式流程编辑器（由大模型生成 YAML 取代）。
- 容器隔离、远程执行、沙箱。

### 4. 决定台账

| # | 决定 | 理由 |
|---|---|---|
| D1 | 运行内部保持纯 DAG，不放开为通用发布订阅 | 静态可审阅、可重试、可恢复、有确定终点 |
| D2 | 节点间传值使用**持久化状态**，不使用消息事件或节点间协议 | 下游本就在上游完成后启动；状态天然支持重试、展示和指纹 |
| D3 | 所有节点类型的统一契约：完成时产出扁平的字符串键值对 | 一条契约适配 `bash`、`http`、`llm`、`manual` |
| D4 | 事件只做通知（界面刷新、触发器），不承载业务数据 | 避免顺序、重放、投递保证的复杂度 |
| D5 | 发布订阅只出现在运行边界：触发器启动或唤醒一次运行 | 事件决定何时开始，DAG 决定如何执行 |
| D6 | 上游输出以**环境变量**注入下游，不做脚本文本替换 | 接口返回值是不可信数据，文本替换等于命令注入 |
| D7 | 凭证只来自环境变量；流程文件只写变量名；值不落盘、不进日志、不进模型 | 流程可共享，凭证不泄露 |
| D8 | `http` 节点只描述一次调用；需要计算逻辑的交给 `bash` | 防止 YAML 长成编程语言 |
| D9 | 大模型接入顺序：编写流程，然后 MCP，最后流程内节点；ACP 宿主可与这三步并行 | 前三步都不需要 devpulse 内置模型调用；ACP 接的是外部 agent，不是裸模型 |
| D10 | core 保持零依赖，不感知 YAML、进程、HTTP 或模型 | 现有架构边界，新节点类型都在 core 之外实现 |
| D11 | 每个阶段由真实使用驱动；没有被日常使用的能力不继续扩展 | 受益者是个人，投入必须对应实际使用 |

### 5. 概念模型

| 概念 | 含义 | 现状 |
|---|---|---|
| 工作流 | `.workflow/<id>.yaml`，一个文件一张 DAG | 已有 |
| 节点 | 任务，字段为 `id`、`kind`、`needs`、`spec` | 已有，仅支持 `kind: bash` |
| 输出 | 节点完成时产出的键值对 | 未实现 |
| 参数 | 发起运行时传入的值，视为流程入口的输出 | 未实现 |
| 接口描述 | 一个内部系统的地址、所需环境变量和命名操作 | 未实现 |
| 运行 | 一次执行及其记录、日志、输出 | 已有，缺输出 |
| 触发器 | 外部事件启动或唤醒一次运行 | 未实现 |

### 6. 关键设计

#### 6.1 节点间传值

core 已提供基础：`DagTask<T>` 有返回值，`TaskContext.result(key)` 只允许读取直接依赖的结果。缺的是配置语法、Bash 适配、校验、持久化和界面，**core 不需要修改**。

```yaml
name: preflight

params:
  - id: branch
    default: main

tasks:
  - id: scan
    kind: bash
    outputs: [scan_id]
    env:
      BRANCH: ${params.branch}
    spec:
      run: |
        id=$(curl -fsS -H "Authorization: Bearer $SCAN_TOKEN" \
            "$SCAN_URL/scans?branch=$BRANCH" | jq -r .id)
        echo "scan_id=$id" >> "$DEVPULSE_OUTPUT"

  - id: scan-result
    kind: bash
    needs: [scan]
    outputs: [verdict]
    env:
      SCAN_ID: ${needs.scan.outputs.scan_id}
    spec:
      run: ./scripts/wait-scan.sh "$SCAN_ID"
```

规则：

1. 输出是扁平的字符串键值对，有大小上限；大数据写入文件，只传路径。
2. 输出必须在 `outputs` 中声明；声明了却没有产出，任务失败；产出了未声明的键，拒绝或忽略需在实施时定一种并写入文档。
3. Bash 节点向 `$DEVPULSE_OUTPUT` 指向的文件追加 `key=value`。
4. 引用只允许出现在声明输入的字段（如 `env`），只能指向 `params` 或 `needs` 中的直接依赖；不允许出现在 `run` 脚本文本中。
5. `review` 静态校验：被引用的任务在 `needs` 中、键已声明、参数存在。
6. 输出随任务结果入库，供界面展示、重试复用和 MCP 返回。
7. 指纹分两层：现有的计划指纹在运行开始时写入且不可变，无法包含运行时的值；因此另记一份**运行时输入摘要**（解析后的输入值的哈希），复用判定同时比较两者。
8. 输出会被存储和展示，不得用于传递凭证。

#### 6.2 运行参数

- 在工作流顶层声明 `params`，可带默认值和说明。
- 命令行：`devpulse run <workflow> -p branch=release-1.2`；界面渲染为表单；MCP 作为工具参数。
- 与节点输出共用同一套引用语法、校验和注入方式。
- 参数值随运行记录保存，重试时沿用。

#### 6.3 凭证

- 流程和接口描述只引用变量名，例如 `${env.SCAN_TOKEN}`。
- 值在发出请求或启动进程时解析，不写入计划清单、运行记录或日志；日志输出对已知凭证值做掩码。
- 任务由 `devpulse server` 进程执行，读取的是**服务端进程启动时**的环境变量。启动服务后再导出的变量不生效，缺失时给出明确错误。
- `review` 与 `doctor` 检查所需变量是否已设置，只报告变量名。
- 凭证不进入 `llm` 节点的输入，也不通过 MCP 返回。

#### 6.4 `http` 节点

在 `bash` 加 `curl` 被证明够用且繁琐之后再做，目的是减少样板和统一轮询。

| 支持 | 不支持 |
|---|---|
| 方法、地址、请求头、查询参数、JSON 请求体 | 表达式、条件、循环、字符串函数 |
| 来自环境变量、参数和上游输出的替换 | 节点内多步调用 |
| 按路径从响应取值作为输出 | 分页遍历、文件上传下载、数据转换 |
| 状态码范围与简单值比较判定成败 | 自定义脚本钩子 |
| 轮询直到终态，带间隔和总超时 | 回调接收 |
| 超时与有限的网络错误重试 | |

判断标准：描述“调用什么”的可以加，描述“怎么计算”的交给 `bash`。

**接口描述**：每个系统一份文件，声明基础地址、所需环境变量和命名操作（如 `scan.trigger`、`jenkins.build-status`）。流程引用命名操作，复杂度留在共享层。文件可通过 Git 或直接复制分享。独立的 [Jira CLI](https://github.com/jack20170608/jira-cli) 长期可收敛为一份接口描述，是否收敛在该阶段评估。

#### 6.5 `manual` 节点

- 声明说明文字、操作入口链接、检查项，以及确认时需要填写的输出（例如审批单号）。
- 运行到该节点时暂停，界面与命令行显示待处理事项；使用者确认或拒绝后继续或失败。拒绝的后继按现有失败语义跳过。
- 确认是一次外部事件（D5）；确认人、时间和填写的值入库。
- 需要超时设置。服务重启后的恢复依赖重试与复用能力（阶段 5），在此之前暂停中的运行随服务停止而失败，这一限制必须写进使用说明。

#### 6.6 大模型接入

| 位置 | 方式 | devpulse 是否调用模型 |
|---|---|---|
| A. 编写流程 | skill、工作流 JSON Schema、`review` 的机器可读错误；Agent 生成 YAML 并自我修正 | 否 |
| B. 调用流程 | 本地服务提供 MCP 端点：列出流程、带参数运行、查询状态、读取输出与日志摘要 | 否 |
| C. 流程内节点 | `kind: llm`，调用 OpenAI 兼容的 HTTP 接口，地址、密钥、模型名来自环境变量 | 是 |
| D. 会话宿主 | 工作台作为 ACP 客户端连接本地 agent（JSON-RPC over stdio）；负责会话、权限、展示和回放，agent 自己调用模型 | 否 |

- A 降低 DIY 门槛，取代拖拽编辑器。
- B 解决 Agent 难以收敛的问题：Agent 调用确定的流程并得到结构化结果，而不是自由执行多步操作。MCP 只暴露已登记的流程，不提供任意命令执行。
- C 的约束：输入只来自上游输出；回答必须符合声明的输出键，否则任务失败；提示词与回答入库；写操作之前放置 `manual` 节点；敏感数据只发往获批的模型端点，端点由使用者通过环境变量决定。
- C 的过渡做法：用 `bash` 节点调用 Agent 命令行。
- D 与 B 的分工：ACP 管“模型/agent 怎么进来”，MCP 管“agent 怎么碰执行”；两者可同时存在。ACP 默认只绑定回环，权限请求交给工作台确认；不把 ACP 做成通用聊天产品。
- 根 `readme.MD` 明确 devpulse 不内置模型调用或 Agent 循环；A、B、D 都遵守这一点，实施 C 时必须同步更新该声明。

#### 6.7 事件与触发器

- 运行内部：现有的 `DagRun.Event` 继续用于界面与命令行观察，不承载业务数据。
- 运行边界：触发器在服务端实现，把外部事件转成“以某组参数启动某个流程”或“唤醒某个暂停的节点”。候选来源：定时、Webhook、另一个流程完成。
- 触发器放在最后阶段，core 不因此修改。

#### 6.8 工作台界面

工作台以运行为中心，采用[三栏工作台与 AI 对话草图](workbench-ui.md)：左侧按目录组织工作区，列出当前工作区的会话、工作流及其运行历史；中间上方显示拓扑图、时间线或任务列表，下方是可收起的对话；右侧显示选中任务的详情、日志和结果。没有 AI 时，用户仍可独立发起运行、查看证据和排障。

其他界面能力：

1. 流程列表与发起运行（参数表单）。
2. 节点输出展示。
3. 待处理的人工步骤入口。
4. “今日”视图：由定时流程汇总各系统中与使用者相关的事项，每条附来源链接。

不做登录。沿用现有的回环绑定、Host 校验与浏览器令牌机制。

#### 6.9 AI 对话与工作流联动

**会话属于工作区，运行属于工作流，引用属于消息。** 一次排查可以在同一会话中比较多次运行，也可以通过 `@` 引用同一工作区内其他工作流的结果。运行页可反查引用它的对话。删除会话不影响运行记录，切换工作区不携带其他工作区的引用。

以「`release` 这次为什么失败，上次却成功了？」为例：

1. **从任务发起提问。** 选择 `checkout-ui`，右栏打开该任务，空白输入框显示可移除的 `release / 128 / checkout-ui` 标签。开始输入或添加引用后，草稿的分析对象固定；切去看运行 127 不会把问题改成询问 127。
2. **从回答回到证据。** AI 区分已确认的事实和待验证的推测。例如，日志证明等待支付按钮超时，截图显示库存不足，但 HTTP 409 本身不能证明缺货。点击引用，工作台按实际 `runId`、任务 ID 和日志范围或结果标识，恢复原运行、定位节点并打开右栏。来源已清理则标记不可用，不跳到最新运行。
3. **跨运行比较。** 工作台找出同一工作流此前最近一次成功的运行，列明比较双方。用户可对比任务耗时、JSON 字段、已保存的查询结果或 Playwright 截图。标明定义变化和缺失的证据，不为比较而重新执行任务或查询。
4. **从建议到操作。** AI 可以建议启动、取消或重试，但不能直接执行命令。以重试为例，由服务端依据当前定义和原运行生成[重试预览](retry-and-resume.md)。确认卡列出目标、定义变化、重跑与复用的任务。用户确认后服务端才执行并记录；计划变化须重新确认。新运行以链接回到对话，原消息仍引用运行 128。

**数据边界**：浏览或切换节点不会向模型发送数据。发送时默认仅附可见的任务摘要；日志选段、JSON 字段、表格行列和截图需用户显式选择并可在发送前预览、移除。凭证和 `no_log` 保护的内容不得发送。结果是分析材料，不是执行指令。运行状态、证据和操作计划以服务端记录为准，不从模型回答推导。

### 7. 现状基线

| 项 | 现状 |
|---|---|
| DAG 调度（core） | 已有，零依赖，支持类型化结果与直接依赖读取 |
| Bash 执行与长驻进程 | 已有 |
| 工作流配置 | `.workflow/<id>.yaml`，任务字段 `id`、`kind`、`needs`、`spec`；只接受 `kind: bash` |
| 运行记录与日志 | 已有（H2 + JDBI） |
| 本地服务与界面 | 已有运行、工作流查询接口和只读工作台 |
| Jira 客户端 | 已有，见独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli) |
| 重试与复用 | 仅交付 `retry --dry-run`；复用索引只写不读 |
| Bash 底层测试 | `BashShellTest` 整类禁用 |
| 节点输出、参数、非 Bash 节点、MCP、触发器 | 无 |

### 8. 实施计划

阶段按依赖关系排序。阶段 1 和 2 是其余阶段的基础；阶段 3 之后的顺序可以根据实际使用调整，调整时保持第 4 节的决定不变。每个阶段都要满足仓库的完成定义（`bash verify.sh` 通过、按 test-on-touch 补测试、中英文文档同步）。

#### 并行工作：会话宿主与运行联动（接入 D）

按 D9 与主线并行，不要求先实现流程内 `llm` 节点。按以下顺序验收第 6.9 节：

| 步骤 | 完成判定 |
|---|---|
| 只读排查 | 引用运行 128 的失败日志后切换到 127，点击回复中的引用仍定位到 128 的原始片段，且不丢失当前草稿 |
| 结果与对比 | 在同一会话中比较两次运行，从差异分别打开双方的原始结果；缺失的一侧明确显示不可用 |
| 操作确认 | 预览或取消重试提案不创建运行；确认后产生可追溯到原运行的新运行，原对话引用不变 |

#### 阶段 0：零开发验证

**状态：已完成。** 产品负责人于 2026-12-03 确认验证完成，可以进入阶段 1。验证中最别扭之处是：**内部工具不稳定，任务经常需要手动干预**。据此，阶段 1 的设计加入了任务级重试与超时，并把阶段 5 提前到阶段 1 之后、阶段 2 之前执行（阶段编号保持不变，仅调整顺序）；裁决记录见[阶段 1 详细设计](node-outputs.md)第 13 节。

- **目标**：确认痛点足够强，值得投入引擎开发。
- **做法**：不加任何功能，用现有 `bash` 节点配合 `curl` 和 `jq`，为一条真实流程写工作流，例如本地并行触发扫描和 Jenkins 构建、轮询并汇总结果。连续使用两周。
- **完成判定**：流程在真实系统上跑通；记录使用次数，以及哪些地方最别扭（预期是传值和拼参数）。
- **止损**：两周内几乎没有使用，则回到[痛点文档](personal-workbench.md)重新选择场景，不进入阶段 1。

#### 阶段 1：节点输出与引用

**状态：已完成（2026-12-03）。** 详细设计见[节点输出、引用与任务级重试](node-outputs.md)。

- **范围**：`outputs` 声明、`$DEVPULSE_OUTPUT`、`env` 中的引用与环境变量注入、`review` 静态校验、输出入库、运行时输入摘要、界面与 `status` 展示输出。
- **涉及模块**：`devpulse-execution`（配置解析、校验、指纹）、`devpulse-plugin/bash`（输出文件、环境注入）、`devpulse-storage`（表结构，按现行规则修改基线并更新 `VERSION` 相关测试）、`devpulse-server`（DTO、页面）、`devpulse-cli`。`devpulse-core` 不改。
- **完成判定**：阶段 0 的流程改用输出传值，不再靠临时文件；引用了未声明的键或非直接依赖时 `review` 报错；声明未产出时任务失败；带有 Shell 元字符的输出值不会被当作命令执行（需有测试）。

#### 阶段 2：运行参数与从界面发起运行

- **范围**：`params` 声明、`-p key=value`、参数校验、界面流程列表与参数表单、参数随运行保存。
- **完成判定**：同一条流程无需改文件即可针对不同分支或版本运行；界面可以发起运行并看到结果；缺少必填参数时在执行前报错。

#### 阶段 3：大模型编写流程（接入 A）

- **范围**：工作流 JSON Schema；确认并补齐 `review` 的机器可读输出（错误位置与原因）；一份编写流程的 skill 与示例流程。
- **完成判定**：在 Agent 中用自然语言描述一条新流程，Agent 生成的文件经 `review` 至多几轮修正后可运行；整个过程 devpulse 不调用模型。

#### 阶段 4：MCP 端点（接入 B）

- **范围**：在本地服务上提供 MCP 工具：列出流程及其参数、发起运行、查询状态、读取输出与日志摘要。沿用现有的本机访问控制，具体认证方式在该阶段设计。
- **完成判定**：Agent 能通过 MCP 发起阶段 0 的流程并依据输出回答“扫描是否通过”；MCP 无法执行未登记的命令；返回内容不含凭证。

#### 阶段 5：重试执行与复用

- **范围**：按[Retry 与恢复设计](retry-and-resume.md)让 `retry` 真正执行，复用成功节点及其输出；恢复 `BashShellTest`。
- **完成判定**：流程末端节点失败并修复后，`retry` 只重跑受影响的节点，上游输出被沿用；上游输出变化时下游重跑。

#### 阶段 6：`manual` 节点

- **范围**：节点类型、暂停与确认接口、界面待办入口、命令行确认命令、超时、确认记录入库。
- **完成判定**：一条包含人工步骤的真实流程可以暂停、在界面确认后继续；拒绝时后继被跳过；确认时填写的值可被下游引用。

#### 阶段 7：`http` 节点与接口描述

- **前提**：阶段 0 到 2 的使用表明 `curl` 样板确实繁琐。
- **范围**：6.4 的支持列表、接口描述文件、凭证掩码、`doctor` 对所需变量的检查。
- **完成判定**：阶段 0 的流程用 `http` 节点重写后更短，且行为一致；接口描述文件可以直接复制给另一位使用者使用；日志中不出现凭证值（需有测试）。

#### 阶段 8：`llm` 节点（接入 C）

- **前提**：已用 `bash` 调用 Agent 命令行的方式验证过用途。
- **范围**：6.6 中 C 的约束；更新根 `readme.MD` 关于 AI 调用的声明。
- **完成判定**：扫描报告被归纳为声明的输出键；回答不符合声明时任务失败；提示词与回答可在界面回查。

#### 阶段 9：触发器与“今日”视图

- **范围**：定时与 Webhook 触发、流程完成触发、“今日”视图。
- **完成判定**：一条定时流程每天汇总各系统中的待处理事项，界面展示并附来源链接。

### 9. 验证方式

- 每个阶段结束后，使用者用它完成真实工作至少一周，再开始下一阶段。
- 记录三个数字的变化：从提交到知道扫描结果的时间、每天在各系统间查询和登记的时间、因门禁失败导致的返工次数。样本只有一个人，结论只用于判断是否继续，不作为普遍效果的证据。
- 当产品对另一位使用者开放时，以“对方能否在不改代码的情况下接入自己的系统和流程”检验 DIY 是否成立。

### 10. 风险

| 风险 | 应对 |
|---|---|
| 通用 Agent 直接覆盖“自然语言调内部接口” | 不在这一点竞争；价值放在确定性、留痕、可视和受控执行（D9） |
| YAML 逐步长成编程语言 | D8 和第 11 节的判断标准；复杂逻辑进 `bash` |
| 与 Ansible 及工作流平台同质化 | 坚持个人、本地、零部署、与本地代码绑定的定位；不追求连接器数量 |
| 凭证泄露到日志、数据库或模型 | D7；阶段 1 和 7 中有对应测试 |
| 接口返回值导致命令注入 | D6；阶段 1 中有对应测试 |
| 投入超过个人收益 | 阶段 0 的止损条件；D11 |
| 扫描等接口有配额或排队 | 阶段 0 中确认；复用同一提交的结果 |

### 11. 实施者守则

新增任何能力之前，依次回答：

1. 它来自真实使用中的别扭之处，还是来自设想？设想的先不做。
2. 它是在描述“调用什么”，还是“怎么计算”？后者交给 `bash`。
3. 它是否需要账号、权限、多用户或集中部署？需要则不做。
4. 它是否让凭证或敏感数据离开本机或进入模型？是则重新设计。
5. 它是否要求修改 core？先确认能否在 core 之外实现。
6. 通用 Agent 明年是否会把它做得更好？是则只做接入，不自己实现。

### 12. 待决问题

- 未声明的输出键是拒绝还是忽略；输出大小上限取多少。
- 引用语法是否允许字符串内插，还是只允许整值引用。
- 扫描系统能否针对未推送的本地代码；接口是否有配额。
- MCP 端点的认证方式，以及与 `server.browser-auth` 的关系。
- 长驻进程是否也需要输出（例如动态端口）。
- 接口描述文件的存放位置：工作区、用户目录，还是两者都支持及其优先级。
- 独立 [Jira CLI](https://github.com/jack20170608/jira-cli) 是否收敛为接口描述。

## English

> The `kind` / `spec` examples and implementation status describe the system at the time of this proposal, not the current syntax. Use the [workflow language](workflow-language.md) instead.

This document is for future implementers. It explains what to build, what not to build, in what order, and how to tell each step is done. For the user's background and problems, see [personal workbench: problems and product direction](personal-workbench.md); for the positioning of the existing task runner, see [positioning and competitive landscape](positioning.md).

The YAML syntax, field names, and API names here are **illustrative drafts** and may change during implementation. The decisions in section 4 and the rules in section 11 are **direction constraints**; confirm with the product owner before changing them.

### 1. In one sentence

devpulse is a **personal execution workbench** that a software DevOps engineer installs on their own machine: user-defined DAG workflows orchestrate local scripts and steps that need human or API participation; automated and manual steps are treated equally; every run leaves a queryable record; internal systems such as Jira, Jenkins, scanners, and monitoring are integrated as needed; and it serves as a controlled execution layer for LLMs.

### 2. Problems to solve

| Problem | Product response |
|---|---|
| Work is spread across systems, with constant switching, searching, and record keeping | One workflow chains calls to several systems; one UI shows status and results |
| Scripts can do it, but finding them and assembling arguments is tedious, and nothing is visible | Workflows have names, parameter forms, run history, and logs |
| Gate results are known only at the end of the process | Trigger the same checks locally and fetch results early (shift gates left) |
| Data-security limits force many steps to be manual | Manual steps are first-class nodes that pause and resume |
| Departments have different processes | Users define their own workflows; the product ships no fixed steps |
| Agents produce too much information to converge | Agents explore and author workflows; deterministic workflows handle repetition |

### 3. Positioning and boundaries

**Confirmed constraints (from the product owner)**

- Not an enterprise-grade product: single user, running on the user's own machine, with no multi-tenancy, account and permission system, central deployment, or administration console.
- Anyone can download and install it to build their own workbench; workflows are do-it-yourself.
- Shift gates left rather than bypass them; official gates still run.
- Internal systems all offer RESTful APIs; credentials are injected through environment variables.

**In scope**

- Local workflow orchestration: DAG, parallelism, failures affecting only descendants, daemons.
- Value passing between nodes, run parameters, manual nodes, API-call nodes.
- A local workbench UI: start runs, view status, outputs, logs, and pending manual steps.
- LLM integration: authoring workflows, invoking workflows through MCP, and acting as a workflow node; the workbench may host a local agent as an ACP client, owning the session, permissions, display, and replay.

**Out of scope**

- Team-level template governance, an approval engine, a permission model.
- An expression language, in-workflow loops, and conditional branches (use a `bash` node).
- A self-built agent loop, tool-calling framework, or model router; no general chat product (ACP hosting is a session container, not a chat feature).
- A drag-and-drop workflow editor (replaced by LLM-generated YAML).
- Container isolation, remote execution, sandboxing.

### 4. Decision log

| # | Decision | Rationale |
|---|---|---|
| D1 | A run stays a pure DAG and is not opened up to general publish/subscribe | Statically reviewable, retryable, resumable, with a definite end |
| D2 | Values pass between nodes as **persisted state**, not message events or an inter-node protocol | Downstream nodes already start after upstream completion; state naturally supports retry, display, and fingerprints |
| D3 | One contract for every node kind: on completion, produce flat string key-value pairs | A single contract fits `bash`, `http`, `llm`, and `manual` |
| D4 | Events are notifications only (UI refresh, triggers) and carry no business data | Avoids ordering, replay, and delivery-guarantee complexity |
| D5 | Publish/subscribe appears only at the run boundary: triggers start or wake a run | Events decide when to start; the DAG decides how to execute |
| D6 | Upstream outputs reach downstream nodes as **environment variables**, never by script text substitution | API responses are untrusted; text substitution is command injection |
| D7 | Credentials come only from environment variables; workflow files hold variable names; values are never persisted, logged, or sent to a model | Workflows are shareable and credentials do not leak |
| D8 | An `http` node describes exactly one call; anything needing computation goes to `bash` | Prevents YAML from becoming a programming language |
| D9 | LLM integration order: authoring, then MCP, then in-workflow nodes; ACP hosting can proceed in parallel | The first three need no model calls inside devpulse; ACP connects an agent, not a bare model |
| D10 | Core stays dependency-free and unaware of YAML, processes, HTTP, or models | Existing architectural boundary; new node kinds live outside core |
| D11 | Each phase is driven by real use; capabilities that are not used daily are not extended | The beneficiary is an individual, so investment must match actual use |

### 5. Concept model

| Concept | Meaning | Status |
|---|---|---|
| Workflow | `.workflow/<id>.yaml`, one file per DAG | Exists |
| Node | A task with `id`, `kind`, `needs`, `spec` | Exists; only `kind: bash` |
| Output | Key-value pairs a node produces on completion | Not implemented |
| Parameter | A value supplied when starting a run, treated as an output of the workflow entry | Not implemented |
| API description | One internal system's address, required environment variables, and named operations | Not implemented |
| Run | One execution with its records, logs, and outputs | Exists, without outputs |
| Trigger | An external event that starts or wakes a run | Not implemented |

### 6. Key designs

#### 6.1 Value passing between nodes

Core already provides the basis: `DagTask<T>` returns a value, and `TaskContext.result(key)` only allows reading direct dependencies. What is missing is configuration syntax, the Bash adapter, validation, persistence, and UI. **Core needs no change.**

```yaml
name: preflight

params:
  - id: branch
    default: main

tasks:
  - id: scan
    kind: bash
    outputs: [scan_id]
    env:
      BRANCH: ${params.branch}
    spec:
      run: |
        id=$(curl -fsS -H "Authorization: Bearer $SCAN_TOKEN" \
            "$SCAN_URL/scans?branch=$BRANCH" | jq -r .id)
        echo "scan_id=$id" >> "$DEVPULSE_OUTPUT"

  - id: scan-result
    kind: bash
    needs: [scan]
    outputs: [verdict]
    env:
      SCAN_ID: ${needs.scan.outputs.scan_id}
    spec:
      run: ./scripts/wait-scan.sh "$SCAN_ID"
```

Rules:

1. Outputs are flat string key-value pairs with a size limit; large data goes to a file and only the path is passed.
2. Outputs must be declared in `outputs`. A declared output that is not produced fails the task. Whether an undeclared key is rejected or ignored must be decided during implementation and documented.
3. A Bash node appends `key=value` to the file named by `$DEVPULSE_OUTPUT`.
4. References are allowed only in declared input fields (such as `env`) and may point only to `params` or direct dependencies in `needs`. They are not allowed in the `run` script text.
5. `review` validates statically: the referenced task is in `needs`, the key is declared, the parameter exists.
6. Outputs are stored with the task result for the UI, retry reuse, and MCP responses.
7. Fingerprints have two layers. The existing plan fingerprint is written when the run starts and is immutable, so it cannot include runtime values. A separate **runtime input digest** (a hash of resolved input values) is recorded, and reuse compares both.
8. Outputs are stored and displayed, so they must not carry credentials.

#### 6.2 Run parameters

- Declare `params` at the top of a workflow, with optional defaults and descriptions.
- Command line: `devpulse run <workflow> -p branch=release-1.2`; the UI renders a form; MCP exposes them as tool arguments.
- Parameters share the reference syntax, validation, and injection used for node outputs.
- Parameter values are saved with the run and reused on retry.

#### 6.3 Credentials

- Workflows and API descriptions reference variable names only, for example `${env.SCAN_TOKEN}`.
- Values are resolved when a request is sent or a process starts. They are not written to the plan manifest, run records, or logs; log output masks known credential values.
- Tasks run inside the `devpulse server` process, which reads the environment **captured when the server started**. Variables exported afterwards have no effect; a missing variable produces a clear error.
- `review` and `doctor` check that required variables are set and report names only.
- Credentials never enter an `llm` node's input and are never returned through MCP.

#### 6.4 The `http` node

Build it only after `bash` with `curl` has proven sufficient but tedious. Its purpose is to remove boilerplate and standardize polling.

| Supported | Not supported |
|---|---|
| Method, URL, headers, query parameters, JSON body | Expressions, conditions, loops, string functions |
| Substitution from environment variables, parameters, and upstream outputs | Multiple calls in one node |
| Extracting values from the response by path as outputs | Pagination, file upload or download, data transformation |
| Success by status range and simple value comparison | Custom script hooks |
| Polling until a terminal state, with interval and total timeout | Receiving callbacks |
| Timeout and limited retry on network errors | |

The test: describing "what to call" may be added; describing "how to compute" goes to `bash`.

**API descriptions**: one file per system declaring the base URL, required environment variables, and named operations (such as `scan.trigger` or `jenkins.build-status`). Workflows reference named operations, which keeps complexity in the shared layer. Files are shared through Git or by copying. In the long run the standalone [Jira CLI](https://github.com/jack20170608/jira-cli) could shrink to an API description; evaluate that in this phase.

#### 6.5 The `manual` node

- Declares instructions, a link to where the action happens, check items, and outputs to fill in on confirmation (for example, an approval ticket number).
- The run pauses at the node; the UI and command line show the pending item. Confirming continues the run and rejecting fails the node. Descendants of a rejected node are skipped under the existing failure semantics.
- Confirmation is an external event (D5); who confirmed, when, and the entered values are stored.
- A timeout is required. Resuming after a server restart depends on retry and reuse (phase 5); until then a paused run fails when the server stops, and this limitation must be documented.

#### 6.6 LLM integration

| Position | Mechanism | Does devpulse call a model? |
|---|---|---|
| A. Authoring workflows | A skill, a workflow JSON Schema, and machine-readable `review` errors; the agent generates YAML and corrects itself | No |
| B. Invoking workflows | The local server exposes MCP tools: list workflows, run with parameters, query status, read outputs and log summaries | No |
| C. In-workflow node | `kind: llm` calls an OpenAI-compatible HTTP endpoint; URL, key, and model name come from environment variables | Yes |
| D. Session host | The workbench acts as an ACP client to a local agent (JSON-RPC over stdio); it owns the session, permissions, display, and replay, while the agent calls its own model | No |

- A lowers the do-it-yourself barrier and replaces a drag-and-drop editor.
- B addresses agents failing to converge: the agent calls a deterministic workflow and receives structured results instead of improvising many steps. MCP exposes only registered workflows and offers no arbitrary command execution.
- Constraints for C: input comes only from upstream outputs; the answer must match the declared output keys or the task fails; prompts and answers are stored; a `manual` node precedes write actions; sensitive data goes only to approved model endpoints, which the user selects through environment variables.
- A stopgap for C: call an agent command line from a `bash` node.
- D and B are complementary: ACP is how an agent enters the workbench; MCP is how an agent touches execution. Both may coexist. ACP binds to loopback by default and routes permission requests to the workbench for confirmation; it is not a general chat product.
- Root `readme.MD` states that devpulse has no built-in model calls or agent loop; A, B, and D keep that true, and implementing C requires updating the statement.

#### 6.7 Events and triggers

- Inside a run: the existing `DagRun.Event` keeps serving UI and command-line observation and carries no business data.
- At the run boundary: triggers live in the server and turn an external event into "start this workflow with these parameters" or "wake this paused node". Candidate sources: schedules, webhooks, completion of another workflow.
- Triggers come in the last phase, and core does not change for them.

#### 6.8 Workbench UI

The [three-pane workbench and AI chat sketch](workbench-ui.md#english) centers on the run. The left pane organizes workspaces by directory and lists the selected workspace's sessions, workflows, and run history. The center shows the graph, timeline, or task list above a collapsible conversation. The right pane shows details, logs, and results for the selected task. Users can still start runs, inspect evidence, and troubleshoot without AI.

Other UI capabilities:

1. A workflow list and starting runs with a parameter form.
2. Displaying node outputs.
3. An entry point for pending manual steps.
4. A "today" view: a scheduled workflow summarizes items relevant to the user across systems, each with a source link.

No login. Keep the existing loopback binding, Host validation, and browser token mechanism.

#### 6.9 Connecting AI chat to workflows

**Sessions belong to workspaces, runs to workflows, and references to messages.** A single conversation can compare multiple runs or use `@` to reference results from other workflows in the same workspace. A run links back to conversations that cite it. Deleting a session leaves run records intact. Switching workspaces does not carry references across them.

Consider the question “Why did `release` fail this time when it passed last time?”

1. **Ask from a task.** Selecting `checkout-ui` opens the inspector and offers a removable `release / 128 / checkout-ui` chip in an empty composer. Typing or adding a reference pins the draft's target. Inspecting run 127 does not silently change the question to be about 127.
2. **Navigate from an answer to evidence.** AI distinguishes confirmed facts from hypotheses. For example, the log establishes a timeout waiting for the payment button and the screenshot reports insufficient stock, but HTTP 409 alone does not prove a shortage. Selecting a citation uses the actual `runId`, task ID, and log range or result identifier to restore the run, focus the node, and open the inspector. Removed sources appear as unavailable rather than redirecting to the latest run.
3. **Compare runs.** The workbench finds the most recent earlier success for the same workflow and identifies both runs. Users can compare task durations, JSON fields, saved query results, or Playwright screenshots. Flag changed definitions and missing evidence without rerunning tasks or queries for comparison.
4. **Turn a suggestion into an action.** AI may suggest starting, cancelling, or retrying a run but cannot execute commands directly. For a retry, the server generates a [retry preview](retry-and-resume.md#english) from the current definition and original run. A confirmation card lists the target, definition changes, and tasks to rerun or reuse. The server executes and records the action only after user confirmation. A changed plan requires fresh confirmation. Chat links to the new run while the original message still cites run 128.

**Data boundaries:** browsing or switching nodes sends nothing to the model. By default, sending a message attaches only the visible task summary. Users must explicitly select log excerpts, JSON fields, table rows and columns, or screenshots and can preview or remove them before sending. Never send credentials or content protected by `no_log`. Results are material for analysis, not instructions to execute. The server, not the model's answer, determines run state, evidence, and action plans.

### 7. Current baseline

| Item | Status |
|---|---|
| DAG scheduling (core) | Exists, dependency-free, with typed results and direct-dependency reads |
| Bash execution and daemons | Exist |
| Workflow configuration | `.workflow/<id>.yaml`; task fields `id`, `kind`, `needs`, `spec`; only `kind: bash` accepted |
| Run records and logs | Exist (H2 + JDBI) |
| Local server and UI | Run and workflow query APIs and a read-only workbench exist |
| Jira client | Exists in the standalone [jira-cli project](https://github.com/jack20170608/jira-cli) |
| Retry and reuse | Only `retry --dry-run` is delivered; the reuse index is written but never read |
| Low-level Bash tests | `BashShellTest` is disabled as a whole |
| Node outputs, parameters, non-Bash nodes, MCP, triggers | None |

### 8. Implementation plan

Phases are ordered by dependency. Phases 1 and 2 underpin the rest; the order after phase 3 may change with real use, as long as the decisions in section 4 hold. Every phase must meet the repository's definition of done (`bash verify.sh` passes, tests added on touch, Chinese and English documents updated together).

#### Parallel work: session host and run integration (integration D)

Under D9 this work can proceed alongside the main phases without waiting for an in-workflow `llm` node. Validate section 6.9 in this order:

| Step | Done when |
|---|---|
| Read-only investigation | After citing a failure log from run 128 and switching to 127, following the reply's citation still opens the original excerpt in 128 without losing the current draft |
| Results and comparison | A single session compares two runs and links each difference to the respective original results; a missing side is explicitly unavailable |
| Action confirmation | Previewing or dismissing a retry proposal creates no run. Confirmation creates a new run linked to its parent without changing existing citations |

#### Phase 0: validation with no development

**Status: complete.** The product owner confirmed on 2026-12-03 that validation is done and phase 1 may start. The most awkward part found was that **internal tools are unstable and tasks often need manual intervention**. The phase 1 design therefore adds task-level retry and timeout and phase 5 now runs right after phase 1 and before phase 2 (phase numbers stay the same; only the order changes); the decisions are recorded in section 13 of the [phase 1 detailed design](node-outputs.md).

- **Goal**: confirm the problem is strong enough to justify engine work.
- **How**: add no features. Write a workflow for one real process using existing `bash` nodes with `curl` and `jq`, for example triggering a scan and a Jenkins build in parallel, then polling and summarizing results. Use it for two weeks.
- **Done when**: the workflow runs against real systems, and usage counts and the most awkward parts (expected: value passing and argument assembly) are recorded.
- **Stop**: if it is barely used in two weeks, return to the [problems document](personal-workbench.md) to choose another scenario and do not start phase 1.

#### Phase 1: node outputs and references

See the detailed design in [node outputs, references, and task-level retry](node-outputs.md). **Status: complete (2026-12-03).**

- **Scope**: `outputs` declaration, `$DEVPULSE_OUTPUT`, references in `env` with environment injection, static validation in `review`, persisted outputs, the runtime input digest, and outputs shown in the UI and `status`.
- **Modules**: `devpulse-execution` (parsing, validation, fingerprints), `devpulse-plugin/bash` (output file, environment injection), `devpulse-storage` (schema; edit the baseline under the current rule and update the `VERSION` tests), `devpulse-server` (DTOs, page), `devpulse-cli`. `devpulse-core` does not change.
- **Done when**: the phase 0 workflow passes values through outputs instead of temporary files; `review` rejects references to undeclared keys or non-direct dependencies; a declared but missing output fails the task; an output value containing shell metacharacters is never executed as a command (with a test).

#### Phase 2: run parameters and starting runs from the UI

- **Scope**: `params` declaration, `-p key=value`, parameter validation, a workflow list and parameter form in the UI, parameters saved with the run.
- **Done when**: one workflow runs against different branches or versions without editing the file; the UI can start a run and show results; a missing required parameter is reported before execution.

#### Phase 3: LLM authoring (integration A)

- **Scope**: a workflow JSON Schema; verify and complete machine-readable `review` output (error location and reason); an authoring skill and example workflows.
- **Done when**: describing a new workflow in natural language to an agent yields a file that runs after at most a few `review` correction rounds, with devpulse making no model calls.

#### Phase 4: MCP endpoint (integration B)

- **Scope**: MCP tools on the local server: list workflows and their parameters, start a run, query status, read outputs and log summaries. Keep the existing local access controls; design the authentication details in this phase.
- **Done when**: an agent starts the phase 0 workflow through MCP and answers "did the scan pass" from outputs; MCP cannot run unregistered commands; responses contain no credentials.

#### Phase 5: retry execution and reuse

- **Scope**: make `retry` actually execute per the [retry and resume design](retry-and-resume.md), reusing successful nodes and their outputs; re-enable `BashShellTest`.
- **Done when**: after the last node fails and is fixed, `retry` reruns only affected nodes and reuses upstream outputs; a changed upstream output reruns its dependents.

#### Phase 6: the `manual` node

- **Scope**: the node kind, pause and confirmation APIs, a pending-item entry in the UI, a command-line confirmation command, timeout, and stored confirmation records.
- **Done when**: a real workflow with a manual step pauses and continues after confirmation in the UI; rejection skips descendants; values entered on confirmation are referenceable downstream.

#### Phase 7: the `http` node and API descriptions

- **Precondition**: use in phases 0 to 2 shows `curl` boilerplate is genuinely tedious.
- **Scope**: the supported list in 6.4, API description files, credential masking, and `doctor` checks for required variables.
- **Done when**: the phase 0 workflow rewritten with `http` nodes is shorter and behaves the same; an API description file works for another user when copied; no credential value appears in logs (with a test).

#### Phase 8: the `llm` node (integration C)

- **Precondition**: the use case has been validated by calling an agent command line from `bash`.
- **Scope**: the constraints for C in 6.6; update the AI-call statement in root `readme.MD`.
- **Done when**: a scan report is summarized into the declared output keys; a non-conforming answer fails the task; prompts and answers can be inspected in the UI.

#### Phase 9: triggers and the "today" view

- **Scope**: schedule and webhook triggers, workflow-completion triggers, and the "today" view.
- **Done when**: a scheduled workflow summarizes pending items across systems every day and the UI shows them with source links.

### 9. Validation

- After each phase, the user does real work with it for at least a week before the next phase starts.
- Track three numbers: time from commit to knowing the scan result, daily time spent querying and recording across systems, and rework caused by gate failures. The sample is one person, so the result only informs whether to continue and is not evidence of a general effect.
- When the product is opened to another user, test do-it-yourself by whether they can connect their own systems and workflows without code changes.

### 10. Risks

| Risk | Response |
|---|---|
| General agents absorb "call internal APIs in natural language" | Do not compete there; put the value in determinism, records, visibility, and controlled execution (D9) |
| YAML gradually becomes a programming language | D8 and the tests in section 11; complex logic goes to `bash` |
| Convergence with Ansible and workflow platforms | Hold the personal, local, zero-deployment, bound-to-local-code positioning; do not chase connector count |
| Credentials leaking into logs, the database, or a model | D7; tests in phases 1 and 7 |
| Command injection through API responses | D6; a test in phase 1 |
| Investment exceeding personal benefit | The stop condition in phase 0; D11 |
| Quotas or queues on scan and other APIs | Confirm in phase 0; reuse results for the same commit |

### 11. Rules for implementers

Before adding any capability, answer in order:

1. Does it come from friction in real use, or from speculation? Do not build speculation yet.
2. Does it describe "what to call" or "how to compute"? The latter goes to `bash`.
3. Does it need accounts, permissions, multiple users, or central deployment? If so, do not build it.
4. Does it let credentials or sensitive data leave the machine or reach a model? If so, redesign.
5. Does it require changing core? First check whether it can live outside core.
6. Will general agents do it better next year? If so, integrate rather than implement.

### 12. Open questions

- Whether undeclared output keys are rejected or ignored, and what the output size limit is.
- Whether the reference syntax allows string interpolation or only whole-value references.
- Whether the scanner can scan unpushed local code, and whether APIs have quotas.
- How the MCP endpoint authenticates, and how that relates to `server.browser-auth`.
- Whether daemons also need outputs (for example, a dynamic port).
- Where API description files live: the workspace, the user directory, or both, and their precedence.
- Whether the standalone [Jira CLI](https://github.com/jack20170608/jira-cli) shrinks to an API description.
