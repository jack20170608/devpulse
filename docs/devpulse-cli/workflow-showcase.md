# Workflow showcase / Workflow showcase

[中文](#中文) | [English](#english)

## 中文

[Workflow 命令说明](pulse-commands.md) | [CLI 使用说明](../../devpulse-cli/README.md)

`.workflow/showcase.yaml` 是一份可直接运行的演示工作流，覆盖当前 P1 简单项和 P2 能力：

| 能力 | 演示位置 |
|---|---|
| 顶层变量、注册变量 | `prepare`、`command-demo`、`assert-demo` |
| 静态 `include_tasks` | `include_tasks: includes/showcase-common.yaml` |
| 顶层 `roles` | `roles/showcase/`（`defaults` / `vars` / `tags`） |
| `loop` + `loop_control` | `target-report`：`index_var`、`label`、`pause` |
| `command` | `command-demo`，直接 argv，不经过 shell |
| `args.creates` / `args.removes` | `sentinel`、`removed` |
| `no_log` | `secret-demo`，输出不会进入控制台 |
| `retries` / `until` / `delay` | `retry-demo`，第三次尝试成功 |
| `assert` / `debug` | `assert-demo`、`summary` |
| `meta` | `meta-flush`、`meta-end` |
| `meta: end_play` | `after-end` 被跳过，运行仍成功 |
| `tags` | `--tags demo` / `--skip-tags setup` |

### 运行

在仓库根目录（Windows 使用 Git Bash）：

```bash
rm -rf .devpulse/showcase
devpulse server start
devpulse run start showcase --workspace .
```

`prepare` 会创建 `.devpulse/showcase/`；该目录已被 `.gitignore` 忽略。首次运行后，`sentinel`
因 `args.creates` 存在而跳过，`removed` 因目标不存在而跳过。需要重新演示时删除该目录。

只演示标签选择：

```bash
devpulse run start showcase --workspace . --tags demo
```

查看运行结果：

```bash
devpulse run list --workspace .
devpulse run show <run-id> --format json
devpulse run logs <run-id> --task summary
```

### 预期现象

- `role-banner`、`include-demo` 输出角色和 included 任务结果；
- `command-demo` 输出 `command argv: devpulse`；
- `target-report` 生成 `target-api.txt`、`target-web.txt`、`target-worker.txt`；
- `retry-demo` 第 3 次尝试才成功；
- `secret-demo` 无 stdout；`removed` 被标记为 `SKIPPED` / `ARGUMENT_SKIP`；
- `assert-demo` 校验 succeeds；
- `meta-end` 后 `after-end` 为 `SKIPPED` / `END_PLAY`，整次运行成功。

## English

[Workflow commands](pulse-commands.md) | [CLI guide](../../devpulse-cli/README.md)

`.workflow/showcase.yaml` is a runnable demo covering the implemented P1 simple items and P2 features:

| Feature | Demo location |
|---|---|
| Top-level and registered variables | `prepare`, `command-demo`, `assert-demo` |
| Static `include_tasks` | `include_tasks: includes/showcase-common.yaml` |
| Top-level `roles` | `roles/showcase/` (`defaults` / `vars` / `tags`) |
| `loop` + `loop_control` | `target-report`: `index_var`, `label`, `pause` |
| `command` | `command-demo`; direct argv without a shell |
| `args.creates` / `args.removes` | `sentinel`, `removed` |
| `no_log` | `secret-demo`; output stays off the console |
| `retries` / `until` / `delay` | `retry-demo`; succeeds on the third attempt |
| `assert` / `debug` | `assert-demo`, `summary` |
| `meta` | `meta-flush`, `meta-end` |
| `meta: end_play` | `after-end` is skipped while the run succeeds |
| `tags` | `--tags demo` / `--skip-tags setup` |

### Run

From the repository root (use Git Bash on Windows):

```bash
rm -rf .devpulse/showcase
devpulse server start
devpulse run start showcase --workspace .
```

`prepare` creates `.devpulse/showcase/`, which is gitignored. After the first run, `sentinel` skips
because `args.creates` exists, and `removed` skips because its target is absent. Delete the
directory to replay it from scratch.

Run only the tag selection:

```bash
devpulse run start showcase --workspace . --tags demo
```

Inspect the run:

```bash
devpulse run list --workspace .
devpulse run show <run-id> --format json
devpulse run logs <run-id> --task summary
```

### What to expect

- `role-banner` and `include-demo` show role and included task output;
- `command-demo` prints `command argv: devpulse`;
- `target-report` writes `target-api.txt`, `target-web.txt`, and `target-worker.txt`;
- `retry-demo` succeeds only on attempt 3;
- `secret-demo` has no stdout; `removed` is `SKIPPED` / `ARGUMENT_SKIP`;
- `assert-demo` verifies the invariants;
- after `meta-end`, `after-end` is `SKIPPED` / `END_PLAY` and the run succeeds.
