"use client";

import {
  ChevronRight,
  Folder,
  PanelLeft,
  PanelRight,
  Play,
  Workflow,
  X,
} from "lucide-react";
import Image from "next/image";
import {
  Fragment,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type KeyboardEvent as ReactKeyboardEvent,
  type PointerEvent as ReactPointerEvent,
} from "react";
import { ChatDock } from "@/components/chat-dock";
import { RunView } from "@/components/run-view";
import { Sidebar } from "@/components/sidebar";
import { TaskDetail, type TaskTab } from "@/components/task-detail";
import {
  RUN,
  SESSIONS,
  TASKS,
  WORKFLOW_YAML,
  WORKFLOWS,
  type ChatMessage,
  type Session,
} from "@/data/workbench";

const PREFERENCES_KEY = "devpulse-workbench.preferences";

function getDetailMax(sidebarCollapsed: boolean) {
  if (typeof window === "undefined") return 760;
  const sidebar =
    window.innerWidth < 1280 ? (sidebarCollapsed ? 64 : 220) : sidebarCollapsed ? 64 : 252;
  return Math.min(760, Math.max(300, window.innerWidth - sidebar - 360));
}

function clampDetailWidth(value: number, sidebarCollapsed: boolean) {
  return Math.max(300, Math.min(getDetailMax(sidebarCollapsed), value));
}

