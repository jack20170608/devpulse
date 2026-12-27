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
import useSWR, { mutate as mutateCache } from "swr";
import { ChatDock } from "@/components/chat-dock";
import { RunView } from "@/components/run-view";
import { Sidebar } from "@/components/sidebar";
import { TaskDetail, type TaskTab } from "@/components/task-detail";
import {
  adaptRunSnapshot,
  chatMessagesFromEvents,
  relativeTime,
  runShortId,
  runTime,
  workspaceName,
  type ApiEvent,
  type OpencodeStatus,
  type RunItem,
  type RunSnapshot,
  type Session,
  type SessionView,
  type Workflow as WorkflowGroup,
  type WorkflowDefinition,
} from "@/data/workbench";
import { apiGet, apiPost, encode, fetcher } from "@/lib/devpulse";

const PREFERENCES_KEY = "devpulse-workbench.preferences";
const EVENTS_QUERY = "after=0&limit=500";

function getDetailMax(sidebarCollapsed: boolean) {
  if (typeof window === "undefined") return 760;
  const sidebar =
    window.innerWidth < 1280 ? (sidebarCollapsed ? 64 : 220) : sidebarCollapsed ? 64 : 252;
  return Math.min(760, Math.max(300, window.innerWidth - sidebar - 360));
}

function clampDetailWidth(value: number, sidebarCollapsed: boolean) {
  return Math.max(300, Math.min(getDetailMax(sidebarCollapsed), value));
}

function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : String(error);
}

function eventsUrl(sessionId: string) {
  return `/api/opencode/sessions/${encode(sessionId)}/events?${EVENTS_QUERY}`;
}

