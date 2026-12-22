# **本地任务流程编排 DSL：重新设计方案（LocalFlow DSL 0.1）**



推荐方案

基于原提案重构



这次不再仅仅修补原来的设计，而是在保留核心思想的基础上，重新定义语言模型、执行语义和运行时架构。

我的建议是将这套 DSL 定位为：

**一个面向单机自动化的、声明式、类型化、可解释的工作流描述语言。**

它吸收 Ansible 的任务执行与状态收敛思想，以及 Camel 的流程控制思想，但不复制两者的抽象。

新方案有五个核心变化：

1. 将 Task 改为 **Action**，明确区分动作定义和动作调用。
2. 将幂等性从简单的 Boolean 标记升级为明确的执行策略。
3. 将 Flow 统一为 Step 序列，所有控制结构都有一致的执行语义。
4. 将 Context 拆分为 Variables、Results、Loop Scope 和 Error Context。
5. 将异常处理、重试、超时和补偿纳入统一的执行生命周期。

# **一、重新定义核心概念**

原提案的 Flow / Task 两层模型方向正确，但 Task 这个概念同时承担了动作定义、参数声明、幂等策略和执行器分派，职责略显集中。

新方案建议采用四个核心概念。

**1. Workflow**

定义一次完整的自动化流程，包含变量、动作定义和步骤序列。

**2. Step**

流程中的执行单元，可以是 Action 调用，也可以是 Choice、Loop、Try 等控制结构。

**3. Action**

一个类型化的可执行动作，定义 Executor、参数、执行策略和结果。

**4. Runtime**

解释 Workflow，执行 Step，调度 Action，维护 Context 和执行状态。

其中，Context 是 Runtime 的基础设施，不再作为独立的 DSL 概念暴露给用户。

## **1.1 为什么建议将 Task 改为 Action？**

Task 在 Ansible、Camel 等系统中有各自的既定含义，容易引发概念混淆。

而 Action 更强调一次明确的操作。

例如：

- `ensure-directory`：确保目录存在。
- `build-project`：构建项目。
- `start-service`：确保服务启动。
- `send-notification`：发送通知。

Action 是定义，Step 是调用。

同一个 Action 可以在多个 Step 中调用，每次调用都生成独立的 Invocation。

# **二、重新设计顶层 YAML 结构**

建议统一采用：

```
apiVersion: localflow/v1

workflow:
  name: deploy-local
  description: Local application deployment

  vars:
    environment: production
    appDir: /opt/myapp

  actions:
    ensure-directory:
      type: shell
      mode: converge
      command:
        executable: mkdir
        args: ["-p", "${path}"]
      check:
        executable: test
        args: ["-d", "${path}"]

    build-project:
      type: shell
      mode: execute
      command:
        executable: make
        args: ["build"]
      workingDirectory: "${appDir}"
      timeout: 300s

    start-service:
      type: systemd
      mode: converge
      unit: myapp.service
      state: started

    check-health:
      type: http
      mode: execute
      method: GET
      url: http://127.0.0.1:8080/health

    notify:
      type: http
      mode: execute
      method: POST
      url: "${alertUrl}"

  steps:
    - ...
```

这里有几个刻意的变化。

| 原设计          | 新设计              | 原因       |
| ------------ | ---------------- | -------- |
| `version`    | `apiVersion`     | 明确描述语言版本 |
| `tasks`      | `actions`        | 区分定义与调用  |
| `flow.id`    | `workflow.name`  | 明确顶层流程身份 |
| `idempotent` | `mode`           | 描述实际执行策略 |
| `flow.steps` | `workflow.steps` | 减少不必要的嵌套 |

这里采用两种主要执行模式：

- `converge`：将资源收敛到目标状态。
- `execute`：执行一次明确的动作。

这比 `idempotent: true/false` 更能表达真实的执行意图。

注意：`converge` 不是对所有 Executor 强制实施同一套 check/apply 协议，而是要求对应执行器提供可靠的目标状态判断和收敛行为。

# **三、重新设计 Action 执行模型**

这是整个方案最重要的部分。

原设计用 `idempotent` 描述任务行为，但一个 Boolean 无法充分描述任务的执行方式。

新设计将 Action 分成两种模式。

## **3.1 converge：目标状态收敛**

