export type TaskStatus = "success" | "failed" | "skipped" | "running" | "pending";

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
  startedAt?: string;
  finishedAt?: string;
  error?: string;
  skipReason?: string;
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
  workspace?: string;
  messages: ChatMessage[];
}

export interface SessionView {
  id: string;
  title?: string;
  workspace?: string;
  createdAt?: string | number;
}

export interface OpencodeStatus {
  mode?: string;
  url?: string;
  lastError?: string;
}

export interface ApiTaskResult {
  outcome?: string;
  stdout?: string;
  stderr?: string;
  outputs?: Record<string, unknown>;
  results?: {
    item?: unknown;
    outcome?: string;
    attempts?: number;
    rc?: number;
    skipReason?: string;
    outputs?: Record<string, unknown>;
  }[];
  artifacts?: ApiArtifact[];
}

export interface ApiArtifact {
  kind?: string;
  name?: string;
  title?: string;
  filename?: string;
  subtitle?: string;
  description?: string;
  text?: string;
  data?: unknown;
  url?: string;
  columns?: string[];
  rows?: (string | number)[][];
}

export interface ApiTask {
  name: string;
  needs?: string[];
  state?: string;
  outcome?: string;
  action?: string;
  displayName?: string;
  attempts?: number;
  exitCode?: number | null;
  startedAt?: string;
  finishedAt?: string;
  skipReason?: string;
  error?: string;
  result?: ApiTaskResult;
}

export interface ApiRun {
  id: string;
  target?: string;
  workflowId?: string;
  workspace?: string;
  state?: string;
  startedAt?: string;
  finishedAt?: string;
  queuedAt?: string;
  workflowPath?: string;
}

export interface RunItem {
  run: ApiRun;
  workspace: string;
}

export interface RunSnapshot extends ApiRun {
  tasks: ApiTask[];
}

export interface WorkflowDefinition {
  id: string;
  source?: string;
  path?: string;
}

export interface Workflow {
  id: string;
  source?: string;
  path?: string;
  runs: ApiRun[];
}

export interface ApiEvent {
  seq: number;
  kind: string;
  data?: unknown;
}

export function workspaceName(path: string) {
  return path.split(/[\\/]/).filter(Boolean).at(-1) || path;
}

export function runShortId(id: string) {
  return id.length > 9 ? id.slice(-6) : id;
}

export function runState(run: ApiRun | RunSnapshot | null | undefined) {
  return String(run?.state || "PENDING").toUpperCase();
}

export function isRunFailure(run: ApiRun | RunSnapshot | null | undefined) {
  return ["FAILED", "CANCELLED", "INTERRUPTED"].includes(runState(run));
}

export function runTime(run: ApiRun | undefined) {
  const value = Date.parse(run?.startedAt || run?.queuedAt || "");
  return Number.isFinite(value) ? value : -Infinity;
}

export function startSeconds(start: string | undefined, end: string | undefined) {
  const from = Date.parse(start || "");
  const to = end ? Date.parse(end) : Date.now();
  if (!Number.isFinite(from)) return null;
  return Math.max(0, ((Number.isFinite(to) ? to : Date.now()) - from) / 1000);
}

export function taskSeconds(task: ApiTask | undefined) {
  if (!task || ["PENDING", "READY", "SKIPPED"].includes(String(task.state || "").toUpperCase())) {
    return null;
  }
  return startSeconds(task.startedAt, task.finishedAt);
}

export function formatSeconds(seconds: number | null) {
  if (seconds == null || !Number.isFinite(seconds)) return "—";
  if (seconds < 60) return `${Math.round(seconds)} 秒`;
  const minutes = Math.floor(seconds / 60);
  const rest = Math.round(seconds % 60);
  return rest ? `${minutes} 分 ${String(rest).padStart(2, "0")} 秒` : `${minutes} 分`;
}

export function shortSeconds(seconds: number | null) {
  if (seconds == null || !Number.isFinite(seconds)) return "—";
  if (seconds < 60) return `${Math.round(seconds)} s`;
  return `${Math.floor(seconds / 60)}m ${String(Math.round(seconds % 60)).padStart(2, "0")}s`;
}

