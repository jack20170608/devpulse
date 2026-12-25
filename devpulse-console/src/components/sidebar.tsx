"use client";

import {
  ChevronRight,
  CircleCheck,
  CircleX,
  Ellipsis,
  Folder,
  MessageSquare,
  PanelLeftClose,
  PanelLeftOpen,
  Plus,
  RefreshCw,
  Search,
  Settings,
  Workflow,
} from "lucide-react";
import { useState, type ReactNode } from "react";
import { BrandMark } from "@/components/brand-mark";
import type { Session, Workflow as WorkflowData } from "@/data/workbench";
import { WORKSPACE } from "@/data/workbench";

type SidebarProps = {
  sessions: Session[];
  workflows: WorkflowData[];
  activeSessionId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onSelectSession: (id: string) => void;
  onNewSession: () => void;
  onToggleCollapse: () => void;
  onExpand: () => void;
  onShowToast: (message: string) => void;
};

const sectionLabel = "flex h-[30px] items-center gap-1 px-[3px] text-[13px] font-medium text-[#7e8899]";

function IconButton({
  label,
  children,
  onClick,
  className = "",
}: {
  label: string;
  children: ReactNode;
  onClick?: () => void;
  className?: string;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      onClick={onClick}
      className={`grid h-7 w-7 shrink-0 place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink ${className}`}
    >
      {children}
    </button>
  );
}

