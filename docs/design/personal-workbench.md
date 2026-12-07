# 个人工作台：痛点与产品方向 / Personal workbench: problems and product direction

[中文](#中文) | [English](#english)

## 中文

**状态：问题研究与长期方向，不是当前产品范围。** 本文记录目标用户表达的背景和痛点，以及讨论中提出的企业场景假设；不代表功能已经实现。当前产品定位见[产品定位：个人执行工作台](product-positioning.md)。

### 用户与工作环境

目标用户是企业内部软件 DevOps 开发工程师，对内部系统从需求设计、产品设计、代码实现和测试，到上线、运维负责。日常工作横跨多个系统和团队，既有开发任务，也有交付、问题处理和沟通。

工作所需信息和操作散落在不同工具中，例如 Jira 缺陷跟踪、Jenkins CI/CD、企业自研安全及漏洞扫描、监控和运维系统，以及邮件和即时聊天。具体工具与接入权限因企业和部门而异。

### 已表达的痛点

1. **工作分散。** 每天需要在多个系统和消息通道间切换，查找信息、完成操作并跟进结果。用户希望在一个工作台中可视化和自动化地完成日常工作。
2. **安全限制下自动化不完整。** 大模型和 Skill 可以协助处理部分工作，但企业内部数据安全及系统访问限制使很多步骤仍须人工执行。产品需要让自动与人工步骤衔接，而不是假定所有数据都能交给模型。
3. **流程没有统一答案。** 不同部门的开发、测试、审批和发布流程不同；工作台需要兼容差异，而不是强迫所有人使用同一套固定步骤。
4. **仅有任务调度或看板不足以覆盖更广的企业工作。** 本地任务执行和运行日志是必要的基础，但只扩充执行看板，无法覆盖需求到运维的跨系统协作。个人 Agent 有潜力，但不应仅因有聊天界面或 Skill 就认定问题已经解决。当前产品先做执行工作台；本文记录的是更长期的企业场景研究。

### 已确认的约束与事实

以下内容由目标用户明确提出，不属于待验证假设：

- **不做企业级产品。** 定位是个人工具。按当前理解，这意味着运行在使用者自己的机器上、面向单个使用者，不做多租户、账号与权限体系、集中部署或组织级管理后台。
- **使用者可以 DIY 自己的工作流程。** 流程由使用者自己定义和调整，而不是由产品预置固定步骤。
- **门禁前移，而不是绕过。** 个人流程的目的是在本地提前触发与正式流程相同的检查（例如扫描）并取得结果，而不是等流程走到最后才发现未通过。正式门禁照常运行。
- **系统均提供 RESTful 接口。** Jira、Jenkins、扫描系统及其他内部系统都可以通过接口访问。
- **凭证通过环境变量注入。**

### 产品方向

devpulse 的长期方向是探索一个**面向企业内部工作的个人工作台**：围绕用户负责的系统和工作事项，汇集经授权可用的信息，展示进展和待处理事项，协调自动执行与人工操作，并在企业安全边界内辅助判断。

它应尽量减少跨系统重复查找、复制和登记，同时保留原系统作为其数据和审批的权威来源。个人化体现在工作上下文、关注范围和偏好；它不意味着绕过企业权限，也不要求采用某个特定模型或 Agent 框架。

这是长期研究目标，而不是说现有 devpulse 已具备这些能力。当前产品定位见[产品定位：个人执行工作台](product-positioning.md)；执行引擎的边界见[产品定位与竞品分析](positioning.md)。现有的本地任务执行与运行记录是基础；Jira 等集成的复用需按具体场景验证。具体的设计决定与分阶段计划见[产品提案与实施计划](workbench-proposal.md)。

### 设计原则与能力假设

以下是待验证的设计原则，不是对所有部门流程的既定规定：

| 方向 | 产品应解决的问题 |
|---|---|
| 工作与证据可追溯 | 把一个事项的状态、相关系统入口、依据、处理记录和下一步放在一起；区分原系统返回、人工确认与尚未验证的信息，避免把关联推断成事实。 |
| 人机协作可中断、可继续 | 能自动完成的步骤按授权执行；必须人工完成的步骤明确说明入口、检查对象和确认方式。等待人或外部系统期间保留上下文，回来后继续。 |
| 流程可适配 | 将系统接入、流程规则和个人视图分开考虑。部门的步骤、顺序、条件和审批可以不同；个人偏好不应覆盖组织强制要求。 |
| 安全与授权优先 | 数据访问、保存和模型使用遵循企业批准范围，尽量只处理必要信息或引用；不绕过现有权限、审批或人工操作。敏感内容不因便利被默认发送到外部模型。 |
| 自动化有边界 | 自动读取、生成建议、写入原系统和高风险操作应分别定义权限与确认规则。模型可辅助总结和起草，但不得冒充人工确认或自行替代审批。 |
| Agent 是可选能力 | 工作台应能在无模型或模型不可用时展示状态并支持人工推进；Agent 和 Skill 在数据及权限允许时提供帮助，而不是成为唯一操作入口。 |

流程适配可以先研究**连接器 + 流程模板 + 个人视图**的分层：连接器负责经授权的系统访问，模板描述部门要求，个人视图组织关注事项。这是实现假设，不要求预先建造通用低代码平台；流程变更、历史实例及审批规则如何处理仍需结合真实部门规则设计。

### 首个验证场景：待上线版本

作为候选起点，可选一个真实系统的一次上线准备，按系统、版本或构建产物、目标环境组织检查。工作台尝试关联已有构建结果与扫描或审批证据；无法自动访问的步骤保留人工检查入口及确认记录。若证据对应的版本或环境不一致，应提示人工复核，而不是推断放行。

这只是**验证场景，不是唯一工作流或已决定的实施范围**。具体步骤、证据要求和是否允许访问接口由对应团队确定。也可以选择需求跟进或故障处理等更痛的场景，前提是它更能验证核心价值。

### 验证与决策

1. 记录一名用户连续几次真实工作的流程：系统切换、等待他人或审批、重复核对和人工登记，建立改进前基线。
2. 用最小原型覆盖其中一条跨系统、含人工步骤的流程；先验证没有模型也能查看状态、继续工作和追溯依据。
3. 再用第二个流程或部门验证差异：只改变步骤或审批顺序时，评估是否能调整流程配置而不重写页面或核心逻辑；新系统是否需要额外接入要如实说明。
4. 对照基线评估用时、系统切换次数、重复登记、遗漏及返工，并记录用户是否愿意持续使用。样本较少时，观察结果不应被当成普遍效果。

**停止或调整条件：** 如果工作台只是重复录入原系统已有内容、增加审批负担，或其使用方式不符合企业数据政策，应缩小范围、改变方案或停止该方向。

### 待确认问题

- 哪一类日常工作最频繁、最耗时或最容易返工，适合作为首个场景？
- 各系统已提供接口；哪些步骤仍必须由人操作？接口是否有配额或调用限制？
- 工作台允许保存什么数据、保存在哪里、保留多久？哪些模型和部署方式获批？
- 哪些流程规则由部门负责，哪些可由个人调整？规则变化时，进行中的事项如何处理？
- 哪些操作允许自动执行，哪些必须预览、确认、审批或留存审计记录？
- devpulse 现有的调度能力和独立 [Jira CLI](https://github.com/jack20170608/jira-cli) 在哪些场景确实降低成本，哪些部分应该独立或暂不复用？

## English

**Status: problem research and a longer-term direction, not current product scope.** This document records the target user's stated context and problems, alongside enterprise-scenario hypotheses from the discussion. It does not claim that the capabilities exist. For current product positioning, see [product positioning: personal execution workbench](product-positioning.md).

### User and working environment

The target user is an enterprise software DevOps engineer responsible for internal systems from requirements and product design through implementation, testing, release, and operations. Daily work crosses systems and teams and includes development, delivery, incident handling, and communication.

Information and actions are spread across tools such as Jira for defect tracking, Jenkins for CI/CD, internally developed security and vulnerability scanners, monitoring and operations systems, email, and instant messaging. The specific tools and access permissions vary by organization and department.

### Stated problems

1. **Work is fragmented.** Daily work requires switching between systems and communication channels to find information, perform actions, and follow up on results. The user wants one workbench to visualize and automate daily work.
2. **Security constraints make automation incomplete.** LLMs and skills can help with parts of the work, but enterprise data security and access restrictions leave many steps requiring human action. The product needs to bridge automated and manual work rather than assume all data can be sent to a model.
3. **There is no single workflow.** Development, testing, approval, and release processes differ across departments. The workbench needs to accommodate those differences rather than impose one fixed sequence.
4. **A task scheduler or dashboard alone is not enough for the broader enterprise problem.** Local task execution and run logs are the necessary base, but expanding the execution dashboard alone does not cover cross-system work from requirements through operations. Personal agents are promising, but a chat UI or skills alone do not prove the problem is solved. The current product starts with the execution workbench; this document records the longer-term enterprise research.

### Confirmed constraints and facts

The target user stated the following explicitly; they are not hypotheses to validate:

- **Not an enterprise-grade product.** It is a personal tool. As currently understood, this means it runs on the user's own machine for a single user, with no multi-tenancy, account and permission system, central deployment, or organization-level administration.
- **Users can build their own workflows.** Users define and adjust workflows themselves rather than following fixed steps shipped with the product.
- **Shift gates left, do not bypass them.** A personal workflow exists to trigger the same checks as the official process (for example, scans) locally and get results early, instead of learning about a failure at the end of the process. Official gates still run.
- **Every system offers a RESTful API.** Jira, Jenkins, the scanners, and other internal systems are all reachable through APIs.
- **Credentials are injected through environment variables.**

### Product direction

The long-term direction for devpulse is to explore a **personal workbench for enterprise work**: organize around the systems and work items a user owns, bring together authorized information, show progress and outstanding actions, coordinate automated and manual work, and assist decisions within enterprise security boundaries.

It should reduce repetitive cross-system searches, copying, and data entry while keeping the original systems authoritative for their data and approvals. Personalization means adapting to the user's work context, interests, and preferences; it does not mean bypassing enterprise permissions or requiring a particular model or agent framework.

This is a longer-term direction, not a claim about current devpulse capabilities. For current product positioning, see [product positioning: personal execution workbench](product-positioning.md). Existing local task execution and run records are the base; reuse of integrations such as Jira must be validated against concrete scenarios. For the design decisions and phased plan, see the [product proposal and implementation plan](workbench-proposal.md). The execution-engine trade-offs remain in [positioning and competitive landscape](positioning.md).

### Design principles and capability hypotheses

These are principles to validate, not established requirements for every department:

| Direction | Problem the product should address |
|---|---|
| Traceable work and evidence | Keep an item's status, links to source systems, evidence, actions, and next step together. Distinguish source-system responses, human confirmations, and unverified information; do not present inferred correlations as facts. |
| Interruptible human–automation collaboration | Run automatable steps within granted permissions; make the entry point, object to check, and confirmation method clear for manual steps. Preserve context while waiting for a person or external system, then resume. |
| Adaptable workflows | Consider system integrations, workflow rules, and personal views separately. Departments may differ in steps, ordering, conditions, and approvals; personal preferences must not override mandatory organizational requirements. |
| Security and authorization first | Access, retention, and model use must stay within enterprise-approved boundaries. Process only necessary information or references where possible; do not bypass permissions, approvals, or manual procedures. Do not send sensitive content to external models by default for convenience. |
| Bounded automation | Define separate permissions and confirmation rules for automated reads, suggestions, writes to source systems, and high-risk actions. Models may summarize or draft, but must not impersonate human confirmation or replace approval. |
| Agents are optional | The workbench should still show status and support human progress without a model or when one is unavailable. Agents and skills can help when data and permissions allow, but are not the only entry point. |

For workflow adaptation, one approach worth investigating is **connectors + workflow templates + personal views**: connectors handle authorized system access, templates describe departmental requirements, and personal views organize the user's interests. This is an implementation hypothesis, not a commitment to build a general low-code platform first. Handling rule changes, existing instances, and approvals requires real departmental input.

### First validation scenario: a release candidate

As a candidate starting point, choose a real system and one release preparation, organizing checks by system, version or build artifact, and target environment. The workbench can try to link existing build results with scan or approval evidence; steps that cannot be accessed automatically retain a manual entry point and confirmation record. If evidence refers to a different version or environment, it should prompt human review rather than infer approval.

This is a **validation scenario, not the only workflow or an agreed implementation scope**. The relevant team determines the steps, required evidence, and whether API access is permitted. Requirements follow-up or incident handling may be better first scenarios if they are more painful and better test the core value.

### Validation and decisions

1. Observe several real pieces of work by one user, recording system switches, waits for people or approvals, repeated checks, and manual entry to establish a baseline.
2. Use a minimal prototype for one cross-system workflow with a manual step. First verify that status, resumption, and evidence remain usable without a model.
3. Validate differences with a second workflow or department. When only steps or approval order change, assess whether workflow configuration can be changed without rewriting the UI or core logic; state honestly when a new system requires an additional integration.
4. Compare time spent, system switches, duplicate entry, omissions, and rework against the baseline, and record whether the user wants to continue using it. A small sample is not evidence of a universal effect.

**Stop or change direction:** if the workbench merely duplicates entry in source systems, adds approval burden, or cannot be used within enterprise data policies, narrow the scope, change the approach, or stop.

### Open questions

- Which daily work is most frequent, time-consuming, or prone to rework and should be the first scenario?
- The systems already offer APIs; which steps must still be performed by a person, and do the APIs have quotas or rate limits?
- What data may the workbench retain, where and for how long? Which models and deployment options are approved?
- Which workflow rules belong to departments and which can individuals change? What happens to in-progress work when rules change?
- Which actions may run automatically, and which require preview, confirmation, approval, or an audit record?
- Where do devpulse's scheduling capabilities and the standalone [Jira CLI](https://github.com/jack20170608/jira-cli) actually reduce effort, and what should remain separate or not yet be reused?
