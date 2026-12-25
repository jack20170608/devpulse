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
import { RUN, RUN_HISTORY, TASKS, type TaskData, type TaskStatus } from "@/data/workbench";

type RunViewMode = "graph" | "timeline" | "tasks";

type RunViewProps = {
  selectedTaskId: string;
  onSelectTask: (id: string) => void;
};

const statusLabel: Record<TaskStatus, string> = {
  success: "成功",
  failed: "失败",
  skipped: "跳过",
  running: "运行中",
};

const timelineStart: Record<string, number> = {
  checkout: 0,
  build: 10,
  "unit-test": 40,
  "checkout-ui": 40,
  "api-test": 40,
  publish: 74,
};

const timelineTotal = 100;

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
  return (
    <span className="grid h-[18px] w-[18px] flex-none place-items-center rounded-full bg-[#aeb6c4] text-white">
      <Minus size={11} strokeWidth={2.6} aria-hidden />
    </span>
  );
}

function taskLabel(status: TaskStatus) {
  return statusLabel[status] ?? status;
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

function RunTabs({
  mode,
  onChange,
}: {
  mode: RunViewMode;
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
        {RUN.counts.map((count) => (
          <span key={count.label} className="inline-flex items-center gap-1 whitespace-nowrap">
            <span className="grid h-[13px] w-[13px] place-items-center rounded-full text-white" style={{ background: count.tone === "success" ? "#12b76a" : count.tone === "failed" ? "#f04438" : "#aeb6c4" }}>
              {count.tone === "success" ? <Check size={9} strokeWidth={3} aria-hidden /> : count.tone === "failed" ? <X size={9} strokeWidth={3} aria-hidden /> : <Minus size={9} strokeWidth={3} aria-hidden />}
            </span>
            {count.value} {count.label}
          </span>
        ))}
      </div>
    </div>
  );
}

function GraphBoard({
  selectedTaskId,
  onSelectTask,
}: {
  selectedTaskId: string;
  onSelectTask: (id: string) => void;
}) {
  const containerRef = useRef<HTMLDivElement>(null);
  const [zoom, setZoom] = useState(1);
  const byId = useMemo(() => new Map(TASKS.map((task) => [task.id, task])), []);
  const edges = useMemo(
    () =>
      TASKS.flatMap((task) =>
        task.needs.map((need) => ({ from: byId.get(need), to: task, key: `${need}-${task.id}` })),
      ).filter((edge): edge is { from: TaskData; to: TaskData; key: string } => Boolean(edge.from)),
    [byId],
  );

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const updateFit = () => {
      const width = container.clientWidth;
      if (!width) return;
      setZoom(Math.max(0.6, Math.min(1.15, (width - 40) / 770)));
    };
    updateFit();
    const observer = new ResizeObserver(updateFit);
    observer.observe(container);
    return () => observer.disconnect();
  }, []);

  return (
    <div ref={containerRef} className="relative min-h-0 flex-1 overflow-auto wb-dots">
      <div
        className="m-auto h-[360px] w-[770px]"
        style={{ "--wb-zoom": zoom } as CSSProperties}
      >
        <div className="wb-graph-board relative h-[360px] w-[770px]">
          <svg
            className="pointer-events-none absolute inset-0 h-full w-full overflow-visible"
            viewBox="0 0 770 360"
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
            {edges.map(({ from, to, key }) => {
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

          {TASKS.map((task) => {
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
                      task.status === "failed" ? "text-[#b42318]" : task.status === "skipped" ? "text-[#667085]" : "text-[#344054]"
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
              const width = containerRef.current?.clientWidth ?? 770;
              setZoom(Math.max(0.6, Math.min(1.15, (width - 40) / 770)));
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
  selectedTaskId,
  onSelectTask,
}: {
  selectedTaskId: string;
  onSelectTask: (id: string) => void;
}) {
  return (
    <div className="min-h-0 flex-1 overflow-auto px-3 pb-12 pt-4">
      <div className="grid grid-cols-[170px_minmax(260px,1fr)_64px] items-center gap-2.5 pb-2 text-[10px] uppercase tracking-[0.04em] text-faint">
        <span>任务</span>
        <span>执行时间</span>
        <span className="text-right">耗时</span>
      </div>
      {TASKS.map((task) => {
        const start = timelineStart[task.id] ?? 0;
        const seconds = Number.parseInt(task.duration, 10);
        const width = Number.isFinite(seconds) ? Math.max(4, (seconds / timelineTotal) * 100) : 0;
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
              <span
                className={`h-1.5 w-1.5 flex-none rounded-full ${
                  task.status === "failed" ? "bg-red" : task.status === "skipped" ? "bg-[#b3bdcc]" : "bg-green"
                }`}
              />
              <strong className="truncate font-medium">{task.name}</strong>
            </span>
            <span className="relative h-2 rounded-full bg-[#eef1f6]">
              {task.status !== "skipped" ? (
                <span
                  className={`absolute top-0 h-2 rounded-full ${
                    task.status === "failed" ? "bg-[#ed8f88]" : "bg-[#88cdb3]"
                  }`}
                  style={{ left: `${start}%`, width: `${width}%` }}
                />
              ) : (
                <span className="absolute inset-y-0 right-2 text-[9px] leading-none text-faint">等待</span>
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
  selectedTaskId,
  onSelectTask,
}: {
  selectedTaskId: string;
  onSelectTask: (id: string) => void;
}) {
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
          {TASKS.map((task) => (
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

export function RunView({ selectedTaskId, onSelectTask }: RunViewProps) {
  const [mode, setMode] = useState<RunViewMode>("graph");

  return (
    <>
      <div className="flex min-h-[84px] flex-none items-center justify-between gap-2.5 px-[18px] pb-1.5 pt-2.5 max-[520px]:min-h-0 max-[520px]:px-2.5">
        <div className="min-w-0">
          <h1 className="m-0 flex flex-wrap items-center gap-[7px] text-[27px] font-bold leading-[1.2] tracking-[-0.025em] max-[520px]:gap-1 max-[520px]:text-[21px]">
            运行 <span className="font-mono text-[21px] font-medium max-[520px]:text-[17px]">#128</span>
            <ChevronDown size={16} className="-ml-1 text-[#667085]" aria-hidden />
            <span className="inline-flex h-[26px] items-center gap-1.5 rounded-full border border-[#fbe0dd] bg-[#fff2f0] px-2.5 text-[12px] font-medium text-[#d92d20] max-[520px]:h-[23px] max-[520px]:px-2 max-[520px]:text-[10.5px]">
              <span className="grid h-3.5 w-3.5 place-items-center rounded-full bg-red text-white">
                <X size={9} strokeWidth={3} aria-hidden />
              </span>
              失败
            </span>
          </h1>
          <div className="mt-1.5 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[13.5px] text-[#8a94a4] max-[520px]:mt-1 max-[520px]:gap-x-2 max-[520px]:text-[11px]">
            <span>{RUN.date}</span>
            <span>·</span>
            <span className="inline-flex items-center gap-1.5 text-[#6b7687]">
              <Clock size={14} className="text-faint" aria-hidden />
              {RUN.duration}
            </span>
            <span>·</span>
            <span>6 个任务</span>
          </div>
        </div>

        <div className="flex flex-none items-end gap-2.5 max-[520px]:hidden">
          <div className="flex h-[38px] items-end gap-[3px]" aria-hidden>
            {RUN_HISTORY.map(([height, red], index) => (
              <i
                key={index}
                className={`w-[7px] rounded-[2px] ${red ? "bg-[#f1766d]" : "bg-[#70c8a0]"} ${
                  index === RUN_HISTORY.length - 1 ? "shadow-[0_0_0_1px_#8e9ae8]" : ""
                }`}
                style={{ height }}
              />
            ))}
          </div>
          <button
            type="button"
            className="inline-flex items-center gap-1 whitespace-nowrap text-[13px] text-[#778294] transition-colors hover:text-ink"
          >
            <History size={15} />
            运行历史
          </button>
        </div>
      </div>

      <RunTabs mode={mode} onChange={setMode} />

      {mode === "graph" ? <GraphBoard selectedTaskId={selectedTaskId} onSelectTask={onSelectTask} /> : null}
      {mode === "timeline" ? (
        <TimelineView selectedTaskId={selectedTaskId} onSelectTask={onSelectTask} />
      ) : null}
      {mode === "tasks" ? <TasksView selectedTaskId={selectedTaskId} onSelectTask={onSelectTask} /> : null}
    </>
  );
}

export type { RunViewMode };
