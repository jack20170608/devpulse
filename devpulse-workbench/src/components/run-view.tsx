"use client";

import {
  ChartNoAxesGantt,
  Check,
  ChevronDown,
  Clock,
  History,
  ListTree,
  Minus,
  Plus,
  Workflow,
  X,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState, type CSSProperties, type ReactNode } from "react";
import {
  fullTime,
  formatSeconds,
  isRunFailure,
  runShortId,
  runState,
  runTime,
  startSeconds,
  taskStateLabel,
  type ApiRun,
  type RunSnapshot,
  type TaskData,
  type TaskStatus,
} from "@/data/workbench";

type RunViewMode = "graph" | "timeline" | "tasks";

type RunViewProps = {
  run: ApiRun | RunSnapshot | null;
  tasks: TaskData[];
  history: ApiRun[];
  selectedTaskId: string | null;
  loading?: boolean;
  onSelectTask: (id: string) => void;
  onShowHistory?: () => void;
};

function StatusTick({ status }: { status: TaskStatus }) {
  if (status === "success") {
    return (
      <span className="grid h-[18px] w-[18px] flex-none place-items-center rounded-full bg-green text-white">
        <Check size={11} strokeWidth={2.6} aria-hidden />
      </span>
    );
  }
  if (status === "failed") {
    return (
      <span className="grid h-[18px] w-[18px] flex-none place-items-center rounded-full bg-red text-white">
        <X size={11} strokeWidth={2.6} aria-hidden />
      </span>
    );
  }
  if (status === "running") {
    return (
      <span className="grid h-[18px] w-[18px] flex-none place-items-center rounded-full bg-primary text-white">
        <Clock size={10} strokeWidth={2.4} aria-hidden />
      </span>
    );
  }
  return (
    <span className="grid h-[18px] w-[18px] flex-none place-items-center rounded-full bg-[#aeb6c4] text-white">
      <Minus size={11} strokeWidth={2.6} aria-hidden />
    </span>
  );
}

function taskLabel(status: TaskStatus) {
  return (
    {
      success: "成功",
      failed: "失败",
      skipped: "跳过",
      running: "运行中",
      pending: "等待中",
    } as Record<TaskStatus, string>
  )[status];
}

function nodeClass(task: TaskData, selected: boolean) {
  return [
    "absolute flex h-16 w-[156px] items-center gap-1.5 rounded-[8px] border bg-white px-3 text-left shadow-[0_1px_2px_rgba(16,24,40,0.03)] transition",
    task.status === "failed"
      ? "border-[#e5a5ac] bg-[#fff9f9]"
      : task.status === "skipped"
        ? "border-dashed border-[#cbd5e1] bg-[#f8fafc]"
        : "border-[#dfe3ea] hover:border-[#c8d0e5] hover:shadow-[0_2px_6px_rgba(16,24,40,0.07)]",
    selected
      ? task.status === "failed"
        ? "z-10 ring-2 ring-red ring-offset-2"
        : "z-10 ring-2 ring-primary ring-offset-2"
      : "z-0",
  ].join(" ");
}

type Count = { label: string; value: number; tone: "success" | "failed" | "blocked" | "running" };

function countsFor(tasks: TaskData[]): Count[] {
  const success = tasks.filter((task) => task.status === "success").length;
  const failed = tasks.filter((task) => task.status === "failed").length;
  const blocked = tasks.filter((task) => task.status === "skipped").length;
  const running = tasks.filter((task) => task.status === "running").length;
  return [
    { label: "成功", value: success, tone: "success" },
    { label: "失败", value: failed, tone: "failed" },
    running ? { label: "运行中", value: running, tone: "running" } : { label: "跳过", value: blocked, tone: "blocked" },
  ];
}