function nextMessageId() {
  return `m-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
}

export function Workbench() {
  const [sessions, setSessions] = useState<Session[]>(() => SESSIONS.map((session) => ({ ...session, messages: [...session.messages] })));
  const [activeSessionId, setActiveSessionId] = useState(SESSIONS[0]?.id ?? "");
  const [selectedTaskId, setSelectedTaskId] = useState("checkout-ui");
  const [taskTab, setTaskTab] = useState<TaskTab>("result");
  const [selectedResultId, setSelectedResultId] = useState<string | undefined>("checkout-png");
  const [query, setQuery] = useState("");
  const [chatInput, setChatInput] = useState("");
  const [sending, setSending] = useState(false);
  const [showContext, setShowContext] = useState(true);
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [navOpen, setNavOpen] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detailCollapsed, setDetailCollapsed] = useState(false);
  const [detailExpanded, setDetailExpanded] = useState(false);
  const [detailWidth, setDetailWidth] = useState<number | null>(null);
  const [detailRestore, setDetailRestore] = useState<number | null>(null);
  const [dragging, setDragging] = useState(false);
  const [showDefinition, setShowDefinition] = useState(false);
  const [previewExpanded, setPreviewExpanded] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const dragRef = useRef<{ startX: number; startWidth: number } | null>(null);
  const toastTimer = useRef<number | null>(null);
  const replyTimers = useRef<number[]>([]);

  const selectedTask = useMemo(
    () => TASKS.find((task) => task.id === selectedTaskId),
    [selectedTaskId],
  );
  const selectedResult = selectedTask?.results.find((result) => result.id === selectedResultId) ?? selectedTask?.results[0];
  const activeSession = sessions.find((session) => session.id === activeSessionId);

  const showToast = useCallback((message: string) => {
    setToast(message);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 3400);
  }, []);

  // Persisted preview preferences. Read after mount to keep server/client markup aligned.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      try {
        const raw = localStorage.getItem(PREFERENCES_KEY);
        if (!raw) return;
        const stored = JSON.parse(raw) as { detailWidth?: unknown; sidebarCollapsed?: unknown };
        if (typeof stored.detailWidth === "number" && Number.isFinite(stored.detailWidth)) {
          setDetailWidth(clampDetailWidth(stored.detailWidth, false));
        }
        if (typeof stored.sidebarCollapsed === "boolean") setSidebarCollapsed(stored.sidebarCollapsed);
      } catch {
        // malformed preferences are ignored
      }
    }, 0);
    return () => window.clearTimeout(timer);
  }, []);

  useEffect(() => {
    try {
      localStorage.setItem(PREFERENCES_KEY, JSON.stringify({ detailWidth, sidebarCollapsed }));
    } catch {
      // localStorage may be unavailable
    }
  }, [detailWidth, sidebarCollapsed]);

  useEffect(() => {
    const onResize = () => {
      if (window.innerWidth <= 1100) {
        setNavOpen(false);
        setDetailOpen(false);
        setDetailCollapsed(false);
        setSidebarCollapsed(false);
        return;
      }
      setDetailWidth((current) =>
        current == null ? current : clampDetailWidth(current, sidebarCollapsed),
      );
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, [sidebarCollapsed]);

  useEffect(() => {
    document.body.classList.toggle("wb-resizing", dragging);
    return () => document.body.classList.remove("wb-resizing");
  }, [dragging]);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      if (previewExpanded) setPreviewExpanded(false);
      else if (showDefinition) setShowDefinition(false);
      else if (navOpen || detailOpen) {
        setNavOpen(false);
        setDetailOpen(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [previewExpanded, showDefinition, navOpen, detailOpen]);

  useEffect(() => {
    const timers = replyTimers;
    const toast = toastTimer;
    return () => {
      if (toast.current) window.clearTimeout(toast.current);
      for (const timer of timers.current) window.clearTimeout(timer);
    };
  }, []);

  const selectTask = (id: string) => {
    const task = TASKS.find((item) => item.id === id);
    if (!task) return;
    setSelectedTaskId(id);
    setTaskTab(task.results.length ? "result" : "details");
    setSelectedResultId(task.results[0]?.id);
    setShowContext(true);
    if (window.innerWidth <= 1100) {
      setDetailOpen(true);
      setNavOpen(false);
    } else {
      setDetailCollapsed(false);
    }
  };

  const closeDetail = () => {
    if (window.innerWidth <= 1100) setDetailOpen(false);
    else setDetailCollapsed(true);
  };

  const toggleDetail = () => {
    if (window.innerWidth <= 1100) {
      setDetailOpen((open) => !open);
      setNavOpen(false);
    } else {
      setDetailCollapsed((collapsed) => !collapsed);
    }
  };

  const toggleSidebar = () => {
    if (window.innerWidth <= 1100) setNavOpen(false);
    else setSidebarCollapsed((collapsed) => !collapsed);
  };

  const selectSession = (id: string) => {
    setActiveSessionId(id);
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const newSession = () => {
    const id = `session-${Date.now()}`;
    setSessions((current) => [
      { id, name: "新会话", time: "刚刚", messages: [] },
      ...current,
    ]);
    setActiveSessionId(id);
    setChatInput("");
    setShowContext(true);
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const sendMessage = () => {
    const text = chatInput.trim();
    if (!text || sending || !activeSessionId) return;
    const targetSession = activeSessionId;
    setSessions((current) =>
      current.map((session) =>
        session.id === targetSession
          ? {
              ...session,
              messages: [
                ...session.messages,
                { id: nextMessageId(), role: "user", content: text },
              ],
            }
          : session,
      ),
    );
    setChatInput("");
    setSending(true);
    const timer = window.setTimeout(() => {
      const reply: ChatMessage = {
        id: nextMessageId(),
        role: "assistant",
        content:
          "前端演示模式：消息已收到。接入 devpulse 服务端后，这里会返回 OpenCode 会话的真实回复。",
      };
      setSessions((current) =>
        current.map((session) =>
          session.id === targetSession
            ? { ...session, messages: [...session.messages, reply] }
            : session,
        ),
      );
      setSending(false);
    }, 650);
    replyTimers.current.push(timer);
  };

  const referenceToChat = () => {
    if (!selectedTask) return;
    setChatInput(`关于 ${RUN.workflow} / ${RUN.id} 的 ${selectedTask.name}：`);
    setShowContext(true);
    textareaRef.current?.focus();
  };

  const addContext = () => {
    if (!selectedTask) return;
    const prefix = `@${selectedTask.name} `;
    setChatInput((value) => (value.startsWith(prefix) ? value : `${prefix}${value}`));
    setShowContext(true);
    textareaRef.current?.focus();
  };

  const downloadResult = () => {
    if (!selectedResult) return;
    if (selectedResult.source) {
      const link = document.createElement("a");
      link.href = selectedResult.source;
      link.download = selectedResult.title;
      link.click();
    } else {
      const content = selectedResult.code ?? "";
      const blob = new Blob([content], { type: "text/plain;charset=utf-8" });
      const link = document.createElement("a");
      link.href = URL.createObjectURL(blob);
      link.download = selectedResult.title;
      link.click();
      URL.revokeObjectURL(link.href);
    }
    showToast(`已开始下载 ${selectedResult.title}`);
  };

  const expandDetail = () => {
    if (window.innerWidth <= 1100 || detailCollapsed) return;
    if (detailExpanded) {
      setDetailWidth(detailRestore);
      setDetailRestore(null);
      setDetailExpanded(false);
      return;
    }
    const current = document.getElementById("task-detail")?.getBoundingClientRect().width ?? 380;
    setDetailRestore(detailWidth ?? (Number.isFinite(current) ? current : 380));
    setDetailWidth(getDetailMax(sidebarCollapsed));
    setDetailExpanded(true);
  };

  const startResize = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (window.innerWidth <= 1100 || detailCollapsed) return;
    event.preventDefault();
    const aside = document.getElementById("task-detail");
    if (!aside) return;
    dragRef.current = {
      startX: event.clientX,
      startWidth: aside.getBoundingClientRect().width,
    };
    event.currentTarget.setPointerCapture(event.pointerId);
    setDragging(true);
    setDetailExpanded(false);
    setDetailRestore(null);
  };

  const resizeMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    const drag = dragRef.current;
    if (!drag) return;
    setDetailWidth(
      clampDetailWidth(drag.startWidth - (event.clientX - drag.startX), sidebarCollapsed),
    );
  };

  const endResize = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (!dragRef.current) return;
    dragRef.current = null;
    setDragging(false);
    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
  };

  const resizeKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>) => {
    if (window.innerWidth <= 1100 || detailCollapsed) return;
    const current = document.getElementById("task-detail")?.getBoundingClientRect().width ?? 380;
    let next: number | null = null;
    if (event.key === "ArrowLeft") next = current + 20;
    else if (event.key === "ArrowRight") next = current - 20;
    else if (event.key === "Home") next = 300;
    else if (event.key === "End") next = getDetailMax(sidebarCollapsed);
    if (next == null) return;
    event.preventDefault();
    setDetailWidth(clampDetailWidth(next, sidebarCollapsed));
    setDetailExpanded(false);
    setDetailRestore(null);
  };

  const detailToggleLabel = detailCollapsed ? "打开任务详情" : "任务详情";
  const appStyle =
    detailWidth == null
      ? undefined
      : ({ "--detail-w": `${Math.round(detailWidth)}px` } as CSSProperties);

  return (
    <>
      <div
        className="wb-app"
        style={appStyle}
        data-sidebar-collapsed={sidebarCollapsed}
        data-detail-collapsed={detailCollapsed}
        data-nav-open={navOpen}
        data-detail-open={detailOpen}
      >
        <Sidebar
          sessions={sessions}
          workflows={WORKFLOWS}
          activeSessionId={activeSessionId}
          query={query}
          onQueryChange={setQuery}
          onSelectSession={selectSession}
          onNewSession={newSession}
          onToggleCollapse={toggleSidebar}
          onExpand={() => setSidebarCollapsed(false)}
          onShowToast={showToast}
        />

        <main className="wb-center relative flex min-h-0 min-w-0 flex-col bg-[#f9fafd]">
          <header className="flex h-[62px] flex-none items-center gap-2 border-b border-line bg-[#fbfcff] px-[18px] max-[760px]:h-14 max-[760px]:gap-1.5 max-[760px]:px-2.5 max-[520px]:px-2">
            <button
              type="button"
              aria-label="打开导航"
              title="打开导航"
              onClick={() => {
                setNavOpen(true);
                setDetailOpen(false);
              }}
              className="wb-mobile-only grid h-7 w-7 flex-none place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink"
            >
              <PanelLeft size={16} />
            </button>

            <div className="flex min-w-0 flex-1 items-center gap-1.5 whitespace-nowrap text-[13.5px] text-[#8d97a7] max-[520px]:text-[11.5px]">
              {RUN.breadcrumb.map((crumb, index) => (
                <Fragment key={crumb}>
                  {index > 0 ? (
                    <ChevronRight size={12} className="flex-none text-[#b3bac6] max-[520px]:hidden" />
                  ) : null}
                  <span
                    className={`flex min-w-0 items-center gap-1 truncate ${
                      index < 2 ? "max-[520px]:hidden" : ""
                    }`}
                  >
                    {index === 2 ? (
                      <Workflow size={13} className="flex-none" />
                    ) : (
                      <Folder size={13} className="flex-none" />
                    )}
                    <span className={index === RUN.breadcrumb.length - 1 ? "font-medium text-[#4c586b]" : ""}>
                      {crumb}
                    </span>
                  </span>
                </Fragment>
              ))}
            </div>

            <div className="flex flex-none items-center gap-1.5 max-[520px]:gap-1">
              <button
                type="button"
                onClick={() => setShowDefinition(true)}
                className="inline-flex h-9 items-center rounded-[6px] border border-[#dfe3ea] bg-white px-3 text-[13px] font-medium text-[#4c586b] transition-colors hover:border-[#c8cedb] hover:text-ink max-[520px]:hidden"
              >
                查看定义
              </button>
              <button
                type="button"
                onClick={() => showToast("前端演示模式：接入 devpulse 服务端后可以在这里提交运行。")}
                className="inline-flex h-9 items-center gap-1.5 rounded-[6px] border border-primary bg-primary px-3 text-[13px] font-medium whitespace-nowrap text-white shadow-[0_1px_2px_rgba(79,95,232,0.2)] transition-colors hover:border-primary-strong hover:bg-primary-strong max-[520px]:h-8 max-[520px]:px-2 max-[520px]:text-[11.5px]"
              >
                <Play size={12} fill="currentColor" />
                运行工作流
              </button>
              <button
                type="button"
                aria-label={detailToggleLabel}
                title={detailToggleLabel}
                onClick={toggleDetail}
                className="wb-mobile-only wb-detail-toggle grid h-7 w-7 flex-none place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink"
              >
                <PanelRight size={16} />
              </button>
            </div>
          </header>

          <RunView selectedTaskId={selectedTaskId} onSelectTask={selectTask} />

          <ChatDock
            session={activeSession}
            input={chatInput}
            sending={sending}
            showContext={showContext}
            contextLabel={selectedTask ? `${RUN.workflow} / ${RUN.id} / ${selectedTask.name}` : ""}
            textareaRef={textareaRef}
            onInputChange={setChatInput}
            onSend={sendMessage}
            onAddContext={addContext}
            onRemoveContext={() => setShowContext(false)}
            onNewSession={newSession}
          />

          <div
            role="separator"
            aria-orientation="vertical"
            aria-label="调整任务详情宽度"
            title="拖动调整任务详情宽度"
            tabIndex={0}
            className="wb-resizer"
            data-dragging={dragging}
            onPointerDown={startResize}
            onPointerMove={resizeMove}
            onPointerUp={endResize}
            onPointerCancel={endResize}
            onKeyDown={resizeKeyDown}
          />
        </main>

        <TaskDetail
          task={selectedTask}
          tab={taskTab}
          onTabChange={setTaskTab}
          selectedResultId={selectedResultId}
          onSelectResult={setSelectedResultId}
          expanded={detailExpanded}
          onExpand={expandDetail}
          onClose={closeDetail}
          onReferenceToChat={referenceToChat}
          onDownload={downloadResult}
          onExpandPreview={() => setPreviewExpanded(true)}
        />

        <button
          type="button"
          className="wb-backdrop"
          aria-label="关闭侧栏"
          onClick={() => {
            setNavOpen(false);
            setDetailOpen(false);
          }}
        />
      </div>

      {showDefinition ? (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="definition-title"
          className="fixed inset-0 z-[80] flex items-center justify-center bg-[#101828]/30 p-4 backdrop-blur-[2px]"
          onClick={() => setShowDefinition(false)}
        >
          <div
            className="w-full max-w-[820px] rounded-[11px] border border-line bg-white p-4 shadow-[0_20px_50px_rgba(16,24,40,0.22)]"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h2 id="definition-title" className="m-0 text-[14px] font-semibold">
                  release
                </h2>
                <p className="m-0 mt-1 text-[12px] text-faint">project · .workflow/release.yaml</p>
              </div>
              <button
                type="button"
                aria-label="关闭定义"
                onClick={() => setShowDefinition(false)}
                className="grid h-7 w-7 place-items-center rounded-[7px] text-[#7d8797] hover:bg-[#eef1f6]"
              >
                <X size={15} />
              </button>
            </div>
            <pre className="mt-3 max-h-[64vh] overflow-auto whitespace-pre-wrap break-words rounded-[7px] bg-[#0f172a] p-3 font-mono text-[11px] leading-[1.65] text-[#e2e8f0]">
              {WORKFLOW_YAML}
            </pre>
            <div className="mt-3 flex justify-end">
              <button
                type="button"
                onClick={() => setShowDefinition(false)}
                className="inline-flex h-8 items-center rounded-[6px] border border-[#dfe3ea] bg-white px-3 text-[12px] font-medium text-[#4c586b] hover:border-[#c8cedb]"
              >
                关闭
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {previewExpanded && selectedResult ? (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`${selectedResult.title} 预览`}
          className="fixed inset-0 z-[80] flex items-center justify-center bg-[#101828]/40 p-4 backdrop-blur-[2px]"
          onClick={() => setPreviewExpanded(false)}
        >
          <div
            className="flex max-h-[92vh] w-full max-w-[1000px] flex-col overflow-hidden rounded-[11px] border border-line bg-white shadow-[0_20px_50px_rgba(16,24,40,0.22)]"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="flex h-[48px] flex-none items-center gap-2 border-b border-line px-4">
              <span className="min-w-0 flex-1 truncate font-mono text-[13px] font-medium">
                {selectedResult.title}
              </span>
              <button
                type="button"
                aria-label="关闭预览"
                onClick={() => setPreviewExpanded(false)}
                className="grid h-7 w-7 place-items-center rounded-[7px] text-[#7d8797] hover:bg-[#eef1f6]"
              >
                <X size={15} />
              </button>
            </div>
            <div className="min-h-0 flex-1 overflow-auto bg-[#fcfcfd]">
              {selectedResult.kind === "screenshot" && selectedResult.source ? (
                <Image
                  src={selectedResult.source}
                  alt={selectedResult.title}
                  width={1200}
                  height={900}
                  className="mx-auto h-auto max-h-[78vh] w-auto max-w-full object-contain p-3"
                />
              ) : selectedResult.kind === "table" ? (
                <div className="p-4">
                  <table className="w-full border-collapse text-[12px]">
                    <thead>
                      <tr>
                        {(selectedResult.columns ?? []).map((column) => (
                          <th key={column} className="border-b border-line px-2 py-2 text-left text-[10px] font-medium text-faint">
                            {column}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {(selectedResult.rows ?? []).map((row, rowIndex) => (
                        <tr key={rowIndex}>
                          {row.map((cell, cellIndex) => (
                            <td key={cellIndex} className="border-b border-line-soft px-2 py-2 text-muted">
                              {cell}
                            </td>
                          ))}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : (
                <pre className="m-0 whitespace-pre-wrap break-words p-4 font-mono text-[12px] leading-[1.65] text-[#344054]">
                  {selectedResult.code ?? ""}
                </pre>
              )}
            </div>
          </div>
        </div>
      ) : null}

      {toast ? (
        <div
          role="status"
          className="fixed right-4 bottom-4 z-[90] max-w-[360px] rounded-[8px] border border-[#d9dee8] bg-[#111827] px-3 py-2.5 text-[12px] leading-relaxed text-white shadow-[0_8px_24px_rgba(16,24,40,0.18)] max-[520px]:right-2.5 max-[520px]:bottom-2.5 max-[520px]:left-2.5 max-[520px]:max-w-none"
        >
          {toast}
        </div>
      ) : null}
    </>
  );
}
