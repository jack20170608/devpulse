# 设计提案：本地任务流程编排描述语言

## 1. 背景与问题

本地任务自动化目前主要有两类工具：

- **Ansible 类**：声明式任务单元，幂等语义强，但流程控制（条件、循环、异常补偿）用 YAML 表达时笨拙，复杂度上升后可读性急剧下降。
- **Camel 类**：流程编排表达力强（EIP 词汇表），描述与执行分离彻底，但面向消息中间件抽象（Exchange、Endpoint、Component），对本地进程/服务操作没有原生语义。

两者都没有为“本地任务的流程编排”提供一个**轻量、声明式、流控能力强**的描述模型。本提案提出一套新的 YAML 描述语言，吸收 Ansible 的“类型化幂等任务单元”和 Camel 的“步骤链流转模型”，面向单机本地执行场景，不引入消息队列、主机清单、连接插件等重型抽象。

## 2. 设计目标

- **流程编排优先**：条件分支、循环、异常补偿是一等公民，表达力对标 Camel EIP。
- **任务单元类型化**：每个任务声明类型和参数，执行器按类型分派；幂等性由显式标记决定，不靠猜测。
- **描述与执行分离**：YAML 只声明结构，运行时解释器负责驱动执行、维护上下文、求值表达式。
- **本地场景轻量**：执行载体是本地进程、HTTP、systemd 等，不涉及远程主机管理。

### 非目标

- 不做集群调度、远程主机编排（那是 Ansible 的领域）。
- 不做消息中间件集成（那是 Camel 的领域）。
- 不试图让一个任务同时具备声明式和命令式语义。

## 3. 核心模型

描述分两层，职责不混：

```
┌─────────────────────────────────────────┐
│  Flow 层：步骤链（choice/loop/onException）│
│  —— 决定“何时、按什么顺序、在什么条件下执行” │
├─────────────────────────────────────────┤
│  Task 层：类型化任务单元（shell/systemd/http）│
│  —— 决定“执行什么、如何判断是否需要执行”      │
└─────────────────────────────────────────┘
```

- **Task**：一个可执行动作，声明 `type`、参数、`idempotent` 标记。内部不承载流转逻辑。
- **Flow**：任务之间的顺序、条件、循环、异常处理。由流程引擎解释，不关心任务如何执行。
- **Context**：运行时维护的共享字典，存放任务输出（如 `changed`、`result`）和流程变量，供表达式求值。

## 4. 描述语言结构

### 4.1 顶层结构

```yaml
version: "0.1"

vars:              # 流程级变量，可在表达式中引用
  env: "prod"
  alertUrl: "http://localhost:8080/alert"

tasks:             # 任务定义，可复用
  <task-name>:
    type: <executor-type>
    idempotent: <bool>
    ...            # 类型相关参数

flow:              # 流程定义，步骤链
  id: <flow-id>
  steps:
    - ...
```

### 4.2 任务单元

任务按 `type` 分派到执行器。首期支持三种类型：

**shell 类型**

```yaml
ensure-dir:
  type: shell
  idempotent: true
  check: "test -d ${path}"       # 幂等检查命令，退出码 0 表示已达标
  apply: "mkdir -p ${path}"      # 未达标时执行的收敛命令
```

```yaml
build:
  type: shell
  idempotent: false
  command: "make build"          # 直接执行，无检查
```

**systemd 类型**

```yaml
start-service:
  type: systemd
  idempotent: true
  unit: "${name}"
  state: started                 # started / stopped / restarted
```

**http 类型**

```yaml
notify:
  type: http
  idempotent: false
  method: POST
  url: "${webhook}"
  body: "${message}"
```

**幂等语义**：`idempotent: true` 的任务，执行器先跑 `check`，退出码 0 则跳过 `apply`，返回 `changed: false`；否则执行 `apply`，返回 `changed: true`。`idempotent: false` 的任务直接执行 `command`，返回 `changed: true`（或执行器定义的其他结果）。标记是显式的，执行器不做猜测。

### 4.3 流程步骤

步骤分两类：**任务调用**和**流控构造**。

**任务调用**

```yaml
- task: ensure-dir
  args:
    path: "/opt/app/logs"
  as: logsDir          # 可选：将结果绑定到上下文变量名
```

执行后，上下文写入 `logsDir.changed`、`logsDir.result`、`logsDir.exitCode` 等字段。

**条件分支（choice）**

```yaml
- choice:
    when:
      - expression: "${env} == 'prod'"
        steps:
          - task: build
      - expression: "${logsDir.changed} == true"
        steps:
          - task: notify
            args: { webhook: "${alertUrl}", message: "dir created" }
    otherwise:
      steps:
        - task: log
          args: { message: "skipped" }
```

**循环（loop）**

计数循环：

```yaml
- loop:
    count: 3
    steps:
      - task: poll-status
```

条件循环：