function RunTabs({
  mode,
  counts,
  onChange,
}: {
  mode: RunViewMode;
  counts: Count[];
  onChange: (mode: RunViewMode) => void;
}) {
  const tabs: { id: RunViewMode; label: string; icon: ReactNode }[] = [
    { id: "graph", label: "拓扑图", icon: <Workflow size={15} strokeWidth={1.7} /> },
    { id: "timeline", label: "时间线", icon: <ChartNoAxesGantt size={15} strokeWidth={1.8} /> },
    { id: "tasks", label: "任务列表", icon: <ListTree size={15} strokeWidth={1.7} /> },
  ];

  return (
    <div className="flex h-[42px] flex-none items-center gap-[22px] overflow-x-auto border-b border-line px-[18px] max-[520px]:gap-3 max-[520px]:px-2.5">
      {tabs.map((tab) => (
        <button
          key={tab.id}
          type="button"
          role="tab"
          aria-selected={mode === tab.id}
          onClick={() => onChange(tab.id)}
          className={`relative inline-flex h-[42px] flex-none items-center gap-[7px] text-[14.5px] leading-none transition-colors max-[520px]:gap-1 max-[520px]:text-[12px] ${
            mode === tab.id ? "font-semibold text-primary-strong" : "text-[#8a94a4] hover:text-[#4c586b]"
          }`}
        >
          {tab.icon}
          {tab.label}
          {mode === tab.id ? (
            <span className="absolute right-0 bottom-[-1px] left-0 h-0.5 rounded-sm bg-primary" />
          ) : null}
        </button>
      ))}
      <div className="ml-auto flex items-center gap-[11px] text-[12.5px] text-[#8d97a7] max-[520px]:hidden">
        {counts.map((count) => (
          <span key={count.label} className="inline-flex items-center gap-1 whitespace-nowrap">
            <span
              className="grid h-[13px] w-[13px] place-items-center rounded-full text-white"
              style={{
                background:
                  count.tone === "success"
                    ? "#12b76a"
                    : count.tone === "failed"
                      ? "#f04438"
                      : count.tone === "running"
                        ? "#4f5fe8"
                        : "#aeb6c4",
              }}
            >
              {count.tone === "success" ? (
                <Check size={9} strokeWidth={3} aria-hidden />
              ) : count.tone === "failed" ? (
                <X size={9} strokeWidth={3} aria-hidden />
              ) : count.tone === "running" ? (
                <Clock size={8} strokeWidth={3} aria-hidden />
              ) : (
                <Minus size={9} strokeWidth={3} aria-hidden />
              )}
            </span>
            {count.value} {count.label}
          </span>
        ))}
      </div>
    </div>
  );
}

