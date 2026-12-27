# DevPulse Workbench

[中文](#中文) | [English](#english)

## 中文

DevPulse Workbench 是 devpulse 的新前端工作台项目，使用 **Next.js 16 + React 19 + TypeScript + Tailwind CSS 4**，采用 App Router 和 Turbopack。

**当前状态：可交互的界面演示，数据来自 `src/data/workbench.ts` 的 mock，尚未连接 devpulse-server 的 `/api` 接口。** 页面使用审批通过的[三栏工作台设计](../design/devpulse-dashboard/home-three-pane.html)和运行、任务、结果、对话数据。

前端已按静态资源方式集成到 devpulse-server：`npm run build:server` 会导出 `out/` 并复制到 `devpulse-server/src/main/resources/static/`，服务端默认 `/` 返回这个 Next.js 静态页面，随 JAR 一起发布。旧版 `/dashboard.html` 和上一版静态 `/workbench.html` 仍保留在同一个静态目录。

![DevPulse Workbench 工作台](docs/preview.png)

### 开发

需要 Node.js 20.9 或更高版本（推荐 npm）。

```bash
npm install
npm run dev       # http://localhost:3000
npm run lint
npm run build
npm run build:server   # 导出并同步到 devpulse-server 的 static 目录
```

### 打包到 devpulse-server

```bash
cd devpulse-workbench
npm run build:server

cd ..
bash build.sh cli
bash run.sh server start   # http://127.0.0.1:18080/
```

`build:server` 完成两件事：

1. 以 `output: "export"` 生成静态站点到 `out/`；
2. 把 `index.html`、`404.html`、`_next/`、图标和预览图复制到 `devpulse-server/src/main/resources/static/`。

脚本只替换 `index.html`、`_next/`、`404.html`、`icon.svg`、`devpulse-logo.svg`、`previews/` 等 Next 导出的文件，不会动 `dashboard.*`、`workbench.*` 和 `logo.svg`。`next dev` 仍可用于前端开发；静态导出后服务端不需要 Node.js 进程，也不需要 Next.js 代理。后续接入真实 `/api` 时，页面和 devpulse-server 同源即可。

### 已包含

- 三栏工作台：工作区、AI 会话、工作流、运行与任务详情
- 拓扑图、时间线、任务列表三种运行视图
- 任务详情、日志、结果预览（截图 / JSON / 表格 / 文本）
- 可拖动、展开、收起并记住宽度的任务详情面板
- 左侧导航收起为图标栏，窄屏下左右栏改为抽屉
- 运行、任务和结果之间的选择联动
- 会话新建与切换、演示消息发送、上下文引用和「引用到对话」
- 搜索过滤、工作流定义弹窗、结果放大预览和下载
- 1440、1280、1920 及 260–1100 窄屏的自适应布局

### 项目结构

```text
src/
  app/
    layout.tsx          页面 metadata、字体、全局样式
    page.tsx            首页入口
    globals.css         Tailwind 主题变量、布局助手和响应式样式
  components/
    workbench.tsx       工作台总状态、顶栏、弹窗、详情宽度拖拽
    sidebar.tsx         工作区、会话、工作流导航和图标栏
    run-view.tsx        运行标题、历史柱、三视图和 DAG
    chat-dock.tsx       对话消息区和输入区
    task-detail.tsx     任务详情、日志、结果列表和预览
    brand-mark.tsx      DevPulse 标志
  data/
    workbench.ts        演示用工作区、运行、任务、结果和会话数据
public/
  previews/checkout.png 结果预览截图
  devpulse-logo.svg     标志
```

### 下一步

1. 用服务端真实 API 替换 `src/data/workbench.ts`：运行列表与详情、任务日志、工作流定义、OpenCode 会话与事件。
2. 在静态导出下直接调用同源 `/api`，补上服务端 cookie 认证、加载与错误处理。
3. 按真实数据补充错误、加载、空状态和运行中状态。
4. 增加列表虚拟化、运行历史筛选和结果 artifact 的更多预览器。

## English

DevPulse Workbench is the new frontend workbench project for devpulse, built with **Next.js 16, React 19, TypeScript, and Tailwind CSS 4** using the App Router and Turbopack.

**Status: interactive UI preview with mock run, task, result, and chat data in `src/data/workbench.ts`; it is not yet connected to devpulse-server `/api` endpoints.** The page uses the approved [three-pane workbench design](../design/devpulse-dashboard/home-three-pane.html).

The frontend is integrated as static server resources: `npm run build:server` exports `out/` and copies it into `devpulse-server/src/main/resources/static/`. The server serves that Next.js static page at `/` and ships it in the JAR. The legacy `/dashboard.html` and the previous static `/workbench.html` remain in the same directory.

### Development

Node.js 20.9+ is required (npm recommended).

```bash
npm install
npm run dev       # http://localhost:3000
npm run lint
npm run build
npm run build:server   # 导出并同步到 devpulse-server 的 static 目录
```

### 打包到 devpulse-server

```bash
cd devpulse-workbench
npm run build:server

cd ..
bash build.sh cli
bash run.sh server start   # http://127.0.0.1:18080/
```

`build:server` 完成两件事：

1. 以 `output: "export"` 生成静态站点到 `out/`；
2. 把 `index.html`、`404.html`、`_next/`、图标和预览图复制到 `devpulse-server/src/main/resources/static/`。

脚本只替换 `index.html`、`_next/`、`404.html`、`icon.svg`、`devpulse-logo.svg`、`previews/` 等 Next 导出的文件，不会动 `dashboard.*`、`workbench.*` 和 `logo.svg`。`next dev` 仍可用于前端开发；静态导出后服务端不需要 Node.js 进程，也不需要 Next.js 代理。后续接入真实 `/api` 时，页面和 devpulse-server 同源即可。

### Included

- Three-pane workbench: workspaces, AI sessions, workflows, run and task detail
- Graph, timeline, and task-table run views
- Task details, logs, and result previews (screenshot / JSON / table / text)
- Task-detail pane that can be dragged, expanded, collapsed, and remembers its width
- Collapsible icon sidebar and left/right drawers on narrow screens
- Shared selection between runs, tasks, and results
- Session creation/switching, demo messages, context chip, and reference-to-chat
- Search filtering, workflow definition dialog, enlarged result preview, and download
- Responsive layouts for 1440, 1280, 1920, and 260–1100 px widths

### Structure

```text
src/
  app/
    layout.tsx          metadata, font, global styles
    page.tsx            home entry
    globals.css         Tailwind theme tokens, layout helpers, responsive CSS
  components/
    workbench.tsx       shared state, top bar, modals, detail resize
    sidebar.tsx         workspace/session/workflow navigation and icon rail
    run-view.tsx        run header, history bars, three views, DAG
    chat-dock.tsx       chat messages and composer
    task-detail.tsx     task details, logs, results, previews
    brand-mark.tsx      DevPulse mark
  data/
    workbench.ts        mock workspace, run, task, result, and chat data
public/
  previews/checkout.png result preview image
  devpulse-logo.svg     logo
```

### Next steps

1. Replace `src/data/workbench.ts` with real APIs: run list/detail, task logs, workflow definitions, OpenCode sessions and events.
2. Use same-origin `/api` calls now that the page is served from devpulse-server; handle authentication and the loopback cookie.
3. Handle real loading, error, empty, and in-progress states.
4. Add list virtualization, run-history filters, and more result-artifact previewers.