```yaml
- loop:
    doWhile: "${health.status} != 'ok'"
    maxIterations: 5          # 必填，防止无限循环
    interval: 2000            # 毫秒，迭代间延迟
    steps:
      - task: check-health
```

**异常处理（onException）**

挂在流程级别，捕获指定异常类型后执行补偿步骤：

```yaml
flow:
  id: deploy-local
  onException:
    - exceptions: [ "ShellError", "HttpError" ]
      steps:
        - task: notify
          args: { webhook: "${alertUrl}", message: "failed: ${exception.message}" }
  steps:
    - ...
```

**延迟（delay）**

```yaml
- delay: 2000    # 毫秒
```

### 4.4 表达式

表达式用于 `choice` 条件、`loop` 条件、任务参数插值。语法为 `${path.to.value}`，支持：

- 上下文变量访问：`${logsDir.changed}`、`${env}`
- 比较运算：`==`、`!=`、`>`、`<`
- 布尔组合：`&&`、`||`、`!`
- 异常上下文：`${exception.message}`、`${exception.type}`

表达式引擎建议选轻量实现（如 CEL 子集或自研解析器），不引入完整模板引擎。

## 5. 执行模型

### 5.1 解释器循环

```
加载 YAML → 校验 schema → 初始化 Context（含 vars）
→ 解析 flow.steps
→ 对每个步骤：
    - task 调用：按 type 分派执行器，结果写入 Context
    - choice：求值表达式，选分支递归执行
    - loop：迭代执行内部步骤，维护迭代计数
    - delay：休眠
→ 捕获异常 → 匹配 onException → 执行补偿步骤
→ 输出流程结果
```

### 5.2 执行器接口

每种 `type` 对应一个执行器，接口约定：

```
execute(taskDef, args, context) -> TaskResult
  TaskResult: { changed: bool, result: any, exitCode: int }
  on failure: throw TypedError(type, message)
```

首期实现三个执行器：`shell`（子进程调用）、`systemd`（`systemctl` 命令封装）、`http`（HTTP 客户端）。执行器注册表按 `type` 字符串查找。

### 5.3 上下文与状态传递

- 任务输出通过 `as` 绑定到 Context，字段包括 `changed`、`result`、`exitCode`。
- `choice` 和 `loop` 的表达式从 Context 求值。
- `onException` 中可引用 `${exception.message}` 和 `${exception.type}`。
- Context 是流程级共享字典，生命周期与一次 flow 执行一致。

## 6. 与现有工具的边界

| 维度 | 本提案 | Ansible | Camel |
|------|--------|---------|-------|
| 任务单元 | 类型化 + 显式 `idempotent` 标记 | 模块 + 幂等语义 | Processor（无幂等概念） |
| 流转 | `choice`/`loop`/`onException` | `when`/`block`/`rescue` | EIP 词汇表 |
| 执行载体 | 本地进程/HTTP/systemd | SSH + 模块传输 | Exchange + Endpoint |
| 状态传递 | Context + 表达式 | `register` 变量 | Exchange 属性 |
| 适用场景 | 单机流程编排 | 多机配置管理 | 消息集成 |

本提案不替代 Ansible 的多机编排能力，也不替代 Camel 的消息中间件集成能力；它填补的是“单机本地任务的流程编排”这一空白。

## 7. 风险与待决问题

**表达式引擎选型**：需在 CEL、Jsonnet 子集、自研解析器之间取舍。建议首期用自研最小解析器（支持属性访问 + 比较 + 布尔组合），避免引入完整引擎的依赖和复杂度。

**循环终止保障**：条件循环必须强制 `maxIterations`，否则自动化脚本可能挂死。计数循环天然有界，无需额外约束。

**任务失败后的流程状态**：任务抛出异常后，流程是立即终止还是继续执行后续步骤？建议默认终止并走 `onException`，后续可通过 `continueOnError: true` 显式覆盖。

**并发执行**：首期不做并发，步骤链串行执行。若后续需要并行（如 Camel 的 `multicast`），再引入 `parallel` 构造，但会带来 Context 写冲突问题，需要设计隔离机制。

**Schema 校验**：YAML 描述需要 JSON Schema 校验，确保 `type` 合法、`idempotent` 与字段组合正确（如 `idempotent: true` 必须提供 `check` 和 `apply`）。校验在加载阶段完成，避免运行时才发现描述错误。

## 8. 最小可行原型范围

首期原型选 3-5 个真实本地任务验证闭环：

- `ensure-dir`（shell，幂等）：检查目录存在，不存在则创建。
- `start-service`（systemd，幂等）：确保服务运行。
- `build`（shell，非幂等）：执行构建命令。
- `notify`（http，非幂等）：发送通知。
- `check-health`（http，非幂等）：轮询健康端点。

流程示例：确保目录 → 条件构建 → 启动服务 → 循环检查健康（带上限）→ 异常时通知。跑通“加载 → 校验 → 解释 → 执行 → 上下文传递 → 异常补偿”全链路后，再评估语义边界是否清晰、YAML 是否可维护。