export function Sidebar({
  sessions,
  workflows,
  activeSessionId,
  query,
  onQueryChange,
  onSelectSession,
  onNewSession,
  onToggleCollapse,
  onExpand,
  onShowToast,
}: SidebarProps) {
  const [openWorkflow, setOpenWorkflow] = useState("release");
  const normalizedQuery = query.trim().toLowerCase();
  const filteredSessions = sessions.filter(
    (session) => !normalizedQuery || `${session.name} ${session.id}`.toLowerCase().includes(normalizedQuery),
  );
  const filteredWorkflows = workflows.filter(
    (workflow) =>
      !normalizedQuery ||
      workflow.id.toLowerCase().includes(normalizedQuery) ||
      workflow.runs.some((run) => run.id.toLowerCase().includes(normalizedQuery)),
  );

  return (
    <aside
      className="wb-sidebar flex min-h-0 flex-col overflow-hidden border-r border-line bg-side px-[9px] pb-2 pt-[9px]"
      aria-label="工作区导航"
    >
      <div className="wb-side-full">
        <div className="flex h-[46px] flex-none items-center gap-1.5 px-[3px]">
          <div className="flex min-w-0 flex-1 items-center gap-2">
            <BrandMark />
            <span className="text-[18px] font-bold tracking-[-0.035em]">devpulse</span>
          </div>
          <IconButton label="折叠侧栏" onClick={onToggleCollapse}>
            <PanelLeftClose size={16} strokeWidth={1.5} />
          </IconButton>
        </div>

        <label className="mb-3 flex h-9 flex-none items-center gap-1.5 rounded-[7px] border border-line bg-surface px-2 text-[13.5px] text-faint transition-colors focus-within:border-[#b9c2ee] focus-within:shadow-[0_0_0_2px_rgba(79,95,232,0.07)]">
          <Search size={14} strokeWidth={1.6} className="flex-none" />
          <input
            value={query}
            onChange={(event) => onQueryChange(event.target.value)}
            placeholder="搜索工作区、会话、运行"
            aria-label="搜索工作区、会话、运行"
            className="min-w-0 flex-1 bg-transparent text-[13.5px] text-ink outline-none placeholder:text-faint"
          />
          <kbd className="grid h-5 w-5 flex-none place-items-center rounded-[4px] border border-[#e1e5ec] font-mono text-[9px] text-[#a3acba]">
            /
          </kbd>
        </label>

        <div className="wb-scroll-none min-h-0 flex-1 overflow-auto">
          <section aria-label="工作区">
            <div className={sectionLabel}>
              <span className="flex-1">工作区</span>
              <IconButton label="新增工作区" onClick={() => onShowToast("工作区管理将在接入服务端后可用。")}>
                <Plus size={16} />
              </IconButton>
            </div>

            <button
              type="button"
              className="flex h-[38px] w-full items-center gap-1.5 rounded-[6px] px-1.5 text-left text-sm text-[#505c6e] transition-colors hover:bg-[#f0f2f7]"
              aria-expanded="true"
            >
              <ChevronRight size={12} className="rotate-90 text-[#9aa3b2]" />
              <Folder size={18} strokeWidth={1.3} className="text-[#7e8899]" />
              <span className="font-medium">commerce</span>
            </button>

            {WORKSPACE.children.map((child) => (
              <button
                key={child.name}
                type="button"
                className={`flex h-[38px] w-[calc(100%-22px)] items-center gap-1.5 rounded-[6px] px-1.5 pl-[30px] text-left text-[13.5px] transition-colors hover:bg-[#f0f2f7] ${
                  child.active
                    ? "bg-primary-soft font-medium text-primary-strong"
                    : "text-[#505c6e]"
                }`}
                aria-current={child.active ? "page" : undefined}
              >
                <Folder
                  size={18}
                  strokeWidth={1.3}
                  className={child.active ? "text-primary" : "text-[#7e8899]"}
                />
                <span className="min-w-0 flex-1 truncate">{child.name}</span>
                {child.active ? (
                  <Ellipsis size={15} className="text-[#8993a3]" aria-hidden />
                ) : null}
              </button>
            ))}

            {WORKSPACE.other.map((name) => (
              <button
                key={name}
                type="button"
                className="flex h-[38px] w-full items-center gap-1.5 rounded-[6px] px-1.5 text-left text-sm text-[#505c6e] transition-colors hover:bg-[#f0f2f7]"
                aria-expanded="false"
              >
                <ChevronRight size={12} className="text-[#9aa3b2]" />
                <Folder size={18} strokeWidth={1.3} className="text-[#7e8899]" />
                <span>{name}</span>
              </button>
            ))}
          </section>

          <div className="my-2.5 border-t border-line-soft" />

          <section aria-label="AI 会话">
            <div className={sectionLabel}>
              <span className="flex-1">AI 会话</span>
              <button
                type="button"
                onClick={onNewSession}
                className="rounded-[5px] px-1 py-0.5 text-[10px] font-medium text-primary transition-colors hover:bg-primary-soft"
              >
                + 新建
              </button>
            </div>

            {filteredSessions.length === 0 ? (
              <p className="px-2 py-2 text-[11px] text-faint">没有匹配的会话。</p>
            ) : (
              filteredSessions.map((session) => {
                const active = session.id === activeSessionId;
                return (
                  <button
                    key={session.id}
                    type="button"
                    onClick={() => onSelectSession(session.id)}
                    className={`group flex h-[38px] w-full items-center gap-1.5 rounded-[6px] px-1.5 text-left text-[14px] transition-colors ${
                      active ? "bg-primary-soft text-primary-strong" : "text-[#566276] hover:bg-[#f0f2f7]"
                    }`}
                    aria-current={active ? "page" : undefined}
                  >
                    <MessageSquare
                      size={18}
                      strokeWidth={1.3}
                      className={active ? "flex-none text-primary" : "flex-none text-[#8994a4]"}
                    />
                    <span className={`min-w-0 flex-1 truncate ${active ? "font-medium" : ""}`}>
                      {session.name}
                    </span>
                    <span className="flex-none text-[10px] text-[#9aa3b2] group-hover:hidden">
                      {session.time}
                    </span>
                    <Ellipsis
                      size={15}
                      className="hidden flex-none text-[#8993a3] group-hover:block"
                      aria-hidden
                    />
                  </button>
                );
              })
            )}
          </section>

          <div className="my-2.5 border-t border-line-soft" />

          <section aria-label="工作流">
            <div className={sectionLabel}>
              <span className="flex-1">工作流</span>
              <IconButton label="刷新工作流" onClick={() => onShowToast("本地演示数据已是最新。")}>
                <RefreshCw size={15} strokeWidth={1.5} />
              </IconButton>
            </div>

            {filteredWorkflows.length === 0 ? (
              <p className="px-2 py-2 text-[11px] text-faint">没有匹配的工作流。</p>
            ) : (
              filteredWorkflows.map((workflow) => {
                const open = openWorkflow === workflow.id;
                const failed = workflow.runs.some((run) => run.state === "failed");
                return (
                  <div key={workflow.id}>
                    <button
                      type="button"
                      onClick={() => setOpenWorkflow(open ? "" : workflow.id)}
                      className="flex h-[42px] w-full items-center gap-1.5 rounded-[6px] px-1.5 text-left text-[14px] text-[#566276] transition-colors hover:bg-[#f0f2f7]"
                      aria-expanded={open}
                    >
                      <ChevronRight
                        size={12}
                        className={`flex-none text-[#9aa3b2] transition-transform ${open ? "rotate-90" : ""}`}
                      />
                      <Workflow size={18} strokeWidth={1.3} className="flex-none text-[#7a8596]" />
                      <span className={`min-w-0 flex-1 truncate ${open ? "font-medium text-ink" : ""}`}>
                        {workflow.id}
                      </span>
                      {failed ? (
                        <span className="flex flex-none items-center gap-1 text-[10px] text-red">
                          <span className="h-1.5 w-1.5 rounded-full bg-red" />1 失败
                        </span>
                      ) : null}
                    </button>

                    {open ? (
                      <div className="pb-1">
                        {workflow.runs.length === 0 ? (
                          <p className="px-2 pb-1 pl-8 text-[11px] text-faint">还没有运行记录。</p>
                        ) : (
                          workflow.runs.map((run) => {
                            const selected = run.id === "#128";
                            return (
                              <button
                                key={run.id}
                                type="button"
                                onClick={() => {
                                  if (!selected) onShowToast("前端演示数据仅包含运行 #128。");
                                }}
                                className={`flex h-[38px] w-full items-center gap-1.5 rounded-[6px] px-1.5 text-left text-[13px] transition-colors ${
                                  selected ? "bg-primary-soft font-medium text-primary-strong" : "text-[#566276] hover:bg-[#f0f2f7]"
                                }`}
                                aria-current={selected ? "page" : undefined}
                              >
                                {run.state === "failed" ? (
                                  <CircleX size={17} className="flex-none text-red" aria-hidden />
                                ) : (
                                  <CircleCheck size={17} className="flex-none text-green" aria-hidden />
                                )}
                                <span className="min-w-0 flex-1 truncate">{run.id}</span>
                                <span className="flex-none text-[10px] text-[#9aa3b2]">{run.time}</span>
                              </button>
                            );
                          })
                        )}
                        <button
                          type="button"
                          onClick={() =>
                            onShowToast(`演示项目仅包含 ${runLabel(workflow.id)} 的运行 #128。`)
                          }
                          className="block px-2 py-1.5 pl-8 text-[11.5px] font-medium text-primary transition-colors hover:text-primary-strong"
                        >
                          查看全部 {workflow.total} 次运行 ›
                        </button>
                      </div>
                    ) : null}
                  </div>
                );
              })
            )}
          </section>
        </div>

        <div className="mt-2 flex h-[38px] flex-none items-center gap-1.5 border-t border-line-soft px-[5px] pt-2 text-[11.5px] text-[#8c96a6]">
          <span className="h-1.5 w-1.5 flex-none rounded-full bg-green shadow-[0_0_0_2px_var(--color-green-soft)]" />
          <span className="flex-1">本地服务已连接</span>
          <IconButton label="服务设置" onClick={() => onShowToast("服务设置将在连接 devpulse 服务端后可用。")}>
            <Settings size={16} strokeWidth={1.4} />
          </IconButton>
        </div>
      </div>

      <div className="wb-side-rail">
        <BrandMark />
        <IconButton label="展开侧栏" onClick={onExpand}>
          <PanelLeftOpen size={16} strokeWidth={1.5} />
        </IconButton>
        <IconButton label="搜索" onClick={onExpand}>
          <Search size={16} strokeWidth={1.5} />
        </IconButton>
        <IconButton label="AI 会话" onClick={onExpand}>
          <MessageSquare size={16} strokeWidth={1.5} />
        </IconButton>
        <IconButton label="工作流" onClick={onExpand}>
          <Workflow size={16} strokeWidth={1.5} />
        </IconButton>
        <IconButton label="服务设置" onClick={() => onShowToast("服务设置将在连接 devpulse 服务端后可用。")}>
          <Settings size={16} strokeWidth={1.5} />
        </IconButton>
      </div>
    </aside>
  );
}

function runLabel(workflow: string) {
  return workflow === "release" ? "release" : `工作流 ${workflow}`;
}
