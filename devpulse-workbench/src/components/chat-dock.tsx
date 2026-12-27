"use client";

import {
  ArrowUp,
  ChevronDown,
  Image as ImageIcon,
  MessageSquare,
  Plus,
  Workflow,
  X,
} from "lucide-react";
import { useEffect, useRef, type RefObject } from "react";
import { BrandMark } from "@/components/brand-mark";
import type { ChatMessage, Session } from "@/data/workbench";

type ChatDockProps = {
  session: Session | undefined;
  input: string;
  sending: boolean;
  connected: boolean;
  disabled: boolean;
  chatError?: string;
  showContext: boolean;
  contextLabel: string;
  textareaRef: RefObject<HTMLTextAreaElement | null>;
  onInputChange: (value: string) => void;
  onSend: () => void;
  onAddContext: () => void;
  onRemoveContext: () => void;
  onNewSession: () => void;
};

function MessageChip({ label }: { label: string }) {
  const icon = label.endsWith(".png") ? (
    <ImageIcon size={11} aria-hidden />
  ) : label.includes("日志") ? (
    <MessageSquare size={11} aria-hidden />
  ) : (
    <span className="font-mono text-[9px]">{`{}`}</span>
  );
  return (
    <span className="inline-flex h-[25px] items-center gap-1 rounded-[5px] border border-line bg-white px-2 text-[11px] text-[#667085]">
      {icon}
      {label}
    </span>
  );
}

function ChatMessageView({ message }: { message: ChatMessage }) {
  if (message.role === "user") {
    return (
      <div className="mb-2.5 flex justify-end">
        <p className="m-0 max-w-[70%] whitespace-pre-wrap rounded-[9px] rounded-br-[3px] bg-primary-soft px-3 py-[9px] text-[15.5px] leading-[1.5] text-[#405071] max-[520px]:text-[13px]">
          {message.content}
        </p>
      </div>
    );
  }

  return (
    <div className="mb-[7px] flex items-start gap-[7px]">
      <BrandMark size={24} />
      <div className="min-w-0 flex-1">
        <p className="m-0 whitespace-pre-wrap text-[15.5px] leading-[1.62] text-[#475467] max-[520px]:text-[13px]">
          {message.content}
        </p>
        {message.chips?.length ? (
          <div className="mt-[7px] flex flex-wrap gap-[5px]">
            {message.chips.map((chip) => (
              <MessageChip key={chip} label={chip} />
            ))}
          </div>
        ) : null}
      </div>
    </div>
  );
}