function GraphBoard({
  tasks,
  selectedTaskId,
  onSelectTask,
}: {
  tasks: TaskData[];
  selectedTaskId: string | null;
  onSelectTask: (id: string) => void;
}) {
  const containerRef = useRef<HTMLDivElement>(null);
  const [zoom, setZoom] = useState(1);
  const layout = useMemo(() => {
    const width = Math.max(520, ...tasks.map((task) => task.x + 156 + 20), 520);
    const height = Math.max(210, ...tasks.map((task) => task.y + 64 + 20), 210);
    const byId = new Map(tasks.map((task) => [task.id, task]));
    const edges = tasks.flatMap((task) =>
      task.needs
        .map((need) => byId.get(need))
        .filter((from): from is TaskData => Boolean(from))
        .map((from) => ({ from, to: task, key: `${from.id}-${task.id}` })),
    );
    return { width, height, edges };
  }, [tasks]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const updateFit = () => {
      const width = container.clientWidth;
      const height = container.clientHeight;
      if (!width || !height) return;
      setZoom(
        Math.max(
          0.6,
          Math.min(1.15, (width - 40) / layout.width, (height - 70) / layout.height),
        ),
      );
    };
    updateFit();
    const observer = new ResizeObserver(updateFit);
    observer.observe(container);
    return () => observer.disconnect();
  }, [layout.width, layout.height]);

  if (!tasks.length) {
    return (
      <div className="grid min-h-0 flex-1 place-items-center px-4 text-[12px] text-faint">
        这个运行还没有任务。
      </div>
    );
  }

  return (
    <div ref={containerRef} className="relative min-h-0 flex-1 overflow-auto wb-dots">
      <div
        className="m-auto"
        style={{ width: layout.width, height: layout.height, "--wb-zoom": zoom } as CSSProperties}
      >
        <div
          className="wb-graph-board relative"
          style={{ width: layout.width, height: layout.height }}
        >
          <svg
            className="pointer-events-none absolute inset-0 h-full w-full overflow-visible"
            viewBox={`0 0 ${layout.width} ${layout.height}`}
            aria-hidden
          >
            <defs>
              <marker id="wb-arrow" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                <path d="M0 0 8 4 0 8" fill="#c8cfdb" />
              </marker>
              <marker id="wb-arrow-red" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                <path d="M0 0 8 4 0 8" fill="#f1a8a0" />
              </marker>
            </defs>
            {layout.edges.map(({ from, to, key }) => {
              const x1 = from.x + 156;
              const y1 = from.y + 32;
              const x2 = to.x;
              const y2 = to.y + 32;
              const mid = Math.max(x1 + 14, Math.min(x2 - 20, (x1 + x2) / 2));
              const blocked = to.status === "skipped" && from.status === "failed";
              return (
                <path
                  key={key}
                  d={y1 === y2 ? `M${x1} ${y1} H${x2}` : `M${x1} ${y1} H${mid} V${y2} H${x2}`}
                  fill="none"
                  stroke={blocked ? "#f1a8a0" : "#c8cfdb"}
                  strokeWidth="1.15"
                  strokeDasharray={blocked ? "4 3" : undefined}
                  markerEnd={blocked ? "url(#wb-arrow-red)" : "url(#wb-arrow)"}
                />
              );
            })}
          </svg>

          {tasks.map((task) => {
            const selected = task.id === selectedTaskId;
            return (
              <button
                key={task.id}
                type="button"
                onClick={() => onSelectTask(task.id)}
                aria-pressed={selected}
                className={nodeClass(task, selected)}
                style={{ left: task.x, top: task.y }}
                title={`${task.name} · ${task.action} · ${taskLabel(task.status)}`}
              >
                <StatusTick status={task.status} />
                <span className="min-w-0 flex-1">
                  <span
                    className={`block truncate font-mono text-[15.5px] font-semibold leading-[19px] ${
                      task.status === "failed"
                        ? "text-[#b42318]"
                        : task.status === "skipped"
                          ? "text-[#667085]"
                          : "text-[#344054]"
                    }`}
                  >
                    {task.name}
                  </span>
                  <span className="mt-1 block truncate text-[13px] leading-[15px] text-faint">
                    {task.meta}
                  </span>
                </span>
              </button>
            );
          })}
        </div>
      </div>

      <div className="pointer-events-none sticky bottom-0 left-0 z-20 flex h-0 justify-start">
        <div className="pointer-events-auto absolute bottom-3 left-5 inline-flex h-7 items-center gap-1 rounded-[7px] border border-line bg-white px-1 text-[10px] text-[#8791a1] shadow-[0_1px_2px_rgba(16,24,40,0.04)]">
          <button
            type="button"
            aria-label="缩小画布"
            onClick={() => setZoom((value) => Math.max(0.35, Number((value / 1.1).toFixed(2))))}
            className="grid h-5 w-5 place-items-center rounded hover:bg-slate-100"
          >
            <Minus size={11} />
          </button>
          <span className="w-8 text-center font-mono">{Math.round(zoom * 100)}%</span>
          <button
            type="button"
            aria-label="放大画布"
            onClick={() => setZoom((value) => Math.min(1.6, Number((value * 1.1).toFixed(2))))}
            className="grid h-5 w-5 place-items-center rounded hover:bg-slate-100"
          >
            <Plus size={11} />
          </button>
          <button
            type="button"
            aria-label="适应画布"
            onClick={() => {
              const node = containerRef.current;
              if (!node) return;
              setZoom(
                Math.max(
                  0.6,
                  Math.min(
                    1.15,
                    (node.clientWidth - 40) / layout.width,
                    (node.clientHeight - 70) / layout.height,
                  ),
                ),
              );
            }}
            className="grid h-5 w-5 place-items-center rounded text-[13px] hover:bg-slate-100"
          >
            ⤢
          </button>
        </div>
      </div>
    </div>
  );
}