用于确保某种状态成立。

例如：

- 确保目录存在。
- 确保服务启动。
- 确保配置文件内容正确。
- 确保指定进程运行。

定义：

```
actions:
  ensure-directory:
    type: shell
    mode: converge

    check:
      executable: test
      args: ["-d", "${path}"]

    apply:
      executable: mkdir
      args: ["-p", "${path}"]
```

执行过程：

```
开始执行
    │
    ▼
执行 check
    │
    ├── SATISFIED
    │       └── 返回成功，changed=false
    │
    ├── NOT_SATISFIED
    │       └── 执行 apply
    │                │
    │                ├── 成功 → 返回结果
    │                └── 失败 → 抛出异常
    │
    └── ERROR
            └── 抛出检查异常
```

需要注意：

- 检查成功不代表执行过操作。
- 检查失败不一定代表目标状态不满足。
- 检查发生错误必须与状态不满足区分。
- `apply` 的执行结果不能仅凭退出码推断实际状态变化。

这里建议 Shell Executor 对检查退出码进行显式配置：

```
check:
  executable: test
  args: ["-d", "${path}"]
  satisfiedExitCodes: [0]
  notSatisfiedExitCodes: [1]
```

未声明的退出码视为检查错误。

## **3.2 execute：一次性动作执行**

用于执行有明确动作语义的操作。

例如：

- 编译。
- 重启服务。
- 发送 HTTP 通知。
- 执行数据库迁移。
- 生成报告。

```
actions:
  build-project:
    type: shell
    mode: execute

    command:
      executable: make
      args: ["build"]

    timeout: 300s
```

执行器只负责执行，不要求提供 check。

这里需要特别区分：

`execute` 不代表一定发生了状态变化，也不代表操作一定不具备幂等性。

它只是表示 Runtime 不负责进行目标状态收敛。

## **3.3 Action 的标准结果**

建议统一采用：

```
TaskResult:
  status: succeeded
  changed: true
  executed: true
  result: null
  exitCode: 0
  duration: 1200ms
```

内部实际数据模型：

```
ActionResult:
    status: SUCCEEDED | FAILED
    changed: TRUE | FALSE | UNKNOWN
    executed: true | false
    result: Any
    exitCode: Optional<Integer>
    duration: Duration
```

其中：

| 字段       | 语义               |
| -------- | ---------------- |
| status   | Action 是否成功      |
| changed  | 是否确认产生了状态变化      |
| executed | 是否实际执行了动作        |
| result   | 执行器返回的数据         |
| exitCode | 进程退出码，非进程执行器可以为空 |
| duration | 执行耗时             |

`changed` 使用三态而不是 Boolean，是为了避免把无法判断的状态伪装成 false。

# **四、重新设计 Flow 控制结构**

新方案保留原来的 Choice、Loop、Delay，但统一采用更清晰的 Step 结构。

## **4.1 Action 调用**

```
steps:
  - call: ensure-directory
    with:
      path: /opt/myapp/logs
    as: logs
```

执行结果存入：

```
results.logs.status
results.logs.changed
results.logs.executed
results.logs.result
results.logs.exitCode
```

建议统一使用 `call` 表示 Action 调用。

不再使用：

```
- task: ensure-directory
```

这样从语法层面就能区分 Action Definition 和 Step Invocation。

## **4.2 Choice：条件分支**

建议：

```
steps:
  - choice:
      - when: "environment == 'production'"
        steps:
          - call: build-project

      - when: "environment == 'development'"
        steps:
          - call: build-debug

    otherwise:
      - call: notify
        with:
          message: "Unknown environment"
```

这里采用 first-match 规则：

1. 从上到下计算条件。
2. 第一个 true 对应的分支被执行。
3. 其余分支不再计算。
4. 没有匹配项时执行 otherwise。
5. 没有 otherwise 时跳过。

表达式必须返回 Boolean，否则产生 `ExpressionError`。

## **4.3 Loop：统一循环结构**

建议只保留两种形式。

**计数循环**

```
steps:
  - loop:
      count: 3
      steps:
        - call: check-health
          as: health
```

**条件循环**

```
steps:
  - loop:
      while: "health.result.status != 'ok'"
      maxIterations: 10
      interval: 2s

      steps:
        - call: check-health
          as: health
```

