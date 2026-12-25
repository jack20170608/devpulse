export type TaskStatus = "success" | "failed" | "skipped" | "running";

export type ResultKind = "screenshot" | "json" | "table" | "text";

export interface ResultItem {
  id: string;
  title: string;
  subtitle: string;
  kind: ResultKind;
  source?: string;
  code?: string;
  columns?: string[];
  rows?: (string | number)[][];
}

export interface TaskData {
  id: string;
  name: string;
  action: string;
  meta: string;
  status: TaskStatus;
  x: number;
  y: number;
  needs: string[];
  duration: string;
  timeRange: string;
  attempts: number;
  exitCode: number | null;
  results: ResultItem[];
  log: string;
}

export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  content: string;
  chips?: string[];
}

export interface Session {
  id: string;
  name: string;
  time: string;
  messages: ChatMessage[];
}

export interface WorkflowRun {
  id: string;
  state: "success" | "failed";
  time: string;
}

export interface Workflow {
  id: string;
  runs: WorkflowRun[];
  total: number;
}

export interface WorkspaceNode {
  name: string;
  active?: boolean;
}

export interface WorkspaceGroup {
  name: string;
  expanded: boolean;
  children: WorkspaceNode[];
}

export const WORKSPACE = {
  name: "commerce",
  selected: "storefront",
  children: [
    { name: "storefront", active: true },
    { name: "orders-api" },
  ] as WorkspaceNode[],
  other: ["data-lab"] as string[],
};

export const SESSIONS: Session[] = [
  {
    id: "checkout-failure",
    name: "结账测试失败排查",
    time: "2m",
    messages: [
      {
        id: "m1",
        role: "user",
        content: "这次发布为什么失败？帮我看下截图。",
      },
      {
        id: "m2",
        role: "assistant",
        content:
          "checkout-ui 等待「确认支付」按钮可用，30 秒后超时，导致 publish 被阻断。\n截图显示「库存不足」，接口也返回了 409。建议先核对测试商品的可售库存。",
        chips: ["日志 L42", "checkout.png", "response.json"],
      },
    ],
  },
  {
    id: "inventory-slow-query",
    name: "分析库存慢查询",
    time: "昨天",
    messages: [
      {
        id: "m3",
        role: "user",
        content: "库存查询最近为什么变慢了？",
      },
      {
        id: "m4",
        role: "assistant",
        content:
          "先看 inventory 表的可用库存索引和最近一次查询计划。这个会话是演示数据，接入 devpulse 服务端后会读取真实运行与日志。",
      },
    ],
  },
  {
    id: "release-checklist",
    name: "发布前检查清单",
    time: "周五",
    messages: [
      {
        id: "m5",
        role: "user",
        content: "发布前需要确认哪些检查？",
      },
      {
        id: "m6",
        role: "assistant",
        content:
          "建议至少确认单元测试、接口测试、结账冒烟和库存服务健康。当前页面展示一次失败的 release 运行，方便对照检查项。",
      },
    ],
  },
];

export const WORKFLOWS: Workflow[] = [
  {
    id: "release",
    total: 128,
    runs: [
      { id: "#128", state: "failed", time: "今天 14:32" },
      { id: "#127", state: "success", time: "今天 11:07" },
      { id: "#126", state: "success", time: "昨天 18:45" },
    ],
  },
  {
    id: "nightly-check",
    total: 42,
    runs: [],
  },
  {
    id: "sync-orders",
    total: 11,
    runs: [],
  },
];

export const RUN_HISTORY = [
  [12, true],
  [18, true],
  [22, true],
  [17, true],
  [26, true],
  [18, true],
  [29, false],
  [20, false],
  [30, true],
  [17, false],
  [26, false],
  [31, false],
  [29, false],
  [34, true],
  [26, false],
  [32, false],
] as const;

