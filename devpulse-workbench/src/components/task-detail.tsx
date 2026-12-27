"use client";

import {
  Braces,
  Check,
  ChevronRight,
  ClipboardList,
  Download,
  FileText,
  Image as ImageIcon,
  Maximize2,
  MessageSquareQuote,
  Minimize2,
  Table2,
  X,
} from "lucide-react";
import Image from "next/image";
import useSWR from "swr";
import { taskStateLabel, runShortId, type TaskData, type TaskStatus } from "@/data/workbench";
import { encode, fetcher } from "@/lib/devpulse";

type TaskTab = "details" | "log" | "result";

type TaskDetailProps = {
  task: TaskData | undefined;
  runId: string | null;
  workflowName: string;
  tab: TaskTab;
  onTabChange: (tab: TaskTab) => void;
  selectedResultId: string | undefined;
  onSelectResult: (id: string) => void;
  expanded: boolean;
  onExpand: () => void;
  onClose: () => void;
  onReferenceToChat: () => void;
  onDownload: () => void;
  onExpandPreview: () => void;
};

const statusText: Record<TaskStatus, string> = {
  success: "成功",
  failed: "失败",
  skipped: "已跳过",
  running: "运行中",
  pending: "等待中",
};

function TaskBadge({ status }: { status: TaskStatus }) {
  const failed = status === "failed";
  return (
    <span
      className={`inline-flex h-[26px] flex-none items-center gap-1.5 whitespace-nowrap rounded-full border px-2.5 text-[12px] font-medium ${
        failed
          ? "border-[#fbe0dd] bg-[#fff2f0] text-[#d92d20]"
          : status === "success"
            ? "border-[#c9eadc] bg-[#f0fbf5] text-[#067647]"
            : "border-line bg-[#f8f9fb] text-muted"
      }`}
    >
      {failed ? (
        <span className="grid h-3.5 w-3.5 place-items-center rounded-full bg-red text-white">
          <X size={9} strokeWidth={3} aria-hidden />
        </span>
      ) : status === "success" ? (
        <span className="grid h-3.5 w-3.5 place-items-center rounded-full bg-green text-white">
          <Check size={9} strokeWidth={3} aria-hidden />
        </span>
      ) : null}
      {statusText[status]}
    </span>
  );
}

function ResultIcon({ kind }: { kind: string }) {
  const styles: Record<string, string> = {
    screenshot: "bg-[#eaf1ff] text-[#4f6fe8]",
    json: "bg-[#eaf8f1] text-[#079455]",
    table: "bg-[#eaf8f1] text-[#079455]",
    text: "bg-[#f2f4f8] text-[#667085]",
  };
  return (
    <span
      className={`grid h-[34px] w-[34px] flex-none place-items-center rounded-[8px] ${
        styles[kind] ?? styles.text
      }`}
    >
      {kind === "screenshot" ? (
        <ImageIcon size={18} />
      ) : kind === "json" ? (
        <Braces size={18} />
      ) : kind === "table" ? (
        <Table2 size={18} />
      ) : (
        <FileText size={18} />
      )}
    </span>
  );
}