不再使用 `doWhile`。

这样可以统一规定：

```
1. 先判断 while 条件
2. 判断最大迭代次数
3. 执行循环体
4. 更新迭代计数
5. 执行 interval
6. 回到条件判断
```

循环上下文：

```
loop.index       当前迭代序号，从 0 开始
loop.iteration   当前迭代次数，从 1 开始
```

建议 0.1 限制：

- 不支持无限循环。
- 不支持并行循环。
- 不支持动态修改循环次数。
- 不支持循环体修改外部循环控制条件之外的运行时元数据。
- 循环体异常默认向外传播。

## **4.4 Delay：延迟执行**

```
steps:
  - delay: 2s
```

使用统一 Duration 类型，支持：

```
- delay: 500ms
- delay: 2s
- delay: 1m
```

要求：

- 必须大于等于零。
- 受 Workflow 超时限制。
- 可以响应取消。
- 不阻塞整个运行时工作线程。

# **五、重新设计异常处理机制**

这是新方案相对于原方案的一个重要变化。

我建议不再将 `onException` 作为 Workflow 的全局顶层属性，而是采用结构化的 `try / catch / finally`。

原因是异常处理本身也是流程的一部分，应该有明确的作用域。

## **5.1 Try / Catch / Finally**

```
steps:
  - try:
      steps:
        - call: build-project

        - call: start-service

        - call: check-health

    catch:
      - error: "ShellError"
        steps:
          - call: notify
            with:
              message: "Shell execution failed"

      - error: "HttpError"
        steps:
          - call: notify
            with:
              message: "HTTP request failed"

    finally:
      - call: cleanup
```

语义：

```
执行 try
    │
    ├── 成功
    │     └── 执行 finally
    │
    └── 失败
          │
          ▼
      匹配 catch
          │
          ├── 匹配成功 → 执行 catch
          │
          └── 无匹配 → 继续传播异常
          │
          ▼
      执行 finally
```

必须规定几个细节：

| 场景                | 行为                     |
| ----------------- | ---------------------- |
| try 成功            | 执行 finally             |
| try 失败，catch 匹配   | 执行 catch，再执行 finally   |
| try 失败，无 catch 匹配 | 执行 finally，再传播原异常      |
| catch 失败          | finally 执行后传播 catch 异常 |
| finally 失败        | Flow 失败，保留原异常作为关联异常    |
| finally 再次失败      | 保留主要异常和附加异常            |

**特别重要：catch 成功不自动恢复原流程。**

如果确实希望恢复，必须通过后续明确的控制结构实现，而不是依靠隐式异常吞噬。

## **5.2 将补偿和异常捕获分开**

Try/Catch 负责异常处理。

Compensation 负责恢复操作。

例如：

```
- try:
    steps:
      - call: deploy-new-version
      - call: start-service
      - call: check-health

  catch:
    - error: "WorkflowError"
      steps:
        - call: rollback-deployment
        - call: notify
```

这里的 `rollback-deployment` 是一个普通 Action。

DSL 不需要预先知道如何回滚，因为回滚操作属于具体业务逻辑。

这样可以避免为了实现补偿机制而给每种 Executor 强行定义反向操作。

# **六、重新设计 Context 数据模型**

建议 Context 不再是一个简单的全局字典，而是一个具有明确命名空间的运行时数据结构。

```
ExecutionContext
    │
    ├── vars
    │     └── Workflow Variables
    │
    ├── results
    │     └── Action Results
    │
    ├── loop
    │     └── Current Loop Scope
    │
    ├── error
    │     └── Current Exception
    │
    └── metadata
          ├── executionId
          ├── workflowName
          ├── startTime
          └── currentStep
```

表达式统一使用：

```
vars.environment
results.logs.changed
results.health.result.status
loop.index
error.message
metadata.executionId
```

## **6.1 变量作用域**

| 变量类型     | 生命周期        | 是否允许修改               |
| -------- | ----------- | -------------------- |
| vars     | 整次 Workflow | 是                    |
| results  | 整次 Workflow | 仅由 Action Runtime 写入 |
| loop     | 当前循环        | 由 Loop Runtime 管理    |
| error    | 当前异常处理作用域   | 只读                   |
| metadata | 整次 Workflow | 只读                   |