export const TASKS: TaskData[] = [
  {
    id: "checkout",
    name: "checkout",
    action: "Bash",
    meta: "Bash · 8 s",
    status: "success",
    x: 0,
    y: 118,
    needs: [],
    duration: "8 s",
    timeRange: "14:32:06 - 14:32:14",
    attempts: 1,
    exitCode: 0,
    log: "$ checkout --workspace /workspace/storefront\ncheckout ok\n",
    results: [
      {
        id: "checkout-stdout",
        title: "stdout",
        subtitle: "标准输出 · 1 行",
        kind: "text",
        code: "checkout ok",
      },
    ],
  },
  {
    id: "build",
    name: "build",
    action: "Bash",
    meta: "Bash · 30 s",
    status: "success",
    x: 190,
    y: 118,
    needs: ["checkout"],
    duration: "30 s",
    timeRange: "14:32:14 - 14:32:44",
    attempts: 1,
    exitCode: 0,
    log: "$ build storefront\nbuild complete\n",
    results: [
      {
        id: "build-stdout",
        title: "stdout",
        subtitle: "标准输出 · 1 行",
        kind: "text",
        code: "build complete",
      },
    ],
  },
  {
    id: "unit-test",
    name: "unit-test",
    action: "Bash",
    meta: "Bash · 21 s",
    status: "success",
    x: 380,
    y: 10,
    needs: ["build"],
    duration: "21 s",
    timeRange: "14:32:44 - 14:33:05",
    attempts: 1,
    exitCode: 0,
    log: "$ unit-test\n21 tests passed\n",
    results: [
      {
        id: "unit-stdout",
        title: "stdout",
        subtitle: "标准输出 · 1 行",
        kind: "text",
        code: "21 tests passed",
      },
    ],
  },
  {
    id: "checkout-ui",
    name: "checkout-ui",
    action: "Playwright",
    meta: "Playwright · 30 s",
    status: "failed",
    x: 380,
    y: 118,
    needs: ["build"],
    duration: "30 s",
    timeRange: "14:32:44 - 14:33:14",
    attempts: 1,
    exitCode: 1,
    log: `14:32:44  checkout-ui 开始
14:32:44  navigating to /checkout
14:32:45  waiting for [data-testid="pay-button"] to be enabled
14:33:14  TimeoutError: page.waitForSelector('[data-testid="pay-button"]:not([disabled])') exceeded 30000ms
14:33:14  screenshot saved: checkout.png
14:33:14  response: GET /api/inventory/sku_1024 → 409
14:33:14  checkout-ui 失败，退出码 1`,
    results: [
      {
        id: "checkout-png",
        title: "checkout.png",
        subtitle: "Playwright 截图 · 800 × 640",
        kind: "screenshot",
        source: "/previews/checkout.png",
      },
      {
        id: "response-json",
        title: "response.json",
        subtitle: "接口响应 · HTTP 409 · 1.2 KB",
        kind: "json",
        code: `{
  "error": "INSUFFICIENT_STOCK",
  "message": "Requested quantity exceeds available stock",
  "item": "sku_1024",
  "available": 0,
  "requested": 1,
  "status": 409
}`,
      },
      {
        id: "inventory",
        title: "inventory",
        subtitle: "数据库查询 · 3 行 × 4 列",
        kind: "table",
        columns: ["sku", "name", "stock", "reserved"],
        rows: [
          ["sku_1024", "Air 头戴式耳机", 0, 0],
          ["sku_1025", "石墨黑 · 标准版", 4, 2],
          ["sku_1026", "Air 头戴式耳机", 2, 2],
        ],
      },
    ],
  },
  {
    id: "api-test",
    name: "api-test",
    action: "HTTP",
    meta: "HTTP · 4 s",
    status: "success",
    x: 380,
    y: 226,
    needs: ["build"],
    duration: "4 s",
    timeRange: "14:32:44 - 14:32:48",
    attempts: 1,
    exitCode: 0,
    log: "GET /api/health → 200\n",
    results: [
      {
        id: "api-json",
        title: "response.json",
        subtitle: "接口响应 · HTTP 200 · 412 B",
        kind: "json",
        code: `{
  "status": "ok",
  "service": "inventory",
  "latencyMs": 42,
  "checkedAt": "2026-12-20T14:32:48+08:00"
}`,
      },
    ],
  },
  {
    id: "publish",
    name: "publish",
    action: "Bash",
    meta: "依赖阻断 · —",
    status: "skipped",
    x: 614,
    y: 118,
    needs: ["unit-test", "checkout-ui", "api-test"],
    duration: "—",
    timeRange: "—",
    attempts: 0,
    exitCode: null,
    log: "跳过：DEPENDENCY_FAILED（checkout-ui 失败）",
    results: [],
  },
];

export const RUN = {
  id: "#128",
  workflow: "release",
  title: "运行 #128",
  date: "12 月 20 日 14:32:06",
  duration: "1 分 08 秒",
  counts: [
    { label: "成功", value: 4, tone: "success" as const },
    { label: "失败", value: 1, tone: "failed" as const },
    { label: "阻断", value: 1, tone: "blocked" as const },
  ],
  workspace: "storefront",
  breadcrumb: ["commerce", "storefront", "release"],
};

export const WORKFLOW_YAML = `name: release
vars:
  app: storefront

tasks:
  - id: checkout
    action: bash
    shell: checkout --workspace "$DEVPULSE_WORKSPACE"

  - id: build
    needs: [checkout]
    action: bash
    shell: build storefront

  - id: unit-test
    needs: [build]
    action: bash
    shell: unit-test

  - id: checkout-ui
    needs: [build]
    action: playwright
    shell: playwright test checkout.spec.ts

  - id: api-test
    needs: [build]
    action: http
    shell: curl -fsS http://localhost:8080/api/health

  - id: publish
    needs: [unit-test, checkout-ui, api-test]
    action: bash
    shell: deploy storefront`;