function Preview({ task, resultId }: { task: TaskData; resultId: string | undefined }) {
  const result = task.results.find((item) => item.id === resultId) ?? task.results[0];
  if (!result) {
    return (
      <div className="grid h-[260px] place-items-center text-[11.5px] text-faint">
        这个任务没有可预览的结果。
      </div>
    );
  }

  return (
    <div className="relative h-[260px] overflow-auto">
      {result.kind === "screenshot" && result.source ? (
        <Image
          src={result.source}
          alt={result.title}
          fill
          sizes="(max-width: 1100px) 90vw, 380px"
          className="object-contain p-2"
        />
      ) : result.kind === "json" || result.kind === "text" ? (
        <pre className="m-0 min-h-full whitespace-pre-wrap break-words p-3.5 font-mono text-[11.5px] leading-[1.65] text-[#344054]">
          {result.code ?? "No output captured."}
        </pre>
      ) : result.kind === "table" ? (
        <div className="overflow-auto p-3">
          <table className="w-full border-collapse text-[12px]">
            <thead>
              <tr>
                {(result.columns ?? []).map((column) => (
                  <th key={column} className="border-b border-line px-2 py-1.5 text-left text-[10px] font-medium text-faint">
                    {column}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {(result.rows ?? []).map((row, rowIndex) => (
                <tr key={rowIndex}>
                  {row.map((cell, cellIndex) => (
                    <td key={cellIndex} className="border-b border-line-soft px-2 py-1.5 text-muted">
                      {cell}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
    </div>
  );
}

function detailsFor(task: TaskData) {
  const rows: [string, string][] = [
    ["任务", task.name],
    ["动作", task.action],
    ["状态", taskStateLabel(task.status.toUpperCase())],
    ["时间", task.timeRange],
    ["用时", task.duration],
    ["尝试次数", String(task.attempts)],
    ["退出码", task.exitCode == null ? "—" : String(task.exitCode)],
    ["依赖", task.needs.length ? task.needs.join(", ") : "—"],
  ];
  if (task.skipReason) rows.push(["跳过原因", task.skipReason]);
  if (task.error) rows.push(["错误", task.error]);
  return rows;
}

export function TaskDetail({
  task,
  runId,
  workflowName,
  tab,
  onTabChange,
  selectedResultId,
  onSelectResult,
  expanded,
  onExpand,
  onClose,
  onReferenceToChat,
  onDownload,
  onExpandPreview,
}: TaskDetailProps) {
  const results = task?.results ?? [];
  const selectedResult = results.find((item) => item.id === selectedResultId) ?? results[0];
  const logKey =
    tab === "log" && runId && task
      ? `/api/runs/${encode(runId)}/logs/${encode(task.name)}`
      : null;
  const { data: log, error: logError, isLoading: logLoading } = useSWR<{ text?: string; truncated?: boolean }>(
    logKey,
    fetcher,
  );

  return (
    <aside
      id="task-detail"
      className="wb-detail flex min-h-0 min-w-0 flex-col overflow-hidden bg-white"
      aria-label="任务详情"
    >
      <div className="flex h-[54px] flex-none items-center gap-1.5 border-b border-line px-4 text-[13.5px] font-medium text-[#4c586b]">
        <ClipboardList size={18} className="flex-none text-[#8490a2]" aria-hidden />
        <span className="flex-1">任务详情</span>
        <button
          type="button"
          aria-label={expanded ? "还原任务详情" : "展开任务详情"}
          title={expanded ? "还原任务详情" : "展开任务详情"}
          onClick={onExpand}
          className="wb-detail-expand grid h-6 w-6 flex-none place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink"
        >
          {expanded ? <Minimize2 size={13} /> : <Maximize2 size={13} />}
        </button>
        <button
          type="button"
          aria-label="关闭任务详情"
          title="关闭任务详情"
          onClick={onClose}
          className="grid h-6 w-6 flex-none place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink"
        >
          <X size={13} />
        </button>
      </div>

      {!task ? (
        <div className="flex flex-1 flex-col items-center justify-center gap-1.5 p-5 text-center text-[11.5px] leading-relaxed text-faint">
          <strong className="text-[13px] font-medium text-muted">选择一个任务</strong>
          点击拓扑图中的任务查看详情、日志和结果。
        </div>
      ) : (
        <>
          <div className="wb-scroll flex min-h-0 flex-1 flex-col overflow-auto px-4 pb-2 pt-4">
            <div className="flex flex-none flex-wrap items-center gap-1.5">
              <h2 className="m-0 text-[26px] font-semibold leading-[1.2] tracking-[-0.025em] text-[#1d2939] max-[520px]:text-[22px]">
                {task.name}
              </h2>
              <TaskBadge status={task.status} />
            </div>
            <p className="m-0 mt-1 flex-none text-[12px] text-faint">
              {workflowName} / #{runShortId(runId || "")} · {task.timeRange}
            </p>

            <div className="mt-[18px] grid flex-none grid-cols-3 gap-2.5">
              {[
                { label: "用时", value: task.duration, red: false },
                { label: "尝试次数", value: String(task.attempts), red: false },
                {
                  label: "退出码",
                  value: task.exitCode == null ? "—" : String(task.exitCode),
                  red: task.exitCode != null && task.exitCode !== 0,
                },
              ].map((metric) => (
                <div key={metric.label} className="border-l border-[#edf0f5] pl-2">
                  <span className="block text-[10.5px] text-faint">{metric.label}</span>
                  <b className={`mt-1 block text-[20px] font-semibold ${metric.red ? "text-red" : "text-ink"}`}>
                    {metric.value}
                  </b>
                </div>
              ))}
            </div>

            <div className="mt-[18px] flex flex-none gap-[18px] border-b border-line">
              {(
                [
                  ["details", "详情"],
                  ["log", "日志"],
                  ["result", `结果${results.length ? ` ${results.length}` : ""}`],
                ] as [TaskTab, string][]
              ).map(([value, label]) => (
                <button
                  key={value}
                  type="button"
                  role="tab"
                  aria-selected={tab === value}
                  onClick={() => onTabChange(value)}
                  className={`relative h-9 text-[13.5px] transition-colors ${
                    tab === value
                      ? "font-semibold text-primary-strong after:absolute after:right-0 after:bottom-[-1px] after:left-0 after:h-0.5 after:bg-primary after:content-['']"
                      : "text-[#98a2b3] hover:text-[#667085]"
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            {tab === "details" ? (
              <dl className="mt-2.5 grid grid-cols-1 text-[12px]">
                {detailsFor(task).map(([label, value]) => (
                  <div key={label} className="border-b border-line-soft py-2">
                    <dt className="text-[10.5px] text-faint">{label}</dt>
                    <dd className="m-0 mt-1 break-words text-[#344054]">{value}</dd>
                  </div>
                ))}
              </dl>
            ) : null}

            {tab === "log" ? (
              <pre className="mt-3 max-h-[55vh] min-h-[240px] overflow-auto whitespace-pre-wrap break-words rounded-[7px] bg-[#0f172a] p-3.5 font-mono text-[10.5px] leading-[1.65] text-[#dbe5f3]">
                {logLoading
                  ? "加载中…"
                  : logError
                    ? `无法加载日志：${logError instanceof Error ? logError.message : String(logError)}`
                    : log?.text || "No output yet."}
                {log?.truncated ? "\n\n仅显示最近 64 KiB 的日志。" : ""}
              </pre>
            ) : null}

            {tab === "result" ? (
              <>
                <div className="mt-3.5 flex flex-none flex-col gap-1.5">
                  {results.length === 0 ? (
                    <p className="m-0 py-2 text-[11px] text-faint">这个任务没有可预览的结果。</p>
                  ) : (
                    results.map((result) => {
                      const selected = result.id === selectedResult?.id;
                      return (
                        <button
                          key={result.id}
                          type="button"
                          onClick={() => onSelectResult(result.id)}
                          className={`flex w-full items-center gap-2.5 rounded-[8px] border px-2.5 text-left transition-colors ${
                            selected
                              ? "min-h-[68px] border-primary-line bg-[#f5f6ff]"
                              : "min-h-[56px] border-transparent hover:bg-[#f8f9fc]"
                          }`}
                        >
                          <ResultIcon kind={result.kind} />
                          <span className="min-w-0 flex-1">
                            <strong
                              className={`block truncate font-mono text-[14.5px] font-semibold leading-5 ${
                                selected ? "text-primary-strong" : "text-[#344054]"
                              }`}
                            >
                              {result.title}
                            </strong>
                            <span className="mt-0.5 block truncate text-[12.5px] leading-[17px] text-faint">
                              {result.subtitle}
                            </span>
                          </span>
                          <span className={`flex-none ${selected ? "text-primary" : "text-faint"}`}>
                            {selected ? <Check size={14} /> : <ChevronRight size={13} />}
                          </span>
                        </button>
                      );
                    })
                  )}
                </div>

                {results.length > 0 ? (
                  <div className="mt-3.5 flex-none">
                    <div className="flex items-center justify-between">
                      <h3 className="m-0 text-[11.5px] font-medium text-muted">
                        {selectedResult?.kind === "screenshot"
                          ? "截图预览"
                          : selectedResult?.kind === "json"
                            ? "响应预览"
                            : selectedResult?.kind === "table"
                              ? "查询预览"
                              : "结果预览"}
                      </h3>
                      <button
                        type="button"
                        onClick={onExpandPreview}
                        className="text-[12px] text-primary transition-colors hover:text-primary-strong"
                      >
                        放大
                      </button>
                    </div>
                    <div className="mt-2 overflow-hidden rounded-[8px] border border-line bg-white">
                      <Preview task={task} resultId={selectedResult?.id} />
                    </div>
                  </div>
                ) : null}
              </>
            ) : null}
          </div>

          <div className="flex flex-none gap-[7px] border-t border-line bg-white px-4 pb-3 pt-2">
            <button
              type="button"
              onClick={onReferenceToChat}
              className="inline-flex h-9 flex-1 items-center justify-center gap-1.5 rounded-[7px] border border-[#dedfff] bg-primary-soft px-3 text-[13px] font-medium text-primary-strong transition-colors hover:bg-[#e6e9ff]"
            >
              <MessageSquareQuote size={14} />
              引用到对话
            </button>
            <button
              type="button"
              onClick={onDownload}
              className="inline-flex h-9 flex-none items-center justify-center gap-1.5 rounded-[7px] border border-[#dfe3ea] bg-white px-3 text-[13px] font-medium text-[#4c586b] transition-colors hover:border-[#c8cedb] hover:text-ink"
            >
              <Download size={14} />
              下载
            </button>
          </div>
        </>
      )}
    </aside>
  );
}

export type { TaskTab };
