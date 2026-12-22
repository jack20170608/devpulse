# YAML 还是专用 DSL：任务流描述方式对比 / YAML or a dedicated DSL: comparing workflow authoring

[项目首页](../../readme.MD) | [中文](#中文) | [English](#english)

**状态 / Status**：观点对比文章，不是实现提案 / Opinion article, not an implementation proposal（2026-12-21）

本文讨论一个问题：描述任务流时，应该用 YAML 配置，还是直接使用一种专用 DSL？结论不是简单的“谁取代谁”，而是要看**图的静态性、作者是谁、工具的维护成本，以及你能不能接受把逻辑藏进表达式里**。

## 中文

### 1. 先对齐概念：YAML 和 DSL 不是反义词

严格说，YAML 只是一种数据序列化语法。一个带有 schema、条件、循环和表达式的 YAML 工作流文件，实际上已经是一种**以 YAML 为具体语法的外部 DSL**。因此真正的问题不是“YAML 还是 DSL”，而是：

> 任务流需要一个多可编程的描述层？它应该长什么样？谁来维护它？

常见形态可以分成三类：

| 形态 | 例子 | 描述逻辑放在哪里 |
|---|---|---|
| YAML schema + 小表达式语言 | GitHub Actions、Ansible、Argo Workflows、devpulse | 结构在 YAML；条件/变量在受限表达式里 |
| 外部专用 DSL | HCL、Starlark、CUE、Dhall、Bazel BUILD | 专门的语法、解析器、类型或求值规则 |
| 嵌入式 DSL / 宿主语言 SDK | Temporal Go/Java、Prefect Python、Airflow Python | 直接使用宿主语言，配合 SDK 构造图或流程 |

所以比较时必须拆开四个轴：

1. **具体语法**：通用数据格式，还是专用语法；
2. **执行模型**：静态 DAG，还是允许动态生成任务；
3. **表达能力**：纯声明式结构，还是允许条件、循环、函数和抽象；
4. **维护责任**：谁来提供 parser、类型检查、格式化、编辑器、调试和迁移工具。

YAML 和 DSL 的区别不是天然的，而是上面四个轴落在哪里。一个很小的 DSL 可以只有十几个关键字；一个失控的 YAML 模板也可能变成比 DSL 更难学的“字符串编程语言”。

### 2. 同一个流程，两种写法

下面是一个示意流程：准备版本号、并行测试两个模块、在版本匹配时发布。YAML 写法使用 devpulse 当前的 L2 语义：

```yaml
name: build
tasks:
  - id: prepare
    outputs: [version]
    shell: |
      echo "version=1.2.3" >> "$DEVPULSE_OUTPUT"
    register: prep

  - id: test
    needs: [prepare]
    loop: [core, cli]
    shell: mvn -pl {{ item }} test

  - id: publish
    needs: [test]
    when: "prep.outputs.version == '1.2.3'"
    shell: ./publish.sh
```

一个假设的专用 DSL 可能是：

```text
workflow build {
  task prepare(outputs: [version], register: prep) {
    shell "echo version=1.2.3 >> $DEVPULSE_OUTPUT"
  }

  task test(needs: prepare, loop: [core, cli]) {
    shell "mvn -pl ${item} test"
  }

  task publish(needs: test, when: prep.outputs.version == "1.2.3") {
    shell "./publish.sh"
  }
}
```

两者最终都可以编译成同一张 DAG。真正的差别不在“有没有花括号”，而在逻辑放在哪里、能否静态检查、错误如何定位、谁来维护语法。第二个例子只是示意，不是 devpulse 已经支持的语法。

### 3. 分维度对比

| 维度 | YAML 配置 | 专用 DSL |
|---|---|---|
| 入门与可读性 | 结构直观，非程序员也能读，适合展示和评审 | 语法更自由，但用户需要学习一套新语言；复杂 DSL 可读性反而下降 |
| 控制流 | 静态结构很强；条件、循环、异常一旦变多，容易退化成表达式堆叠 | 条件、函数、组合、错误处理可以成为正式语法，但动态控制流会削弱静态图分析 |
| 静态分析与规划 | 解析后即可得到 DAG，适合 dry-run、并行计划、DAG 可视化和复用判断 | 若要求先编译/类型检查也能做到；若允许运行时动态生成节点，则很难在运行前知道完整图 |
| 类型与校验 | JSON Schema/严格解析可以校验形状；变量引用、作用域、语义约束仍需自定义校验 | 编译器可以做更强的类型、作用域和跨文件检查，但语言设计本身要投入大量工作 |
| 复用与抽象 | 容易复制粘贴；include、角色、模板能帮忙，但锚点/合并键、隐式变量很快变复杂 | 函数、模块、接口、泛型更自然；代价是抽象层可能掩盖真实执行图 |
| 工具链与 IDE | 编辑器、diff、lint、文档和 LLM 语料生态成熟；但领域语义仍需自定义校验器 | 可做 LSP、补全、重构和格式化；这些都需要自己维护，且编辑器支持不会自动出现 |
| 安全与沙箱 | 数据文件不能自己执行，但表达式、模板和 shell 片段仍可能变成代码；需要禁 eval、限制语法 | 外部 DSL 可以做得安全，也可以允许任意代码；嵌入式 DSL 常直接继承宿主语言能力，边界更难控制 |
| 调试与错误定位 | 错误可直接指向 YAML 行号，但要处理表达式/模板位置 | 编译器错误通常更好，但需要维护 source map 和运行时语义 |
| 演进与版本 | schema 可演进，文本可存储、可被 API/UI 编辑；语义需要版本策略 | 语法、编译器、语义三者都要版本化；语言一旦被用户依赖，兼容和迁移成本很高 |
| 生态与作者 | UI、HTTP API、LLM、人工评审都能直接读写；社区语料多 | 更适合长期维护平台语言的团队；对临时用户和模型来说学习与生成成本更高 |
| 性能 | 解析和规划成本很低，瓶颈在执行阶段 | 编译/求值增加少量成本；主要成本是构建和维护语言前端 |

最容易被忽略的一点是：**YAML 方案不是免费的**。你仍然要写 parser、schema 校验、变量作用域检查、表达式引擎、错误定位和文档。专用 DSL 的成本不是从零开始，而是在这些基础之上再加上语法设计、格式化器、LSP、迁移和语言治理。

### 4. 两个现实陷阱

#### 4.1 YAML 长出表达式，最后变成一个“隐蔽 DSL”

这是 Ansible、GitHub Actions、Helm 一类系统常见的演变路径：一开始只有几个键值；为了支持条件、循环、模板和复用，YAML 字段里逐渐出现越来越强的表达式语言。最终系统同时拥有：

- YAML 的缩进和类型规则；
- 一套只有运行时才懂的自定义表达式；
- 字符串里嵌入的 shell/模板；
- 隐式默认值和变量优先级。

结果是：**好的 IDE 能力没有，DSL 的表达复杂度却已经有了**。错误定位变差，测试变难，模型和用户都更容易写出“看起来对、语义不对”的流程。

应对方法不是“永不加入表达式”，而是给表达式设一个**复杂度上限**：只做变量查找、模板插值和少量布尔/比较运算；禁止任意函数、过滤器链、动态 import 和 eval；所有表达式必须能在 dry-run 阶段做静态引用检查。一旦表达式语言需要类型系统、模块和 IDE 补全，就应该认真考虑把它提升为显式 DSL。

#### 4.2 DSL 长成第二个产品

DSL 最昂贵的部分往往不是 parser，而是围绕它的一整套产品：语法文档、格式化器、语法高亮、LSP、类型检查、版本迁移、错误诊断、示例、教程和编辑器插件。一个“简单的小语言”通常会在半年内遇到：

- 用户要求 `if`、循环、变量作用域和函数；
- 需要为不同任务类型扩展语法；
- 语言行为需要版本化；
- IDE 补全和错误提示要跟上；
- 旧工作流需要迁移。

如果团队只是想让单个用户写本地任务流，这套投资通常不划算；如果是长期平台、很多作者、需要强类型和编译期检查，DSL 的投入才可能收回。

### 5. 选择建议

#### 适合 YAML + 受限表达式

- 任务流以**静态 DAG** 为主，依赖关系用显式 `needs` 声明；
- 任务类型稳定，主要是 shell、daemon、debug/assert 等少数动作；
- 条件、循环和重试是少量声明式控制，不需要通用编程；
- 工作流主要面向个人、小团队，或被 UI、CLI、API 和 agent 共同编辑；
- 需要强 auditability：dry-run 能静态展示完整计划，DAG 可直接可视化；
- 希望使用现有 YAML 生态、diff、评审和 LLM 语料，不想维护一门语言。

#### 适合专用 DSL 或宿主语言 SDK

- 工作流需要大量组合抽象、类型化接口和跨文件复用；
- 依赖图和任务集合需要在编译期做类型检查、重构和静态验证；
- 团队有多语言/多平台用户，或者已经愿意长期维护语言工具链；
- 逻辑复杂度已经超过配置，更像“程序”而不是“配置”；
- 如果核心需求是**动态编排、长时间运行、人类审批和复杂错误恢复**，通常更适合嵌入宿主语言的 durable execution SDK，而不是文本 DSL。

#### 混合架构是更现实的答案

最稳妥的分层是：**一套执行模型和中间表示，多个作者前端**。

- YAML 作为当前的标准输入、存储格式和可视化表示；
- UI 表单最终生成同一套 YAML/AST；
- 未来如果确有必要，DSL 只作为编译器前端，把源码降级到同一个 `Plan`/AST，而不是拥有另一套运行时；
- 不允许出现两套语义：如果 YAML 和 DSL 生成的运行结果不一致，问题不在于语法，而在于架构失控。

### 6. 对 devpulse 的判断

devpulse 当前选择 YAML（L2 语义、`needs` DAG、受限表达式、显式动作），与产品定位是匹配的：

- 个人执行工作台，单用户、本地优先，工作流文件是核心资产；
- 工作流需要被 CLI、Web 工作台、服务端 API 和未来 agent 直接读取、创建、展示和编辑；
- dry-run、DAG 图、任务结果和运行历史是产品核心，需要静态可分析的计划；
- 已有严格的 YAML 解析和语义校验（拒绝未知字段、重复键、非法引用），表达式引擎刻意很小；
- P1/P2 增加的 tags、静态 include、roles、meta 等仍然保持声明式，不引入通用脚本执行。

因此现在不应该因为“YAML 看起来不够酷”就转向 DSL；更合理的路线是继续守住三条边界：

1. **表达式保持小**，不引入完整 Jinja、任意函数或隐式变量优先级；
2. **语义尽量静态可验证**，register 作用域、循环、断言和失败规则都能在计划阶段检查；
3. **控制流留在任务图里**：分支和依赖用 `needs`、`when`、显式任务表达，而不是塞进看不懂的 shell 字符串。

什么时候值得重新评估 DSL？当出现大量重复模式、需要基于类型的任务组合、表达式开始要求函数/模块/类型推断、或者 schema 本身已经变成事实上的编程语言时。到那时再把 DSL 做成同一 `WorkflowPlan` 的前端；不要把 DSL 做成第二套执行语义。

### 7. 结论

- YAML 与 DSL 的竞争，本质上是**作者体验、静态可分析性、表达能力、工具链成本**之间的取舍；
- YAML 适合声明式、静态 DAG、跨 UI/API/agent 协作的流程；DSL 适合复杂组合、强类型和长期平台化；
- 最大的风险不是选了哪一种，而是选完之后让两者不断互相侵蚀：YAML 里塞进越来越多模板逻辑，或者 DSL 慢慢变成无人维护的小编程语言；
- 先选一个权威执行模型，再选择前端语法。devpulse 当前继续以 YAML L2 为权威输入，保持表达能力克制，只有在复杂度越过明确阈值时才考虑加 DSL 前端。

## English

### 1. Align the concepts: YAML and DSL are not opposites

Strictly speaking, YAML is only a data-serialization syntax. A workflow file with a schema, conditions, loops, and expressions is already an **external DSL whose concrete syntax is YAML**. The real question is therefore:

> How programmable should the workflow description layer be, what should it look like, and who maintains it?

There are three common forms:

| Form | Examples | Where the logic lives |
|---|---|---|
| YAML schema + small expression language | GitHub Actions, Ansible, Argo Workflows, devpulse | Structure in YAML; conditions/variables in a restricted expression language |
| External dedicated DSL | HCL, Starlark, CUE, Dhall, Bazel BUILD | Dedicated grammar, parser, type system, or evaluation rules |
| Embedded DSL / host-language SDK | Temporal Go/Java, Prefect Python, Airflow Python | Uses the host language plus an SDK to build graphs or flows |

A useful comparison separates four axes:

1. **Concrete syntax**: a general data format or a dedicated grammar;
2. **Execution model**: a static DAG or dynamically generated tasks;
3. **Expressiveness**: purely declarative structure or conditions, loops, functions, and abstractions;
4. **Maintenance ownership**: who provides the parser, type checker, formatter, editor support, debugger, and migrations.

A small DSL can have only a dozen keywords; an out-of-control YAML template can become a string-based programming language that is harder to learn than a DSL.

### 2. The same flow, two authoring styles

The example prepares a version, tests two modules in parallel, and publishes when the version matches. The YAML version uses devpulse's current L2 semantics:

```yaml
name: build
tasks:
  - id: prepare
    outputs: [version]
    shell: |
      echo "version=1.2.3" >> "$DEVPULSE_OUTPUT"
    register: prep

  - id: test
    needs: [prepare]
    loop: [core, cli]
    shell: mvn -pl {{ item }} test

  - id: publish
    needs: [test]
    when: "prep.outputs.version == '1.2.3'"
    shell: ./publish.sh
```

A hypothetical dedicated DSL could look like this:

```text
workflow build {
  task prepare(outputs: [version], register: prep) {
    shell "echo version=1.2.3 >> $DEVPULSE_OUTPUT"
  }

  task test(needs: prepare, loop: [core, cli]) {
    shell "mvn -pl ${item} test"
  }

  task publish(needs: test, when: prep.outputs.version == "1.2.3") {
    shell "./publish.sh"
  }
}
```

Both can lower to the same DAG. The real difference is where logic lives, what can be checked statically, how errors are located, and who maintains the syntax. The second example is only illustrative; devpulse does not support it today.

### 3. Comparison by dimension

| Dimension | YAML configuration | Dedicated DSL |
|---|---|---|
| Learning curve and readability | Structure is obvious, readable by non-programmers, and suitable for review | Syntax is freer, but users must learn a language; complex DSLs can become less readable |
| Control flow | Strong for static structure; conditions, loops, and error handling can quickly become stacked expressions | Conditions, functions, composition, and error handling can be first-class syntax, but dynamic control flow weakens static graph analysis |
| Static analysis and planning | Parsing directly yields a DAG, good for dry-runs, parallel plans, visualization, and reuse decisions | A compile/type-check phase can provide the same benefits; runtime-generated nodes make the complete graph unknowable before execution |
| Types and validation | JSON Schema or strict parsing checks shape; variable references, scope, and semantic constraints still need custom validation | Compilers can provide stronger type, scope, and cross-file checks, but language design itself is substantial work |
| Reuse and abstraction | Copy/paste is common; includes, roles, and templates help, but anchors/merge keys and implicit variables quickly get complex | Functions, modules, interfaces, and generics are natural; abstractions can also hide the actual execution graph |
| Tooling and IDE | Editors, diffs, linters, documentation, and LLM corpora are mature; domain semantics still need custom validation | LSP, completion, refactoring, and formatting are possible, but they must be built and maintained; editor support does not appear automatically |
| Security and sandboxing | Data files cannot execute by themselves, but expressions, templates, and shell snippets can become code; avoid eval and limit syntax | An external DSL can be safe or allow arbitrary code; an embedded DSL inherits host-language capabilities and is harder to bound |
| Debugging and error location | Errors map directly to YAML lines, though expression/template locations need care | Compiler errors are often better, but source maps and runtime semantics must be maintained |
| Evolution and versioning | Schemas can evolve; text is storable and editable through APIs and UIs; semantics need a version policy | Grammar, compiler, and semantics all need versioning; compatibility and migration become expensive once users depend on the language |
| Ecosystem and authors | UIs, HTTP APIs, LLMs, and human review can read and write it directly; there is plenty of community material | Fits platform teams maintaining a language long-term; temporary users and models pay a higher learning/generation cost |
| Performance | Parsing and planning are cheap; execution dominates | Compilation/evaluation adds a little cost; the main cost is building and maintaining the language front end |

One easy fact to miss: **YAML is not free**. You still need parsing, schema validation, variable-scope checking, an expression engine, error locations, and documentation. A dedicated DSL does not start from zero; it adds grammar design, formatting, LSP support, migrations, and language governance on top of those foundations.

### 4. Two real-world traps

#### 4.1 YAML grows expressions and becomes a hidden DSL

Systems such as Ansible, GitHub Actions, and Helm often follow this path: begin with a few keys; add conditions, loops, templates, and reuse; and eventually grow a powerful expression language inside YAML fields. The result combines:

- YAML indentation and type rules;
- custom expressions only understood at runtime;
- shell/template strings embedded in values;
- implicit defaults and variable precedence.

You end up with **the complexity of a DSL but without its tooling**. Error locations get worse, tests get harder, and users and models write flows that look right but mean something else.

The answer is not "never add expressions"; it is to set a **complexity ceiling**: variable lookup, template interpolation, and a small set of boolean/comparison operations. Avoid arbitrary functions, filter chains, dynamic imports, and eval; every expression must be statically reference-checked during dry-run. Once expressions need types, modules, and IDE completion, seriously consider promoting them into an explicit DSL.

#### 4.2 A DSL grows into a second product

The expensive part of a DSL is rarely the parser. It is the product around it: syntax documentation, a formatter, syntax highlighting, an LSP, type checking, version migration, diagnostics, examples, tutorials, and editor plugins. A "small language" usually encounters demands for `if`, loops, variable scope, and functions within months, followed by plugin-specific syntax, language versioning, IDE support, and legacy migrations.

For a single user writing local task flows, this investment usually does not pay off. For a long-lived platform with many authors and a need for strong typing and compile-time checks, a DSL can earn its keep.

### 5. Recommendations

#### Choose YAML + restricted expressions when

- The flow is mostly a **static DAG** with explicit `needs`;
- Task types are stable and limited to shell, daemon, debug/assert, and similar actions;
- Conditions, loops, and retries are declarative controls, not general programming;
- Flows are authored by individuals or small teams and edited through UIs, CLIs, APIs, or agents;
- Auditability matters: a dry-run can show the complete plan, and the DAG is directly visualizable;
- You want existing YAML tooling, diffs, review workflows, and LLM corpora without maintaining a language.

#### Choose a dedicated DSL or host-language SDK when

- Flows need extensive composition, typed interfaces, and cross-file reuse;
- Graph and task sets need compile-time type checking, refactoring, and static verification;
- The team has many authors or is willing to maintain a language toolchain long-term;
- Logic has outgrown configuration and behaves more like a program;
- The core need is **dynamic orchestration, long-running work, human approval, and complex recovery**; a durable-execution SDK inside a host language is often better than a textual DSL.

#### Hybrid architecture is the realistic answer

The safest layering is **one execution model and intermediate representation, with multiple authoring front ends**:

- YAML is the standard input, storage format, and visual representation for now;
- UI forms eventually produce the same YAML/AST;
- If a DSL is needed later, it is only a compiler front end that lowers into the same `Plan`/AST, not another runtime;
- Never keep two semantics: if YAML and DSL produce different behavior, the problem is architecture, not syntax.

### 6. The devpulse position

devpulse's current choice — YAML with L2 semantics, a `needs` DAG, a small expression language, and explicit actions — fits its product positioning:

- It is a personal execution workbench, single-user and local-first, where workflow files are central assets;
- CLI, Web workbench, server API, and future agents all need to read, create, display, and edit workflows directly;
- Dry-run, DAG views, task results, and run history are core; they need statically analyzable plans;
- Strict YAML parsing and semantic validation already reject unknown fields, duplicate keys, and invalid references, and the expression engine is deliberately small;
- P1/P2 features such as tags, static includes, roles, and meta remain declarative rather than introducing a general scripting layer.

So there is no reason to switch to a DSL merely because YAML seems less sophisticated. A better route is to keep three boundaries:

1. **Keep expressions small**: no full Jinja, arbitrary functions, or implicit variable precedence;
2. **Make semantics statically verifiable**: register scope, loops, assertions, and failure rules should be checkable during planning;
3. **Keep control flow in the graph**: express branching and dependencies through `needs`, `when`, and explicit tasks rather than opaque shell strings.

When should the DSL question be revisited? When repeated patterns become excessive, typed task composition is needed, expressions require functions/modules/type inference, or the schema has effectively become a programming language. Even then, make the DSL a front end producing the same `WorkflowPlan`; do not create a second execution semantics.

### 7. Conclusion

- The YAML-versus-DSL choice is a trade-off among **author experience, static analyzability, expressiveness, and tooling cost**;
- YAML fits declarative static DAGs shared across UIs, APIs, and agents; a DSL fits complex composition, strong typing, and long-term platformization;
- The biggest risk is not choosing either one, but letting them erode each other: stuffing template logic into YAML, or growing an unmaintained mini programming language under the name of a DSL;
- Choose an authoritative execution model first, then the front-end syntax. devpulse should keep YAML L2 as its authoritative input, restrain expressiveness, and consider a DSL front end only when complexity crosses a clear threshold.
