# DevPulse Workbench

[中文](#中文) | [English](#english)

## 中文

DevPulse Workbench 是 devpulse 的新前端工作台项目，使用 **Next.js 16 + React 19 + TypeScript + Tailwind CSS 4**，采用 App Router 和 Turbopack。

**当前状态：已接入 devpulse-server 的真实数据。** 工作台从同源 `/api` 读取工作区、运行与任务详情、工作流定义、任务日志和 OpenCode 会话事件；来源与运行操作都走服务端接口。页面使用审批通过的[三栏工作台设计](../design/devpulse-dashboard/home-three-pane.html)。

前端按静态资源方式集成到 devpulse-server：`npm run build:server` 会导出 `out/` 并复制到 `devpulse-server/src/main/resources/static/`，服务端默认 `/` 返回这个 Next.js 静态页面，随 JAR 一起发布。旧版 `/dashboard.html` 与上一版静态 `/workbench.html` 已移除；工作区重命名/归档、系统信息、权限审批等旧版能力暂未迁移。

![DevPulse Workbench 工作台](docs/preview.png)

### 开发

需要 Node.js 20.9 或更高版本（推荐 npm）。

```bash
npm install
npm run lint
npm run build
npm run build:server   # 导出并同步到 devpulse-server 的 static 目录
```

前端联调通过 devpulse-server 的 `/api` 进行，因此浏览器访问的是由服务端提供同源静态页面的地址。`npm run dev` 只启动 Next 开发服务器；此时 `/api` 不在同源，真实数据请求会失败，适合不接后端的界面调整。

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
2. 把 `index.html`、`404.html`、`_next/`、图标等 Next 导出文件复制到 `devpulse-server/src/main/resources/static/`。

脚本只替换 Next 导出的文件；旧版静态页面已经移除。静态导出后服务端不需要 Node.js 进程，也不需要 Next.js 代理；页面与 devpulse-server 同源，直接调用 `/api`。

### 已包含

- 三栏工作台：真实工作区、AI 会话、工作流、运行与任务详情
- 拓扑图、时间线、任务列表三种运行视图
- 任务详情、日志、结果预览（文本、JSON，以及后续 artifact）
- 可拖动、展开、收起并记住宽度的任务详情面板
- 左侧导航收起为图标栏，窄屏下左右栏改为抽屉
- 运行、任务和结果之间的选择联动
- 会话新建与切换、真实 OpenCode 消息、上下文引用和「引用到对话」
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
    workbench.ts        API 类型、运行/任务适配与结果条目
  lib/
    devpulse.ts         同源 API 客户端
public/
  devpulse-logo.svg     标志
```

### 下一步

1. 补齐工作区重命名/归档、系统信息与 OpenCode 权限审批。
2. 增加运行历史筛选、列表虚拟化和结果 artifact 的更多预览器。
3. 改善大量任务时的拓扑图缩放与运行中刷新体验。

## English

DevPulse Workbench is the new frontend workbench project for devpulse, built with **Next.js 16, React 19, TypeScript, and Tailwind CSS 4** using the App Router and Turbopack.

**Status: connected to live devpulse-server data.** The workbench reads workspaces, run and task details, workflow definitions, task logs, and OpenCode session events from the same-origin `/api`; runs and prompts use the server endpoints as well. The page uses the approved [three-pane workbench design](../design/devpulse-dashboard/home-three-pane.html).

The frontend is integrated as static server resources: `npm run build:server` exports `out/` and copies it into `devpulse-server/src/main/resources/static/`. The server serves that Next.js static page at `/` and ships it in the JAR. The legacy `/dashboard.html` and previous static `/workbench.html` have been removed; workspace rename/archive, system information, and permission approvals from the old UI are not migrated yet.

### Development

Node.js 20.9+ is required (npm recommended).

```bash
npm install
npm run lint
npm run build
npm run build:server   # export and sync into devpulse-server static resources
```

Live data is served by devpulse-server under the same origin as `/api`. `npm run dev` only starts the Next development server; `/api` is not same-origin there, so real data requests fail. Use it for UI work that does not need the backend.

### Package for devpulse-server

```bash
cd devpulse-workbench
npm run build:server

cd ..
bash build.sh cli
bash run.sh server start   # http://127.0.0.1:18080/
```

`build:server` does two things:

1. builds the static site into `out/` with `output: "export"`;
2. copies `index.html`, `404.html`, `_next/`, icons, and other Next export files into `devpulse-server/src/main/resources/static/`.

The script replaces only Next-generated files; the old static pages are gone. In deployment no Node.js process or Next.js proxy is needed: the page and devpulse-server share an origin and call `/api` directly.

### Included

- Three-pane workbench: live workspaces, AI sessions, workflows, run and task detail
- Graph, timeline, and task-table run views
- Task details, logs, and result previews (text, JSON, and future artifacts)
- Task-detail pane that can be dragged, expanded, collapsed, and remembers its width
- Collapsible icon sidebar and left/right drawers on narrow screens
- Shared selection between runs, tasks, and results
- Session creation/switching, live OpenCode messages, context chip, and reference-to-chat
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
    workbench.ts        API types, run/task adapters, and result entries
  lib/
    devpulse.ts         same-origin API client
public/
  devpulse-logo.svg     logo
```

### Next steps

1. Add workspace rename/archive, system information, and OpenCode permission approvals.
2. Add run-history filters, list virtualization, and more result-artifact previewers.
3. Improve graph zooming and live refresh for runs with many tasks.