export function fullTime(value: string | undefined) {
  const date = new Date(value || "");
  if (!Number.isFinite(date.getTime())) return "尚未开始";
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日 ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

export function clockTime(value: string | undefined) {
  const date = new Date(value || "");
  if (!Number.isFinite(date.getTime())) return "—";
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

export function relativeTime(value: string | number | undefined) {
  if (value == null) return "";
  const stamp = typeof value === "number" ? value : Date.parse(value);
  if (!Number.isFinite(stamp)) return "";
  const seconds = Math.max(0, (Date.now() - stamp) / 1000);
  if (seconds < 45) return "刚刚";
  if (seconds < 3600) return `${Math.max(1, Math.round(seconds / 60))} 分钟前`;
  if (seconds < 86400) return `${Math.round(seconds / 3600)} 小时前`;
  if (seconds < 86400 * 7) return `${Math.round(seconds / 86400)} 天前`;
  const date = new Date(stamp);
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日`;
}

export function taskStatusFromState(state: string | undefined): TaskStatus {
  const value = String(state || "PENDING").toUpperCase();
  if (value === "SUCCESS") return "success";
  if (["FAILED", "CANCELLED", "INTERRUPTED"].includes(value)) return "failed";
  if (value === "SKIPPED") return "skipped";
  if (["RUNNING", "READY"].includes(value)) return "running";
  return "pending";
}

export function taskStateLabel(state: string | undefined) {
  return (
    {
      SUCCESS: "成功",
      FAILED: "失败",
      CANCELLED: "已取消",
      INTERRUPTED: "已中断",
      RUNNING: "运行中",
      PENDING: "等待中",
      READY: "就绪",
      SKIPPED: "已跳过",
    } as Record<string, string>
  )[String(state || "PENDING").toUpperCase()] || String(state || "PENDING");
}

function resultEntriesFor(task: ApiTask): ResultItem[] {
  const result = task.result || {};
  const entries: ResultItem[] = [];
  const add = (entry: Omit<ResultItem, "id">) => {
    entries.push({ id: `r${entries.length}`, ...entry });
  };
  for (const artifact of result.artifacts || []) {
    if (!artifact?.kind) continue;
    const rawKind = String(artifact.kind).toLowerCase();
    const kind: ResultKind =
      rawKind === "image" || rawKind === "screenshot"
        ? "screenshot"
        : rawKind === "json"
          ? "json"
          : rawKind === "table"
            ? "table"
            : "text";
    add({
      kind,
      title: artifact.name || artifact.title || artifact.filename || `artifact.${kind}`,
      subtitle: artifact.subtitle || artifact.description || "结果",
      source: artifact.url,
      code: artifact.text ?? (artifact.data != null ? JSON.stringify(artifact.data, null, 2) : ""),
      columns: artifact.columns,
      rows: artifact.rows,
    });
  }
  const outputs = result.outputs && Object.keys(result.outputs).length ? result.outputs : null;
  if (outputs) {
    add({
      kind: "json",
      title: "outputs.json",
      subtitle: `任务输出 · ${Object.keys(outputs).length} 项`,
      code: JSON.stringify(outputs, null, 2),
    });
  }
  if (result.stdout) {
    add({
      kind: "text",
      title: "stdout",
      subtitle: `标准输出 · ${String(result.stdout).split("\n").length} 行`,
      code: result.stdout,
    });
  }
  if (result.stderr) {
    add({
      kind: "text",
      title: "stderr",
      subtitle: `错误输出 · ${String(result.stderr).split("\n").length} 行`,
      code: result.stderr,
    });
  }
  if (Array.isArray(result.results) && result.results.length) {
    add({
      kind: "json",
      title: "loop-results.json",
      subtitle: `循环结果 · ${result.results.length} 项`,
      code: JSON.stringify(
        result.results.map((item) => ({
          item: item.item,
          outcome: item.outcome,
          attempts: item.attempts,
          rc: item.rc,
          skipReason: item.skipReason,
          outputs: item.outputs,
        })),
        null,
        2,
      ),
    });
  }
  if (!entries.length && task.error) {
    add({
      kind: "text",
      title: "error",
      subtitle: "任务错误",
      code: task.error,
    });
  }
  return entries;
}

function layoutTasks(tasks: Omit<TaskData, "x" | "y">[]) {
  const byName = new Map(tasks.map((task) => [task.name, task]));
  const depth = new Map<string, number>();
  const visiting = new Set<string>();
  const calc = (name: string): number => {
    const cached = depth.get(name);
    if (cached != null) return cached;
    if (visiting.has(name)) return 0;
    visiting.add(name);
    let value = 0;
    for (const dep of byName.get(name)?.needs || []) {
      if (byName.has(dep)) value = Math.max(value, calc(dep) + 1);
    }
    visiting.delete(name);
    depth.set(name, value);
    return value;
  };
  tasks.forEach((task) => calc(task.name));
  const columns = new Map<number, typeof tasks>();
  const ordered = [...tasks].sort(
    (a, b) => (depth.get(a.name) || 0) - (depth.get(b.name) || 0),
  );
  for (const task of ordered) {
    const column = depth.get(task.name) || 0;
    const list = columns.get(column) ?? [];
    list.push(task);
    columns.set(column, list);
  }
  const positions = new Map<string, { x: number; y: number }>();
  for (const [column, entries] of columns) {
    entries.forEach((task, row) => {
      positions.set(task.name, { x: column * 206, y: row * 104 });
    });
  }
  return positions;
}

export function adaptRunSnapshot(snapshot: RunSnapshot): TaskData[] {
  const mapped: Omit<TaskData, "x" | "y">[] = (snapshot.tasks || []).map((task) => {
    const seconds = taskSeconds(task);
    const action = task.action || "—";
    return {
      id: task.name,
      name: task.name,
      action,
      meta: `${action}${seconds == null ? "" : ` · ${shortSeconds(seconds)}`}`,
      status: taskStatusFromState(task.state),
      needs: task.needs || [],
      duration: seconds == null ? "—" : shortSeconds(seconds),
      timeRange: task.startedAt
        ? `${clockTime(task.startedAt)}${task.finishedAt ? ` - ${clockTime(task.finishedAt)}` : " - 运行中"}`
        : "尚未开始",
      attempts: task.attempts ?? 0,
      exitCode: task.exitCode ?? null,
      results: resultEntriesFor(task),
      startedAt: task.startedAt,
      finishedAt: task.finishedAt,
      error: task.error,
      skipReason: task.skipReason,
    };
  });
  const positions = layoutTasks(mapped);
  return mapped.map((task) => ({
    ...task,
    x: positions.get(task.name)?.x ?? 0,
    y: positions.get(task.name)?.y ?? 0,
  }));
}

function eventData(event: ApiEvent) {
  const raw = event?.data as { data?: unknown } | undefined;
  if (raw?.data && typeof raw.data === "object") return raw.data as Record<string, unknown>;
  if (event?.data && typeof event.data === "object") return event.data as Record<string, unknown>;
  return {};
}

export function chatMessagesFromEvents(events: ApiEvent[]): ChatMessage[] {
  const messages: { role: "user" | "assistant"; content: string; key?: string }[] = [];
  const byKey = new Map<string, { role: "assistant"; content: string }>();
  for (const event of [...events].sort((a, b) => (a.seq || 0) - (b.seq || 0))) {
    const data = eventData(event);
    if (event.kind === "chat.user") {
      const text = typeof data.text === "string" ? data.text : "";
      if (text) messages.push({ role: "user", content: text });
    } else if (
      event.kind === "session.text.delta" ||
      event.kind === "session.text.ended" ||
      event.kind === "session.text"
    ) {
      const key = String(data.assistantMessageID || data.messageID || data.id || "assistant");
      let message = byKey.get(key);
      if (!message) {
        message = { role: "assistant", content: "" };
        byKey.set(key, message);
        messages.push(message);
      }
      if (event.kind === "session.text.ended" && typeof data.text === "string") {
        message.content = data.text;
      } else if (typeof data.delta === "string") {
        message.content += data.delta;
      } else if (typeof data.text === "string") {
        message.content += data.text;
      }
    } else if (
      ["session.execution.failed", "session.execution.interrupted", "bridge.error", "chat.send.failed"].includes(
        event.kind,
      )
    ) {
      const error = (data.error as { message?: string } | undefined)?.message;
      messages.push({
        role: "assistant",
        content: error || (typeof data.message === "string" ? data.message : event.kind),
      });
    }
  }
  return messages
    .filter((message) => message.content)
    .map((message, index) => ({ ...message, id: `m-${index}-${message.role}` }));
}