export function Workbench() {
  const [selectedWorkspace, setSelectedWorkspace] = useState("");
  const [savedWorkspaces, setSavedWorkspaces] = useState<string[]>([]);
  const [selectedWorkflowId, setSelectedWorkflowId] = useState<string | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
  const [selectedTaskId, setSelectedTaskId] = useState<string | null>(null);
  const [taskTab, setTaskTab] = useState<TaskTab>("result");
  const [selectedResultId, setSelectedResultId] = useState<string | undefined>();
  const [query, setQuery] = useState("");
  const [chatInput, setChatInput] = useState("");
  const [sending, setSending] = useState(false);
  const [chatError, setChatError] = useState<string | null>(null);
  const [newChat, setNewChat] = useState(false);
  const [activeSessionId, setActiveSessionId] = useState("");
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
  const [definitionContent, setDefinitionContent] = useState("");
  const [definitionLoading, setDefinitionLoading] = useState(false);
  const [definitionError, setDefinitionError] = useState<string | null>(null);
  const [previewExpanded, setPreviewExpanded] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [workflowSubmitting, setWorkflowSubmitting] = useState(false);
  const [prefsLoaded, setPrefsLoaded] = useState(false);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const dragRef = useRef<{ startX: number; startWidth: number } | null>(null);
  const toastTimer = useRef<number | null>(null);
  const lastRunRef = useRef<string | null>(null);
  const pendingRunRef = useRef<string | null>(null);

  const {
    data: runsData,
    error: runsError,
    mutate: mutateRuns,
  } = useSWR<{ runs: RunItem[] }>("/api/runs", fetcher, { refreshInterval: 2500 });
  const {
    data: sessionsData,
    mutate: mutateSessions,
  } = useSWR<SessionView[]>("/api/opencode/sessions", fetcher, { refreshInterval: 5000 });
  const { data: opencodeStatus } = useSWR<OpencodeStatus>("/api/opencode/status", fetcher, {
    refreshInterval: 5000,
  });

  const runs = useMemo(() => runsData?.runs ?? [], [runsData]);
  const workspaces = useMemo(() => {
    const set = new Set<string>();
    for (const path of savedWorkspaces) if (path) set.add(path);
    for (const item of runs) if (item.workspace) set.add(item.workspace);
    for (const session of sessionsData ?? []) if (session.workspace) set.add(session.workspace);
    return [...set].sort(
      (a, b) => workspaceName(a).localeCompare(workspaceName(b)) || a.localeCompare(b),
    );
  }, [runs, savedWorkspaces, sessionsData]);

  const workflowsKey = selectedWorkspace
    ? `/api/workflows?workspace=${encode(selectedWorkspace)}`
    : null;
  const { data: workflowsData, mutate: mutateWorkflows } = useSWR<{
    workflows: WorkflowDefinition[];
  }>(workflowsKey, fetcher, { refreshInterval: 5000 });

  const workflowGroups = useMemo<WorkflowGroup[]>(() => {
    const groups = new Map<string, WorkflowGroup>();
    for (const definition of workflowsData?.workflows ?? []) {
      groups.set(definition.id, {
        id: definition.id,
        source: definition.source,
        path: definition.path,
        runs: [],
      });
    }
    for (const item of runs) {
      if (item.workspace !== selectedWorkspace) continue;
      const run = item.run;
      const key = run.workflowId || run.target || run.id;
      if (!groups.has(key)) {
        groups.set(key, { id: key, source: "project", path: run.workflowPath || "", runs: [] });
      }
      groups.get(key)?.runs.push(run);
    }
    for (const group of groups.values()) {
      group.runs.sort((a, b) => runTime(b) - runTime(a));
    }
    return [...groups.values()].sort((a, b) => {
      const at = a.runs[0] ? runTime(a.runs[0]) : -Infinity;
      const bt = b.runs[0] ? runTime(b.runs[0]) : -Infinity;
      return bt - at || a.id.localeCompare(b.id);
    });
  }, [runs, workflowsData, selectedWorkspace]);

  useEffect(() => {
    if (!prefsLoaded) return;
    if (selectedWorkspace && workspaces.includes(selectedWorkspace)) return;
    const timer = window.setTimeout(() => setSelectedWorkspace(workspaces[0] ?? ""), 0);
    return () => window.clearTimeout(timer);
  }, [prefsLoaded, selectedWorkspace, workspaces]);

  useEffect(() => {
    if (!selectedWorkspace) {
      const timer = window.setTimeout(() => {
        setSelectedWorkflowId(null);
        setSelectedRunId(null);
      }, 0);
      return () => window.clearTimeout(timer);
    }
    const selectedItem = selectedRunId
      ? runs.find(
          (item) => item.workspace === selectedWorkspace && item.run.id === selectedRunId,
        )
      : undefined;
    if (pendingRunRef.current) {
      if (
        runs.some(
          (item) =>
            item.workspace === selectedWorkspace && item.run.id === pendingRunRef.current,
        )
      ) {
        pendingRunRef.current = null;
      } else if (selectedRunId === pendingRunRef.current) {
        return;
      }
    }
    let workflowId =
      selectedWorkflowId && workflowGroups.some((group) => group.id === selectedWorkflowId)
        ? selectedWorkflowId
        : null;
    if (!workflowId && selectedItem) {
      const candidate = selectedItem.run.workflowId || selectedItem.run.target;
      if (candidate && workflowGroups.some((group) => group.id === candidate)) {
        workflowId = candidate;
      }
    }
    if (!workflowId) {
      workflowId =
        (workflowGroups.find((group) => group.runs.length) || workflowGroups[0])?.id ?? null;
    }
    const group = workflowGroups.find((item) => item.id === workflowId);
    const runExists = selectedRunId
      ? workflowGroups.some((item) => item.runs.some((run) => run.id === selectedRunId))
      : false;
    const nextRunId = runExists ? selectedRunId : group?.runs[0]?.id ?? null;
    if (workflowId !== selectedWorkflowId || nextRunId !== selectedRunId) {
      const timer = window.setTimeout(() => {
        if (workflowId !== selectedWorkflowId) setSelectedWorkflowId(workflowId);
        if (nextRunId !== selectedRunId) setSelectedRunId(nextRunId);
      }, 0);
      return () => window.clearTimeout(timer);
    }
  }, [workflowGroups, runs, selectedWorkspace, selectedWorkflowId, selectedRunId]);

  const runDetailKey = selectedRunId ? `/api/runs/${encode(selectedRunId)}` : null;
  const { data: runDetailData, isLoading: runDetailLoading } = useSWR<{
    snapshot: RunSnapshot;
  }>(runDetailKey, fetcher, { refreshInterval: 2500 });
  const runDetail = runDetailData?.snapshot;

  useEffect(() => {
    if (lastRunRef.current === selectedRunId) return;
    lastRunRef.current = selectedRunId;
    const timer = window.setTimeout(() => {
      setSelectedTaskId(null);
      setSelectedResultId(undefined);
      setTaskTab("result");
    }, 0);
    return () => window.clearTimeout(timer);
  }, [selectedRunId]);

  const tasks = useMemo(() => (runDetail ? adaptRunSnapshot(runDetail) : []), [runDetail]);

  useEffect(() => {
    if (!runDetail) return;
    if (!selectedTaskId || !tasks.some((task) => task.id === selectedTaskId)) {
      const failed = runDetail.tasks?.find((task) =>
        ["FAILED", "CANCELLED", "INTERRUPTED"].includes(String(task.state || "").toUpperCase()),
      );
      const timer = window.setTimeout(
        () => setSelectedTaskId(failed?.name || tasks[0]?.id || null),
        0,
      );
      return () => window.clearTimeout(timer);
    }
  }, [runDetail, tasks, selectedTaskId]);

  const selectedTask = tasks.find((task) => task.id === selectedTaskId);
  const selectedResult =
    selectedTask?.results.find((result) => result.id === selectedResultId) ??
    selectedTask?.results[0];

  useEffect(() => {
    if (selectedResultId && selectedTask?.results.some((result) => result.id === selectedResultId)) {
      return;
    }
    const timer = window.setTimeout(
      () => setSelectedResultId(selectedTask?.results[0]?.id),
      0,
    );
    return () => window.clearTimeout(timer);
  }, [selectedResultId, selectedTask]);

  const selectedRunItem = useMemo(
    () =>
      selectedRunId
        ? runs.find((item) => item.workspace === selectedWorkspace && item.run.id === selectedRunId)
        : undefined,
    [runs, selectedRunId, selectedWorkspace],
  );
  const run = runDetail ?? selectedRunItem?.run ?? null;
  const historyRuns = useMemo(
    () => runs.filter((item) => item.workspace === selectedWorkspace).map((item) => item.run),
    [runs, selectedWorkspace],
  );
  const selectedWorkflowDef = workflowsData?.workflows.find(
    (definition) => definition.id === selectedWorkflowId,
  );
  const workflowName =
    selectedWorkflowId || runDetail?.workflowId || selectedRunItem?.run.workflowId || "run";
  const runnableWorkflow = selectedWorkflowDef
    ? { source: selectedWorkflowDef.source || "project", name: selectedWorkflowDef.id }
    : selectedRunItem?.run.workflowPath
      ? { source: "path", name: selectedRunItem.run.workflowPath }
      : null;

  const sessions = useMemo<Session[]>(
    () =>
      (sessionsData ?? [])
        .filter((session) => session.workspace === selectedWorkspace)
        .sort((a, b) => Number(new Date(b.createdAt || 0)) - Number(new Date(a.createdAt || 0)))
        .map((session) => ({
          id: session.id,
          name: session.title || "新会话",
          time: relativeTime(session.createdAt),
          workspace: session.workspace,
          messages: [],
        })),
    [selectedWorkspace, sessionsData],
  );

  useEffect(() => {
    if (!selectedWorkspace) {
      const timer = window.setTimeout(() => setActiveSessionId(""), 0);
      return () => window.clearTimeout(timer);
    }
    if (newChat) return;
    if (activeSessionId && sessions.some((session) => session.id === activeSessionId)) return;
    const timer = window.setTimeout(
      () => setActiveSessionId(sessions[0]?.id ?? ""),
      0,
    );
    return () => window.clearTimeout(timer);
  }, [activeSessionId, newChat, selectedWorkspace, sessions]);

  const sessionEventsKey =
    activeSessionId && !newChat ? eventsUrl(activeSessionId) : null;
  const {
    data: sessionEvents,
    error: sessionEventsError,
  } = useSWR<ApiEvent[]>(sessionEventsKey, fetcher, { refreshInterval: 2000 });
  const chatMessages = useMemo(
    () => chatMessagesFromEvents(sessionEvents ?? []),
    [sessionEvents],
  );
  const activeSession = newChat
    ? undefined
    : sessions.find((session) => session.id === activeSessionId);
  const chatConnected = Boolean(opencodeStatus?.mode) && !opencodeStatus?.lastError;
  const displayedChatError =
    chatError ||
    (sessionEventsError ? errorMessage(sessionEventsError) : opencodeStatus?.lastError) ||
    null;

  const showToast = useCallback((message: string) => {
    setToast(message);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 3400);
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      try {
        const raw = localStorage.getItem(PREFERENCES_KEY);
        if (raw) {
          const stored = JSON.parse(raw) as {
            detailWidth?: unknown;
            sidebarCollapsed?: unknown;
            workspace?: unknown;
            workspaces?: unknown;
          };
          if (typeof stored.detailWidth === "number" && Number.isFinite(stored.detailWidth)) {
            setDetailWidth(clampDetailWidth(stored.detailWidth, false));
          }
          if (typeof stored.sidebarCollapsed === "boolean") {
            setSidebarCollapsed(stored.sidebarCollapsed);
          }
          if (typeof stored.workspace === "string") setSelectedWorkspace(stored.workspace);
          if (Array.isArray(stored.workspaces)) {
            setSavedWorkspaces(
              stored.workspaces.filter(
                (value): value is string => typeof value === "string" && value.length > 0,
              ),
            );
          }
        }
      } catch {
        // malformed preferences are ignored
      }
      setPrefsLoaded(true);
    }, 0);
    return () => window.clearTimeout(timer);
  }, []);

  useEffect(() => {
    if (!prefsLoaded) return;
    try {
      localStorage.setItem(
        PREFERENCES_KEY,
        JSON.stringify({
          detailWidth,
          sidebarCollapsed,
          workspace: selectedWorkspace,
          workspaces: savedWorkspaces,
        }),
      );
    } catch {
      // localStorage may be unavailable
    }
  }, [detailWidth, selectedWorkspace, savedWorkspaces, sidebarCollapsed, prefsLoaded]);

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
    const timer = toastTimer;
    return () => {
      if (timer.current) window.clearTimeout(timer.current);
    };
  }, []);

  const selectWorkspace = (path: string) => {
    if (path !== selectedWorkspace) {
      setSelectedWorkspace(path);
      setSelectedWorkflowId(null);
      setSelectedRunId(null);
      pendingRunRef.current = null;
      setNewChat(false);
      setActiveSessionId("");
      setChatError(null);
      setChatInput("");
    }
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const addWorkspace = () => {
    const path = window.prompt("输入工作区目录的绝对路径")?.trim();
    if (!path) return;
    setSavedWorkspaces((current) => (current.includes(path) ? current : [...current, path]));
    setSelectedWorkspace(path);
    setSelectedWorkflowId(null);
    setSelectedRunId(null);
    setNewChat(false);
    setActiveSessionId("");
    setChatError(null);
    showToast("已添加工作区");
  };

  const selectWorkflow = (id: string) => {
    const group = workflowGroups.find((item) => item.id === id);
    setSelectedWorkflowId(id);
    if (!group) return;
    if (!group.runs.some((item) => item.id === selectedRunId)) {
      setSelectedRunId(group.runs[0]?.id ?? null);
    }
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const selectRun = (id: string) => {
    const item = runs.find(
      (candidate) => candidate.workspace === selectedWorkspace && candidate.run.id === id,
    );
    if (!item) return;
    const group = workflowGroups.find((candidate) =>
      candidate.runs.some((candidateRun) => candidateRun.id === id),
    );
    pendingRunRef.current = null;
    setSelectedRunId(id);
    setSelectedWorkflowId(
      group?.id ?? item.run.workflowId ?? item.run.target ?? selectedWorkflowId,
    );
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const selectTask = (id: string) => {
    const task = tasks.find((item) => item.id === id);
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
    setNewChat(false);
    setActiveSessionId(id);
    setChatError(null);
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const newSession = () => {
    setNewChat(true);
    setActiveSessionId("");
    setChatInput("");
    setChatError(null);
    setShowContext(true);
    if (window.innerWidth <= 1100) setNavOpen(false);
  };

  const sendMessage = async () => {
    const text = chatInput.trim();
    if (!text || sending || !selectedWorkspace) return;
    if (!chatConnected) {
      setChatError("OpenCode 未连接，先启动 opencode serve 并检查服务端配置。");
      return;
    }
    setSending(true);
    setChatError(null);
    let sessionId = newChat ? "" : activeSessionId;
    try {
      if (!sessionId) {
        const created = await apiPost<SessionView>("/api/opencode/sessions", {
          title: Array.from(text).slice(0, 48).join("") || "新会话",
          workspace: selectedWorkspace,
          directory: selectedWorkspace,
        });
        if (!created?.id) throw new Error("服务端没有返回会话 ID。");
        sessionId = created.id;
        await mutateSessions();
        setNewChat(false);
        setActiveSessionId(sessionId);
      }
      await apiPost(`/api/opencode/sessions/${encode(sessionId)}/prompt`, { text });
      setChatInput("");
      await mutateCache(eventsUrl(sessionId));
    } catch (error) {
      setChatError(errorMessage(error));
    } finally {
      setSending(false);
      window.setTimeout(() => textareaRef.current?.focus(), 0);
    }
  };

  const referenceToChat = () => {
    if (!selectedTask || !run) return;
    setChatInput(`关于 ${workflowName} / #${runShortId(run.id)} 的 ${selectedTask.name}：`);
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

  const openDefinition = async () => {
    if (!selectedWorkflowDef || !selectedWorkspace) return;
    setShowDefinition(true);
    setDefinitionLoading(true);
    setDefinitionError(null);
    setDefinitionContent("");
    try {
      const data = await apiGet<{ workflow?: { content?: string } }>(
        `/api/workflows/${encode(selectedWorkflowDef.id)}?workspace=${encode(
          selectedWorkspace,
        )}&source=${encode(selectedWorkflowDef.source || "auto")}`,
      );
      setDefinitionContent(data?.workflow?.content || "这个工作流没有可显示的内容。");
    } catch (error) {
      setDefinitionError(errorMessage(error));
    } finally {
      setDefinitionLoading(false);
    }
  };

  const submitWorkflow = async () => {
    if (!runnableWorkflow || !selectedWorkspace || workflowSubmitting) return;
    setWorkflowSubmitting(true);
    try {
      const result = await apiPost<{ runId?: string }>("/api/runs", {
        execution: { directory: selectedWorkspace },
        workflow: runnableWorkflow,
      });
      if (!result?.runId) {
        showToast("服务端没有返回运行 ID，请检查运行历史。");
        return;
      }
      pendingRunRef.current = result.runId;
      await mutateRuns();
      await mutateCache("/api/runs");
      setSelectedRunId(result.runId);
      showToast("已提交运行");
    } catch (error) {
      showToast(errorMessage(error));
    } finally {
      setWorkflowSubmitting(false);
    }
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

  const breadcrumbs: { label: string; kind: "workspace" | "workflow" | "target" }[] = [];
  if (selectedWorkspace) {
    breadcrumbs.push({ label: workspaceName(selectedWorkspace), kind: "workspace" });
  }
  if (selectedWorkflowId) {
    breadcrumbs.push({ label: selectedWorkflowId, kind: "workflow" });
  }
  const runTarget = runDetail?.target ?? selectedRunItem?.run.target;
  if (runTarget && runTarget !== selectedWorkflowId) {
    breadcrumbs.push({ label: runTarget, kind: "target" });
  }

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
          workflows={workflowGroups}
          workspaces={workspaces}
          selectedWorkspace={selectedWorkspace}
          activeSessionId={newChat ? "" : activeSessionId}
          selectedRunId={selectedRunId}
          selectedWorkflowId={selectedWorkflowId}
          query={query}
          connected={!runsError && runsData !== undefined}
          onQueryChange={setQuery}
          onSelectWorkspace={selectWorkspace}
          onAddWorkspace={addWorkspace}
          onSelectSession={selectSession}
          onNewSession={newSession}
          onSelectWorkflow={selectWorkflow}
          onSelectRun={selectRun}
          onRefreshWorkflows={() => {
            void mutateWorkflows();
            void mutateRuns();
            showToast("已刷新工作区数据");
          }}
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
              {breadcrumbs.length === 0 ? (
                <span className="flex min-w-0 items-center gap-1">
                  <Folder size={13} className="flex-none" />
                  <span className="font-medium text-[#4c586b]">工作台</span>
                </span>
              ) : (
                breadcrumbs.map((crumb, index) => (
                  <Fragment key={`${crumb.kind}:${crumb.label}`}>
                    {index > 0 ? (
                      <ChevronRight size={12} className="flex-none text-[#b3bac6] max-[520px]:hidden" />
                    ) : null}
                    <span
                      className={`flex min-w-0 items-center gap-1 truncate ${
                        index < breadcrumbs.length - 1 ? "max-[520px]:hidden" : ""
                      }`}
                    >
                      {crumb.kind === "workspace" ? (
                        <Folder size={13} className="flex-none" />
                      ) : (
                        <Workflow size={13} className="flex-none" />
                      )}
                      <span
                        className={
                          index === breadcrumbs.length - 1 ? "font-medium text-[#4c586b]" : ""
                        }
                      >
                        {crumb.label}
                      </span>
                    </span>
                  </Fragment>
                ))
              )}
            </div>

            <div className="flex flex-none items-center gap-1.5 max-[520px]:gap-1">
              <button
                type="button"
                onClick={() => void openDefinition()}
                disabled={!selectedWorkflowDef}
                className="inline-flex h-9 items-center rounded-[6px] border border-[#dfe3ea] bg-white px-3 text-[13px] font-medium text-[#4c586b] transition-colors hover:border-[#c8cedb] hover:text-ink disabled:cursor-not-allowed disabled:opacity-50 max-[520px]:hidden"
              >
                查看定义
              </button>
              <button
                type="button"
                onClick={() => void submitWorkflow()}
                disabled={!runnableWorkflow || workflowSubmitting}
                className="inline-flex h-9 items-center gap-1.5 rounded-[6px] border border-primary bg-primary px-3 text-[13px] font-medium whitespace-nowrap text-white shadow-[0_1px_2px_rgba(79,95,232,0.2)] transition-colors hover:border-primary-strong hover:bg-primary-strong disabled:cursor-not-allowed disabled:opacity-50 max-[520px]:h-8 max-[520px]:px-2 max-[520px]:text-[11.5px]"
              >
                <Play size={12} fill="currentColor" />
                {workflowSubmitting ? "提交中…" : "运行工作流"}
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

          {runsError ? (
            <div className="mx-3.5 mt-2 flex flex-none flex-wrap items-center gap-2 rounded-[7px] border border-[#fbe0dd] bg-[#fff5f3] px-3 py-2 text-[12px] text-[#b42318]">
              <span className="min-w-0 flex-1">
                无法加载工作台数据：{errorMessage(runsError)}
              </span>
              <button
                type="button"
                onClick={() => void mutateRuns()}
                className="rounded-[5px] border border-[#f2c4bf] bg-white px-2 py-1 text-[11px] font-medium text-[#b42318] hover:bg-[#fff0ee]"
              >
                重试
              </button>
            </div>
          ) : null}

          <RunView
            run={run}
            tasks={tasks}
            history={historyRuns}
            selectedTaskId={selectedTaskId}
            loading={Boolean(selectedRunId && runDetailLoading)}
            onSelectTask={selectTask}
            onShowHistory={() => showToast("最近的运行显示在左侧工作流下。")}
          />

          <ChatDock
            session={
              newChat || !activeSession
                ? undefined
                : { ...activeSession, messages: chatMessages }
            }
            input={chatInput}
            sending={sending}
            connected={chatConnected}
            disabled={!selectedWorkspace}
            chatError={displayedChatError ?? undefined}
            showContext={showContext}
            contextLabel={
              selectedTask && run
                ? `${workflowName} / #${runShortId(run.id)} / ${selectedTask.name}`
                : ""
            }
            textareaRef={textareaRef}
            onInputChange={setChatInput}
            onSend={() => void sendMessage()}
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
          runId={selectedRunId}
          workflowName={workflowName}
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
                  {selectedWorkflowDef?.id || selectedWorkflowId || "工作流"}
                </h2>
                <p className="m-0 mt-1 text-[12px] text-faint">
                  {selectedWorkflowDef
                    ? `${selectedWorkflowDef.source || "project"} · ${
                        selectedWorkflowDef.path || "workflow"
                      }`
                    : "工作流定义"}
                </p>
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
              {definitionLoading
                ? "加载中…"
                : definitionError
                  ? `加载失败：${definitionError}`
                  : definitionContent || "这个工作流没有可显示的内容。"}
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
                          <th
                            key={column}
                            className="border-b border-line px-2 py-2 text-left text-[10px] font-medium text-faint"
                          >
                            {column}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {(selectedResult.rows ?? []).map((row, rowIndex) => (
                        <tr key={rowIndex}>
                          {row.map((cell, cellIndex) => (
                            <td
                              key={cellIndex}
                              className="border-b border-line-soft px-2 py-2 text-muted"
                            >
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