function TimelineView({
  tasks,
  run,
  selectedTaskId,
  onSelectTask,
}: {
  tasks: TaskData[];
  run: ApiRun | RunSnapshot;
  selectedTaskId: string | null;
  onSelectTask: (id: string) => void;
}) {
  if (!tasks.length) {
    return (
      <div className="grid min-h-0 flex-1 place-items-center px-4 text-[12px] text-faint">
        这个运行还没有任务。
      </div>
    );
  }
  const starts = tasks
    .map((task) => Date.parse(task.startedAt || ""))
    .filter((value) => Number.isFinite(value));
  const base = Date.parse(run.startedAt || "") || (starts.length ? Math.min(...starts) : 0);
  const ends = tasks
    .map((task) => Date.parse(task.finishedAt || ""))
    .filter((value) => Number.isFinite(value));
  const end = run.finishedAt
    ? Date.parse(run.finishedAt)
    : ends.length
      ? Math.max(...ends)
      : base + 1000;
  const span = Math.max(1000, end - base);
  return (
    <div className="min-h-0 flex-1 overflow-auto px-3 pb-12 pt-4">
      <div className="grid grid-cols-[170px_minmax(260px,1fr)_64px] items-center gap-2.5 pb-2 text-[10px] uppercase tracking-[0.04em] text-faint">
        <span>任务</span>
        <span>执行时间</span>
        <span className="text-right">耗时</span>
      </div>
      {tasks.map((task) => {
        const start = Date.parse(task.startedAt || "");
        const finish = task.finishedAt ? Date.parse(task.finishedAt) : end;
        const left = Number.isFinite(start)
          ? Math.max(0, Math.min(100, ((start - base) / span) * 100))
          : 0;
        const right = Number.isFinite(start)
          ? Math.max(left + 0.6, Math.min(100, ((finish - base) / span) * 100))
          : 0;
        const selected = task.id === selectedTaskId;
        return (
          <button
            key={task.id}
            type="button"
            onClick={() => onSelectTask(task.id)}
            className={`grid h-[38px] w-full grid-cols-[170px_minmax(260px,1fr)_64px] items-center gap-2.5 border-t border-line-soft text-left text-[11.5px] text-muted transition-colors hover:bg-[#f6f7ff] ${
              selected ? "bg-[#f5f6ff] text-primary-strong" : ""
            }`}
          >
            <span className="flex min-w-0 items-center gap-2">
              <StatusTick status={task.status} />
              <strong className="truncate font-medium">{task.name}</strong>
            </span>
            <span className="relative h-2 rounded-full bg-[#eef1f6]">
              {Number.isFinite(start) ? (
                <span
                  className={`absolute top-0 h-2 rounded-full ${
                    task.status === "failed"
                      ? "bg-[#ed8f88]"
                      : task.status === "running"
                        ? "bg-primary"
                        : "bg-[#88cdb3]"
                  }`}
                  style={{ left: `${left}%`, width: `${Math.max(0.6, right - left)}%` }}
                />
              ) : (
                <span className="absolute inset-y-0 right-2 text-[9px] leading-none text-faint">
                  {task.status === "skipped" ? "跳过" : "等待"}
                </span>
              )}
            </span>
            <span className="text-right font-mono text-[9.5px] text-faint">{task.duration}</span>
          </button>
        );
      })}
    </div>
  );
}