这样能够避免 Action 直接随意修改整个 Context。

## **6.2 结果绑定**

```
- call: check-health
  as: health
```

对应：

```
results:
  health:
    status: succeeded
    changed: false
    executed: true
    result:
      status: ok
```

同一个 `as` 重复使用时，采用最后一次成功调用覆盖规则。

但执行历史保留每一次 Invocation。

## **6.3 变量和结果不能混用**

例如：

```
vars:
  environment: production
```

只能通过：

```
vars.environment
```

访问。

任务结果：

```
results.health.result.status
```

不能直接使用：

```
health.status
```

这看起来稍微冗长，但对 DSL 来说是一种值得接受的明确性。

# **七、重新设计表达式系统**

建议采用轻量表达式语言，而不是完整模板引擎。

我推荐采用 **CEL 风格的表达式子集**。

## **7.1 表达式语法**

支持：

| 类型   | 语法                 |
| ---- | ------------------ |
| 属性访问 | `vars.environment` |
| 相等比较 | `==`、`!=`          |
| 数值比较 | `>`、`<`、`>=`、`<=`  |
| 逻辑运算 | `&&`、`\\|\\|`、`!`  |
| 括号   | `()`               |
| 字符串  | `'production'`     |
| 数字   | `10`、`3.14`        |
| 布尔   | `true`、`false`     |
| 空值   | `null`             |

例如：

```
when: "vars.environment == 'production' && results.logs.changed == true"
```

首期不支持：

- 任意函数调用。
- 动态代码执行。
- 文件系统访问。
- 网络请求。
- 任意 Python、JavaScript 表达式。
- 用户自定义函数。

这样可以保持表达式的纯计算属性。

## **7.2 表达式与模板插值分离**

条件：

```
when: "vars.environment == 'production'"
```

参数：

```
with:
  path: "${vars.appDir}/logs"
```

两者使用不同的解析流程：

```
Expression Engine
    → 输入 Context
    → 输出 Boolean / Number / String

Template Resolver
    → 输入模板
    → 输入 Context
    → 输出结构化参数或字符串
```

模板解析必须保留数据类型。

例如：

```
with:
  enabled: "${vars.enabled}"
```

如果 `vars.enabled` 是 Boolean，解析结果也应该是 Boolean，而不是字符串 `"true"`。

另外，模板只负责数据替换，不负责代码安全。Shell 参数必须始终通过参数数组传递，不能依赖模板转义来防止命令注入。

# **八、重新设计三种 Executor**

首期仍然只实现 Shell、Systemd、HTTP 三种类型。

但每种 Executor 应该有自己的参数规范和行为模型。

## **8.1 Shell Executor**