export function ChatDock({
  session,
  input,
  sending,
  connected,
  disabled,
  chatError,
  showContext,
  contextLabel,
  textareaRef,
  onInputChange,
  onSend,
  onAddContext,
  onRemoveContext,
  onNewSession,
}: ChatDockProps) {
  const messagesRef = useRef<HTMLDivElement>(null);
  const messages = session?.messages ?? [];

  useEffect(() => {
    const node = messagesRef.current;
    if (node) node.scrollTop = node.scrollHeight;
  }, [messages.length, session?.id, sending]);

  return (
    <section
      className="wb-chat mx-3.5 mb-3 flex flex-none flex-col overflow-hidden rounded-[11px] border border-line bg-white shadow-[0_1px_3px_rgba(16,24,40,0.04)] max-[1100px]:mx-2.5 max-[1100px]:mb-2.5 max-[760px]:mx-2 max-[760px]:mb-2 max-[520px]:mx-2"
      aria-label="AI 对话"
    >
      <div className="flex h-[42px] flex-none items-center gap-1.5 border-b border-line-soft px-3 max-[520px]:px-2.5">
        <div className="flex min-w-0 flex-1 items-center gap-1">
          <span className="flex min-w-0 items-center gap-1.5 truncate text-[16px] font-medium text-[#344054] max-[520px]:text-[14px]">
            <MessageSquare size={17} strokeWidth={1.4} className="flex-none text-[#8993a3]" />
            <span className="truncate">{session?.name ?? "新会话"}</span>
          </span>
          <ChevronDown size={14} className="flex-none text-[#667085]" aria-hidden />
        </div>
        <span className="flex flex-none items-center gap-1 whitespace-nowrap text-[12px] text-[#7c8797] max-[520px]:text-[10.5px]">
          <span className={`h-[5px] w-[5px] rounded-full ${connected ? "bg-green" : "bg-red"}`} />
          {connected ? "OpenCode" : "OpenCode 未连接"}
        </span>
        <button
          type="button"
          aria-label="新建会话"
          title="新建会话"
          onClick={onNewSession}
          className="grid h-[23px] w-[23px] flex-none place-items-center rounded-[7px] text-[#7d8797] transition-colors hover:bg-[#eef1f6] hover:text-ink"
        >
          <Plus size={14} />
        </button>
      </div>

      <div
        ref={messagesRef}
        className="wb-scroll min-h-0 flex-1 overflow-auto px-3.5 pb-1.5 pt-3.5 max-[520px]:px-2.5 max-[520px]:pt-2.5"
        role="log"
        aria-live="polite"
      >
        {messages.length === 0 ? (
          <div className="flex h-full flex-col items-center justify-center gap-1 text-center text-[11px] leading-relaxed text-faint">
            <strong className="text-[13px] font-medium text-muted">
              {connected ? "还没有消息" : "OpenCode 未连接"}
            </strong>
            <span>
              {connected
                ? "继续提问，或输入 @ 引用其他任务。"
                : "启动 opencode serve 后，可在服务端配置中连接。"}
            </span>
          </div>
        ) : (
          messages.map((message) => <ChatMessageView key={message.id} message={message} />)
        )}
        {chatError ? (
          <div className="mb-3 rounded-[6px] border border-[#fbe0dd] bg-[#fff5f3] px-2.5 py-2 text-[11.5px] leading-relaxed text-[#b42318]">
            {chatError}
          </div>
        ) : null}
        {sending ? (
          <div className="mb-3.5 flex items-center gap-2 text-[11px] text-faint">
            <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-primary" />
            OpenCode 正在回复…
          </div>
        ) : null}
      </div>

      <form
        className="mx-3 mb-2.5 flex flex-none flex-col gap-[5px] rounded-[9px] border border-[#dfe3ea] p-[7px_8px_7px_9px] shadow-[0_1px_3px_rgba(16,24,40,0.04)] focus-within:border-[#b9c2ee] max-[520px]:mx-2 max-[520px]:mb-2 max-[520px]:p-2"
        onSubmit={(event) => {
          event.preventDefault();
          onSend();
        }}
      >
        {showContext && contextLabel ? (
          <div className="flex min-w-0">
            <span className="inline-flex h-7 max-w-full items-center gap-1.5 overflow-hidden rounded-[5px] bg-[#f1f3ff] px-2.5 text-[13px] text-primary-strong max-[520px]:h-6 max-[520px]:px-2 max-[520px]:text-[10px]">
              <Workflow size={11} className="flex-none" aria-hidden />
              <span className="min-w-0 flex-1 truncate font-mono">{contextLabel}</span>
              <button
                type="button"
                aria-label="清除上下文"
                onClick={onRemoveContext}
                className="grid h-5 w-5 flex-none place-items-center rounded text-[#7d8bc8] hover:bg-white/60"
              >
                <X size={11} />
              </button>
            </span>
          </div>
        ) : null}

        <textarea
          ref={textareaRef}
          value={input}
          onChange={(event) => onInputChange(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter" && !event.shiftKey) {
              event.preventDefault();
              onSend();
            }
          }}
          rows={2}
          disabled={disabled || !connected}
          aria-label="继续提问"
          placeholder={
            !connected
              ? "OpenCode 未连接"
              : disabled
                ? "先选择一个工作区…"
                : "继续提问，或输入 @ 引用其他任务…"
          }
          className="h-[35px] w-full resize-none bg-transparent text-[14.5px] leading-[1.45] text-ink outline-none placeholder:text-[#a3acba] disabled:cursor-not-allowed disabled:opacity-60 max-[520px]:h-[36px] max-[520px]:text-[13px]"
        />

        <div className="flex items-center justify-between gap-2">
          <button
            type="button"
            onClick={onAddContext}
            className="rounded px-1 py-0.5 text-[11.5px] text-[#8a94a4] transition-colors hover:text-ink"
          >
            + 添加上下文
          </button>
          <button
            type="submit"
            aria-label="发送消息"
            disabled={disabled || !connected || sending || !input.trim()}
            className="grid h-7 w-7 flex-none place-items-center rounded-[7px] bg-primary text-white shadow-[0_1px_2px_rgba(79,95,232,0.2)] transition-colors hover:bg-primary-strong disabled:opacity-40"
          >
            <ArrowUp size={14} strokeWidth={2} />
          </button>
        </div>
      </form>
    </section>
  );
}