function TasksView({
  tasks,
  selectedTaskId,
  onSelectTask,
}: {
  tasks: TaskData[];
  selectedTaskId: string | null;
  onSelectTask: (id: string) => void;
}) {
  if (!tasks.length) {
    return (
      <div className="grid min-h-0 flex-1 place-items-center px-4 text-[12px] text-faint">
        这个运行还没有任务。
      </div>
    );
  }
  return (
    <div className="min-h-0 flex-1 overflow-auto px-2 pb-10 pt-3">
      <table className="w-full border-collapse text-[11.5px]">
        <thead>
          <tr className="text-left text-[9.5px] uppercase tracking-[0.05em] text-faint">
            <th className="px-2 py-2">任务</th>
            <th className="px-2 py-2">状态</th>
            <th className="px-2 py-2">动作</th>
            <th className="px-2 py-2">尝试</th>
            <th className="px-2 py-2">耗时</th>
            <th className="px-2 py-2">退出码</th>
            <th className="px-2 py-2">依赖</th>
          </tr>
        </thead>
        <tbody>
          {tasks.map((task) => (
            <tr
              key={task.id}
              onClick={() => onSelectTask(task.id)}
              className={`cursor-pointer border-t border-line-soft transition-colors hover:bg-[#f6f7ff] ${
                task.id === selectedTaskId ? "bg-[#f5f6ff]" : ""
              }`}
            >
              <td className="px-2 py-2 font-mono text-[11px] text-ink">{task.name}</td>
              <td className="px-2 py-2">
                <span className="inline-flex items-center gap-1.5">
                  <StatusTick status={task.status} />
                  {taskLabel(task.status)}
                </span>
              </td>
              <td className="px-2 py-2">{task.action}</td>
              <td className="px-2 py-2">{task.attempts}</td>
              <td className="px-2 py-2">{task.duration}</td>
              <td className="px-2 py-2">{task.exitCode ?? "—"}</td>
              <td className="px-2 py-2 text-[9px] text-faint">
                {task.needs.length ? task.needs.join(", ") : "—"}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function RunView({
  run,
  tasks,
  history,
  selectedTaskId,
  loading = false,
  onSelectTask,
  onShowHistory,
}: RunViewProps) {
  const [mode, setMode] = useState<RunViewMode>("graph");
  const counts = useMemo(() => countsFor(tasks), [tasks]);
  const historyRuns = useMemo(
    () => [...history].sort((a, b) => runTime(a) - runTime(b)).slice(-16),
    [history],
  );
  const durations = historyRuns.map((item) => startSeconds(item.startedAt, item.finishedAt) || 0);
  const maxDuration = Math.max(1, ...durations);
  const state = runState(run);
  const failure = isRunFailure(run);
  const success = state === "SUCCESS";

  if (!run) {
    return (
      <div className="grid min-h-0 flex-1 place-items-center px-4 text-center text-[12px] leading-relaxed text-faint">
        <span>
          <strong className="block text-[13px] font-medium text-muted">还没有选中的运行</strong>
          从左侧选择一个工作流和运行，或者点击「运行工作流」。
        </span>
      </div>
    );
  }

  return (
    <>
      <div className="flex min-h-[84px] flex-none items-center justify-between gap-2.5 px-[18px] pb-1.5 pt-2.5 max-[520px]:min-h-0 max-[520px]:px-2.5">
        <div className="min-w-0">
          <h1 className="m-0 flex flex-wrap items-center gap-[7px] text-[27px] font-bold leading-[1.2] tracking-[-0.025em] max-[520px]:gap-1 max-[520px]:text-[21px]">
            运行 <span className="font-mono text-[21px] font-medium max-[520px]:text-[17px]">#{runShortId(run.id)}</span>
            <ChevronDown size={16} className="-ml-1 text-[#667085]" aria-hidden />
            <span
              className={`inline-flex h-[26px] items-center gap-1.5 rounded-full border px-2.5 text-[12px] font-medium max-[520px]:h-[23px] max-[520px]:px-2 max-[520px]:text-[10.5px] ${
                failure
                  ? "border-[#fbe0dd] bg-[#fff2f0] text-[#d92d20]"
                  : success
                    ? "border-[#c9eadc] bg-[#f0fbf5] text-[#067647]"
                    : "border-[#dfe3ff] bg-[#f1f3ff] text-primary-strong"
              }`}
            >
              {failure ? (
                <span className="grid h-3.5 w-3.5 place-items-center rounded-full bg-red text-white">
                  <X size={9} strokeWidth={3} aria-hidden />
                </span>
              ) : success ? (
                <span className="grid h-3.5 w-3.5 place-items-center rounded-full bg-green text-white">
                  <Check size={9} strokeWidth={3} aria-hidden />
                </span>
              ) : (
                <Clock size={10} aria-hidden />
              )}
              {taskStateLabel(state)}
            </span>
          </h1>
          <div className="mt-1.5 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[13.5px] text-[#8a94a4] max-[520px]:mt-1 max-[520px]:gap-x-2 max-[520px]:text-[11px]">
            <span>{fullTime(run.startedAt || run.queuedAt)}</span>
            {run.finishedAt && run.startedAt ? (
              <>
                <span>·</span>
                <span className="inline-flex items-center gap-1.5 text-[#6b7687]">
                  <Clock size={14} className="text-faint" aria-hidden />
                  {formatSeconds(startSeconds(run.startedAt, run.finishedAt))}
                </span>
              </>
            ) : null}
            <span>·</span>
            <span>{tasks.length} 个任务</span>
          </div>
        </div>

        <div className="flex flex-none items-end gap-2.5 max-[520px]:hidden">
          <div className="flex h-[38px] items-end gap-[3px]" aria-hidden>
            {historyRuns.map((item, index) => {
              const height = Math.round(
                14 + (Math.min(maxDuration, durations[index] || 1) / maxDuration) * 22,
              );
              return (
                <i
                  key={item.id}
                  title={`#${runShortId(item.id)} · ${taskStateLabel(runState(item))}`}
                  className={`w-[7px] rounded-[2px] ${isRunFailure(item) ? "bg-[#f1766d]" : "bg-[#70c8a0]"} ${
                    item.id === run.id ? "shadow-[0_0_0_1px_#8e9ae8]" : ""
                  }`}
                  style={{ height }}
                />
              );
            })}
          </div>
          <button
            type="button"
            onClick={onShowHistory}
            className="inline-flex items-center gap-1 whitespace-nowrap text-[13px] text-[#778294] transition-colors hover:text-ink"
          >
            <History size={15} />
            运行历史
          </button>
        </div>
      </div>

      {loading && !tasks.length ? (
        <div className="grid min-h-0 flex-1 place-items-center text-[12px] text-faint">正在加载运行…</div>
      ) : (
        <>
          <RunTabs mode={mode} counts={counts} onChange={setMode} />
          {mode === "graph" ? (
            <GraphBoard
              tasks={tasks}
              selectedTaskId={selectedTaskId}
              onSelectTask={onSelectTask}
            />
          ) : null}
          {mode === "timeline" ? (
            <TimelineView
              tasks={tasks}
              run={run}
              selectedTaskId={selectedTaskId}
              onSelectTask={onSelectTask}
            />
          ) : null}
          {mode === "tasks" ? (
            <TasksView tasks={tasks} selectedTaskId={selectedTaskId} onSelectTask={onSelectTask} />
          ) : null}
        </>
      )}
    </>
  );
}

export type { RunViewMode };