[Command Line Basics — Introduction to Python](https://images.openai.com/static-rsc-4/kAzyvfHU7vJOCO9V8gVc-82k9yQNaBAjrHEKnaharbsTpqdMQy3Y_f3eTctTllCMeAAVKjRDj_U8n9LiHbJn3mJOTOGP6ZYfpNfgZkFtmihVehwwcEe0yEq4KbK_TUjMwHpHD-UTca-NY_5XPQfL7Z-UhttfPrmucTqDvgkFZTY?purpose=inline)

[shanellis.github.io](https://shanellis.github.io/pythonbook/content/02-getting-started/commandline.html?utm_source=chatgpt.com)

推荐统一使用参数数组，不再默认采用字符串命令拼接。

```
actions:
  create-log-dir:
    type: shell
    mode: converge

    check:
      executable: test
      args:
        - -d
        - "${path}"
      satisfiedExitCodes: [0]
      notSatisfiedExitCodes: [1]

    apply:
      executable: mkdir
      args:
        - -p
        - "${path}"

    workingDirectory: /opt/myapp
    timeout: 10s
```

一次性执行：

```
actions:
  build:
    type: shell
    mode: execute

    command:
      executable: make
      args:
        - build

    workingDirectory: "${vars.appDir}"
    timeout: 300s
```

建议 Shell Executor 的核心约束：

1. 默认 `shell=false`。
2. 使用 executable + args。
3. 不自动继承不必要的环境变量。
4. 支持工作目录。
5. 支持超时和取消。
6. stdout、stderr 分开捕获。
7. 退出码明确映射到成功或失败。
8. 脚本模式必须显式声明。

如果确实需要 Shell 语法：

```
command:
  shell: bash
  script: |
    set -euo pipefail
    make build
```

不建议让普通字符串命令隐式经过 `/bin/sh -c`。

## **8.2 Systemd Executor**

[How to List Services in Linux](https://images.openai.com/static-rsc-4/0XdgPksPU38kY0l2hJs3PNFIx4DBFUY-1sHIhZvpa1lYMAz93t8PXZVFFpMHmLt5HdYdapHft3db0CLrbQuBmQb-_16-h-pIQA2SgrpGQCOD6xSm7E0D6GMNv7DB2AP5TXO1xXX-UMRvoQsIa9kNAdlOt2uxxO2K2qt9R6IXPAM?purpose=inline)

[itsfoss.com](https://itsfoss.com/linux-list-services/?utm_source=chatgpt.com)

将目标状态和动作分开。

目标状态：

```
actions:
  ensure-nginx:
    type: systemd
    mode: converge
    unit: nginx.service
    state: started
```

支持：

```
started
stopped
```

动作操作：

```
actions:
  restart-nginx:
    type: systemd
    mode: execute
    unit: nginx.service
    action: restart
```

建议 0.1 暂不支持：

- 任意 systemctl 子命令。
- 任意用户级 systemd 管理。
- 动态修改 unit 文件。
- 复杂 systemd 属性管理。

后续可以扩展为 `enabled`、`masked` 等目标状态。

特别需要区分：

**服务进程处于 active 状态，不等于服务已经健康。**

健康检查应该交给 HTTP Executor 或专门的 Health Executor。

## **8.3 HTTP Executor**

[Rest и SOAP / Хабр](https://images.openai.com/static-rsc-4/C27oUZEPEfsZKMBptTUawd0_sN23gKOSrJyeZE3FDEiX4T0kbU-5BRd8YiytN8w6O02hFx7ujEVze_SF2aImlwKSZpRMMwLKPSH3m8FT6kcxJuEOScBMnzfhjL3A9hBaCVlNXcUy8Z8-lTa35vNzgALUiqdc_Dd8zxpqubpM_kU?purpose=inline)

[habr.com](https://habr.com/ru/articles/984750/?utm_source=chatgpt.com)

建议定义：

```
actions:
  check-health:
    type: http
    mode: execute

    request:
      method: GET
      url: http://127.0.0.1:8080/health

    timeout: 5s

    successStatusCodes:
      - 200
```

通知：

```
actions:
  notify:
    type: http
    mode: execute

    request:
      method: POST
      url: "${vars.alertUrl}"

      headers:
        Content-Type: application/json

      body:
        message: "${vars.message}"
        environment: "${vars.environment}"

    timeout: 10s
```

建议统一 HTTP 结果：

```
result:
  statusCode: 200
  headers: {}
  body:
    status: ok
```

失败类型至少区分：

- ConnectionError
- TimeoutError
- HttpStatusError
- ResponseParseError

超时必须允许结果状态为 UNKNOWN，因为请求可能已经在服务端执行。

0.1 默认不自动重试 HTTP 请求。

# **九、增加统一执行策略**

这是新设计中非常重要的一个增强。

Action 只描述操作本身，执行策略由 Runtime 统一管理。

建议支持：

```
actions:
  build:
    type: shell
    mode: execute

    command:
      executable: make
      args: ["build"]

    timeout: 300s
```

Workflow 级别：

```
workflow:
  name: deploy-local

  timeout: 15m

  steps:
    - call: build
```

执行时遵循：

```
Workflow Timeout
       │
       ▼
Step Execution
       │
       ▼
Action Timeout
       │
       ▼
Executor
```

建议规则：

- Workflow 超时是整个执行过程的总时间上限。
- Action 超时不能超过剩余 Workflow 时间。
- Delay 也占用 Workflow 执行时间。
- 取消信号向下传递给 Executor。
- 超时后不能简单假定外部副作用已经回滚。

## **9.1 Retry 的处理**

我的建议是 0.1 不引入独立 Retry Step。

但是在内部 Runtime 架构中预留 Retry Policy。

未来可以增加：

```
- call: check-health
  retry:
    maxAttempts: 5
    backoff: exponential
    initialInterval: 1s
    maxInterval: 10s
```

但必须满足：

- 错误类型可重试。
- 总耗时不超过 Workflow Timeout。
- 不自动重试可能重复产生副作用的操作。
- 超时结果未知时，需要显式允许重试。

不要将重试默认赋予所有 Action。

# **十、重新设计运行时架构**

建议 Runtime 内部拆分为六个模块。

## **LocalFlow Runtime Architecture**

**Definition Loader**

YAML Parser · Definition Model

**Validator**

Schema · Semantic Validation · Expression Validation

**Workflow Engine**

Step Interpreter

Control Flow

**Action Runtime**

Argument Resolver

Policy Handler

Result Binder

Error Handler

**Executor Registry**

Shell · Systemd · HTTP

**Shared Runtime Services**

Context Store

Expression Engine

Execution Recorder

Cancellation Manager

## **10.1 模块职责**

| 模块                | 主要职责              |
| ----------------- | ----------------- |
| Loader            | 解析 YAML，构建定义对象    |
| Validator         | 结构和语义校验           |
| Workflow Engine   | 解释 Step，管理流程      |
| Action Runtime    | 参数解析、执行策略和结果绑定    |
| Executor Registry | 按类型查找执行器          |
| Shared Services   | Context、表达式、记录和取消 |

这里有一个关键设计原则：

**Executor 不应该知道 Workflow 的存在。**

Shell Executor 不应该知道自己是在 Choice、Loop 还是 Try 中被调用的。

它只接收经过解析的执行请求，然后返回结果。

这能够保持执行器的可复用性和可测试性。

# **十一、完整部署流程示例**

下面用新设计描述一个完整的本地应用部署流程。

场景：

1. 确保日志目录存在。
2. 根据环境决定是否构建。
3. 启动 systemd 服务。
4. 循环检查 HTTP 健康状态。
5. 失败时执行补偿并通知。
6. 最终输出执行结果。

```

apiVersion: localflow/v1

workflow:
  name: deploy-local
  description: Local application deployment
  timeout: 15m

  vars:
    environment: production
    appDir: /opt/myapp
    logDir: /opt/myapp/logs
    alertUrl: http://127.0.0.1:8080/alert

  actions:

    ensure-log-dir:
      type: shell
      mode: converge

      check:
        executable: test
        args: ["-d", "${vars.logDir}"]
        satisfiedExitCodes: [0]
        notSatisfiedExitCodes: [1]

      apply:
        executable: mkdir
        args: ["-p", "${vars.logDir}"]

    build:
      type: shell
      mode: execute

      command:
        executable: make
        args: ["build"]

      workingDirectory: "${vars.appDir}"
      timeout: 300s

    start-service:
      type: systemd
      mode: converge
      unit: myapp.service
      state: started

    check-health:
      type: http
      mode: execute

      request:
        method: GET
        url: http://127.0.0.1:8080/health

      timeout: 5s
      successStatusCodes: [200]

    rollback:
      type: shell
      mode: execute

      command:
        executable: /opt/myapp/bin/rollback

      timeout: 60s

    notify:
      type: http
      mode: execute

      request:
        method: POST
        url: "${vars.alertUrl}"
        headers:
          Content-Type: application/json
        body:
          message: "${message}"

      timeout: 10s

  steps:

    - call: ensure-log-dir
      as: logs

    - choice:
        - when: "vars.environment == 'production'"
          steps:
            - call: build
              as: buildResult

      otherwise:
        - call: notify
          with:
            message: "Build skipped for non-production environment"

    - try:
        steps:
          - call: start-service
            as: service

          - loop:
              while: "results.health.result.status != 'ok'"
              maxIterations: 10
              interval: 2s

              steps:
                - call: check-health
                  as: health

      catch:
        - error: "WorkflowError"
          steps:
            - call: rollback

            - call: notify
              with:
                message: "Deployment failed, rollback executed"

        - error: "TimeoutError"
          steps:
            - call: notify
              with:
                message: "Deployment timed out"


```

这里有两个需要特别注意的地方。

**第一，HTTP 健康检查的返回结果需要统一映射。**

例如，HTTP Executor 应当把 JSON 响应解析为：

```
result:
  status: ok
```

如果响应不是预期格式，应该产生 `ResponseParseError`，而不是让表达式访问不存在的字段时静默返回 false。

**第二，示例中的 catch 仅用于演示流程结构。**

正式实现时，异常类型应该采用明确的继承关系和匹配规则，避免 `WorkflowError` 与 `TimeoutError` 重叠匹配造成不确定性。并且，循环达到上限应产生 `LoopLimitExceeded`，需要显式处理。

# **十二、错误模型设计**

建议建立统一异常体系。

```
LocalFlowError
    │
    ├── DefinitionError
    │     ├── YAMLParseError
    │     ├── SchemaError
    │     └── SemanticError
    │
    ├── ExpressionError
    │
    ├── WorkflowError
    │     ├── LoopLimitExceeded
    │     ├── TimeoutError
    │     └── CancellationError
    │
    └── ActionError
          ├── ShellError
          ├── SystemdError
          ├── HttpError
          ├── CheckError
          └── ApplyError
```

建议异常对象统一包含：

```
Error:
    type
    message
    cause
    executionId
    invocationId
    partialResult
    retryable
```

需要特别注意：

- DefinitionError 发生在执行之前。
- ActionError 表示具体动作执行失败。
- WorkflowError 表示流程控制或执行生命周期失败。
- CancellationError 表示取消，不应该简单当作普通任务失败。
- 超时后产生的外部状态可能未知。

异常匹配采用明确的类型继承关系，精确类型优先于父类型。每个异常只由当前最近的匹配 Catch 处理一次，未处理的异常继续向外传播。

# **十三、正式定义 0.1 的语言规范边界**

我建议不要在第一版支持过多构造。

0.1 纳入

| 模块          | 支持内容                             |
| ----------- | -------------------------------- |
| Workflow    | name、description、vars、timeout    |
| Action      | shell、systemd、http               |
| Action Mode | converge、execute                 |
| Step        | call、choice、loop、delay、try       |
| Exception   | catch、finally                    |
| Context     | vars、results、loop、error、metadata |
| Expression  | 属性访问、比较、逻辑运算                     |
| Template    | 变量插值                             |
| Execution   | 串行执行、超时、取消                       |
| Validation  | YAML、Schema、语义校验                 |

暂不纳入

| 模块                          | 暂缓原因           |
| --------------------------- | -------------- |
| Parallel                    | Context 并发写入问题 |
| Retry Step                  | 需要完整的副作用与重试语义  |
| Nested Workflow             | 需要子流程作用域设计     |
| Dynamic Action              | 影响静态校验和安全性     |
| Plugin System               | 增加运行时复杂度       |
| Remote Execution            | 超出本地场景定位       |
| Persistent Resume           | 需要持久化状态与恢复协议   |
| Event Trigger               | 需要事件生命周期模型     |
| Arbitrary Script Expression | 安全与可预测性问题      |

我特别建议暂缓 Nested Workflow。

它看起来很自然，但引入后就必须处理：

- 子流程变量作用域。
- 返回值。
- 异常传播。
- 超时继承。
- 子流程取消。
- 子流程结果绑定。

这些都不是简单增加一个 `workflow:` 字段就能解决的。

# **十四、建议的项目工程结构**

以 Python 实现为例，可以采用以下结构：

```
localflow/
│
├── pyproject.toml
│
├── src/
│   └── localflow/
│       │
│       ├── cli/
│       │   ├── main.py
│       │   └── commands.py
│       │
│       ├── definition/
│       │   ├── loader.py
│       │   ├── models.py
│       │   ├── schema.py
│       │   └── validator.py
│       │
│       ├── runtime/
│       │   ├── engine.py
│       │   ├── interpreter.py
│       │   ├── context.py
│       │   ├── state.py
│       │   ├── errors.py
│       │   ├── execution.py
│       │   └── recorder.py
│       │
│       ├── expression/
│       │   ├── parser.py
│       │   ├── evaluator.py
│       │   └── template.py
│       │
│       ├── actions/
│       │   ├── runtime.py
│       │   ├── registry.py
│       │   └── result.py
│       │
│       ├── executors/
│       │   ├── base.py
│       │   ├── shell.py
│       │   ├── systemd.py
│       │   └── http.py
│       │
│       └── utils/
│           ├── duration.py
│           └── logging.py
│
└── tests/
    ├── test_loader.py
    ├── test_validator.py
    ├── test_expression.py
    ├── test_context.py
    ├── test_workflow.py
    ├── test_exception.py
    ├── test_shell.py
    ├── test_systemd.py
    └── test_http.py
```

建议模块之间的依赖关系：

```
CLI
 │
 ▼
Definition
 │
 ▼
Workflow Runtime
 │
 ├── Expression
 ├── Context
 ├── Action Runtime
 │      │
 │      ▼
 │   Executors
 │
 └── Recorder
```

特别要避免 Executors 反向依赖 Workflow Runtime。

### **推荐的几个核心接口**

**Executor 接口**

```
class Executor:    def validate(self, definition):        ...    async def execute(self, request):        ...
```

**Action Runtime**

```
class ActionRuntime:    async def invoke(        self,        action_name,        arguments,        context,    ):        ...
```

**Workflow Engine**

```
class WorkflowEngine:    async def execute(        self,        workflow,        inputs=None,    ):        ...
```

即使未来换成 Go 或 Rust，这个架构划分仍然成立。

# **十五、实施路线**

建议分四个阶段开发，而不是一次性实现所有功能。

1. **阶段一：语言基础**
    - YAML Loader
    - Workflow / Action 数据模型
    - Schema 校验
    - Semantic Validator
    - Expression Engine
    - Context

   阶段验收：能够加载和校验 DSL
2. **阶段二：执行核心**
    - Workflow Interpreter
    - Action Runtime
    - Shell Executor
    - Choice / Loop / Delay
    - 超时和取消
    - 执行记录

   阶段验收：能够完成本地串行自动化
3. **阶段三：完整执行能力**
    - Systemd Executor
    - HTTP Executor
    - Try / Catch / Finally
    - converge 执行协议
    - 结果绑定
    - 错误传播

   阶段验收：完整跑通部署流程
4. **阶段四：稳定性验证**
    - 边界条件测试
    - 幂等测试
    - 异常补偿测试
    - Shell 安全测试
    - 超时和取消测试
    - 长时间循环测试

   阶段验收：0.1 语义稳定

另外，部署示例中应先执行一次健康检查，再进入条件循环，避免第一次读取尚未绑定的 `results.health`：

```
- call: check-health
  as: health

- loop:
    while: "results.health.result.status != 'ok'"
    maxIterations: 10
    interval: 2s
    steps:
      - call: check-health
        as: health
```

这样条件循环的初始状态是确定的。

# **十六、最终设计决策**

我建议正式采用以下设计：

| 设计维度   | 最终方案                     |
| ------ | ------------------------ |
| DSL 名称 | LocalFlow                |
| 核心模型   | Workflow + Step + Action |
| 执行模式   | converge / execute       |
| 流程模型   | 串行 Step Interpreter      |
| 分支     | Choice，first-match       |
| 循环     | Count / While            |
| 异常     | Try / Catch / Finally    |
| 参数传递   | with                     |
| 结果绑定   | as                       |
| 上下文    | 分层 Context               |
| 表达式    | CEL 风格子集                 |
| 模板     | 独立 Template Resolver     |
| 执行器    | Shell / Systemd / HTTP   |
| 并发     | 暂不支持                     |
| Retry  | 暂不开放，预留策略接口              |
| 执行记录   | 结构化记录                    |
| 语言版本   | localflow/v1             |

## **我的最终判断**

新方案相对于原方案，最大的改进不是增加了多少功能，而是建立了更明确的语义边界：

- Action 描述做什么。
- Step 描述何时做。
- Runtime 决定如何执行。
- Executor 负责具体操作。
- Context 负责状态传递。
- Validator 保证描述在执行前合法。

我认为还有一个原则值得特别强调：

**不要让 LocalFlow 成为一个 YAML 版本的 Ansible，也不要让它成为一个缩小版的 Camel。**

它应该专注于一个清晰的定位：

> LocalFlow 是一个以本地系统操作为执行基础，以类型化 Action 为执行单元，以结构化 Step 为流程控制模型的轻量级自动化工作流语言。

这个定位足够明确，也足以支撑后续的语言规范、解释器和执行器独立演进。
