"use strict";

const $ = id => document.getElementById(id);
const STORAGE_KEY = "devpulse.workbench.v1";
const state = {
  workspace: "",
  saved: new Set(),
  hidden: new Set(),
  query: "",
  runs: [],
  sessions: [],
  workflows: [],
  opencode: null,
  selectedRun: null,
  selectedWorkflow: null,
  selectedTask: null,
  taskAuto: false,
  snapshot: null,
  detailKey: "",
  runRequest: 0,
  runView: "graph",
  taskTab: "result",
  selectedResult: null,
  taskLogCache: new Map(),
  logKey: "",
  closedWorkflows: new Set(),
  showAllRuns: new Set(),
  expandedRuns: new Set(),
  workflowSubmitting: false,
  chatId: "",
  chatEvents: [],
  chatAfter: 0,
  chatGeneration: 0,
  chatSending: false,
  chatError: "",
  chatContextTask: null,
  resultEntries: [],
  zoom: 1,
  zoomSet: false,
  detailWidth: null,
  detailExpanded: false,
  detailExpandRestore: null,
  pollBusy: false,
  toastTimer: 0,
};

const ICONS = {
  folder: '<svg class="folder" viewBox="0 0 18 18" fill="none" aria-hidden="true"><path d="M2 5.2c0-.7.5-1.2 1.2-1.2h3.2c.3 0 .6.1.8.3l1.4 1.3c.3.2.6.4.9.4h5.3c.7 0 1.2.5 1.2 1.2v6.3c0 .7-.5 1.2-1.2 1.2H3.2c-.7 0-1.2-.5-1.2-1.2V5.2Z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round"/></svg>',
  chat: '<svg class="chat-icon" viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="M2.5 3.5h11v7.2h-6l-2.8 2.2v-2.2H2.5V3.5Z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round"/></svg>',
  workflow: '<svg class="workflow-glyph" viewBox="0 0 18 18" fill="none" aria-hidden="true"><circle cx="4" cy="9" r="2" stroke="currentColor" stroke-width="1.2"/><circle cx="14" cy="4" r="2" stroke="currentColor" stroke-width="1.2"/><circle cx="14" cy="14" r="2" stroke="currentColor" stroke-width="1.2"/><path d="M6 8.2 12 4.8M6 9.8l6 3.4" stroke="currentColor" stroke-width="1.2" stroke-linecap="round"/></svg>',
  chevron: '<svg class="chev" viewBox="0 0 12 12" fill="none" aria-hidden="true"><path d="m4.5 3 3 3-3 3" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  check: '<svg class="run-icon" viewBox="0 0 14 14" fill="none" aria-hidden="true"><circle cx="7" cy="7" r="5.5" fill="#12b76a"/><path d="m4.4 7.1 1.7 1.7 3.5-3.7" stroke="#fff" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  fail: '<svg class="run-icon" viewBox="0 0 14 14" fill="none" aria-hidden="true"><circle cx="7" cy="7" r="5.5" fill="#f04438"/><path d="m4.8 4.8 4.4 4.4M9.2 4.8 4.8 9.2" stroke="#fff" stroke-width="1.3" stroke-linecap="round"/></svg>',
  wait: '<svg class="run-icon" viewBox="0 0 14 14" fill="none" aria-hidden="true"><circle cx="7" cy="7" r="5.5" fill="#aeb6c4"/><path d="M4 7h6" stroke="#fff" stroke-width="1.3" stroke-linecap="round"/></svg>',
  workflowDef: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><circle cx="4" cy="8" r="1.8" stroke="currentColor" stroke-width="1.1"/><circle cx="12" cy="4" r="1.8" stroke="currentColor" stroke-width="1.1"/><circle cx="12" cy="12" r="1.8" stroke="currentColor" stroke-width="1.1"/><path d="M5.6 7.2 10.5 4.8M5.6 8.8l4.9 2.4" stroke="currentColor" stroke-width="1.1"/></svg>',
  text: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="M3 3.5h10v9H3zM5 6h6M5 8.5h6M5 11h3" stroke="currentColor" stroke-width="1.1" stroke-linecap="round"/></svg>',
  json: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="M5.5 3.5c-1.4 0-1.5.8-1.5 2.2 0 1.2-.3 1.8-1.5 2.3 1.2.5 1.5 1.1 1.5 2.3 0 1.4.1 2.2 1.5 2.2M10.5 3.5c1.4 0 1.5.8 1.5 2.2 0 1.2.3 1.8 1.5 2.3-1.2.5-1.5 1.1-1.5 2.3 0 1.4-.1 2.2-1.5 2.2" stroke="currentColor" stroke-width="1.1" stroke-linecap="round"/></svg>',
  table: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><rect x="2.5" y="3" width="11" height="10" rx="1.5" stroke="currentColor"/><path d="M2.5 6.5h11M6.5 3v10M10.5 3v10" stroke="currentColor" stroke-width="1.1"/></svg>',
  image: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><rect x="2.5" y="3" width="11" height="10" rx="1.5" stroke="currentColor"/><circle cx="5.5" cy="6" r="1" fill="currentColor"/><path d="m3.5 11 3-3 2 2 1.5-1.5 2.5 2.5" stroke="currentColor" stroke-width="1.1" stroke-linejoin="round"/></svg>',
  play: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="m5.5 3.5 7 4.5-7 4.5v-9Z" fill="currentColor"/></svg>',
  history: '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="M2.8 8a5.2 5.2 0 1 0 1.5-3.7M2.8 2.8v3h3M8 4.8V8l2.2 1.3" stroke="currentColor" stroke-width="1.15" stroke-linecap="round" stroke-linejoin="round"/></svg>',
};
function icon(name, cls) {
  const t = document.createElement("template");
  t.innerHTML = ICONS[name] || ICONS.text;
  const node = t.content.firstElementChild;
  if (cls) node.classList.add(...cls.split(" ").filter(Boolean));
  return node;
}
const el = (tag, cls, text) => {
  const node = document.createElement(tag);
  if (cls) node.className = cls;
  if (text != null) node.textContent = text;
  return node;
};
const button = (cls, text, label) => {
  const node = el("button", cls, text);
  node.type = "button";
  if (label) node.setAttribute("aria-label", label);
  return node;
};

function readPrefs() {
  try {
    const data = JSON.parse(localStorage.getItem(STORAGE_KEY) || "{}");
    state.workspace = typeof data.workspace === "string" ? data.workspace : "";
    for (const value of data.saved || []) if (typeof value === "string" && value) state.saved.add(value);
    for (const value of data.hidden || []) if (typeof value === "string" && value) state.hidden.add(value);
    if (Number.isFinite(data.detailWidth)) state.detailWidth = data.detailWidth;
  } catch {
    // ignore malformed local preferences
  }
}
function savePrefs() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      workspace: state.workspace,
      saved: [...state.saved],
      hidden: [...state.hidden],
      detailWidth: state.detailWidth,
    }));
  } catch {
    // local preference storage is best-effort
  }
}

async function requestJson(path, options) {
  const response = await fetch(path, options);
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new Error(body?.error?.message || `请求失败（${response.status}）`);
  }
  if (response.status === 204) return null;
  if (response.status === 202) {
    const text = await response.text();
    return text ? JSON.parse(text) : null;
  }
  return response.json();
}
const get = path => requestJson(path, {headers: {"X-Devpulse-Client": "workbench"}});
const postJson = (path, body) => requestJson(path, {
  method: "POST",
  headers: {"Content-Type": "application/json", "X-Devpulse-Client": "workbench"},
  body: JSON.stringify(body),
});

function toast(message) {
  const node = $("toast");
  node.textContent = message;
  node.hidden = false;
  clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(() => { node.hidden = true; }, 3600);
}

function workspaceName(path) {
  return String(path || "").split(/[\\/]/).filter(Boolean).at(-1) || String(path || "");
}
function normalizePath(path) {
  return String(path || "").trim();
}
function runShortId(id) {
  const text = String(id || "");
  return text.length > 9 ? text.slice(-6) : text;
}
function runTime(run) {
  const value = Date.parse(run?.startedAt || run?.queuedAt || "");
  return Number.isFinite(value) ? value : -Infinity;
}
function runState(run) {
  return String(run?.state || "PENDING").toUpperCase();
}
function runClass(run) {
  const value = runState(run);
  return value === "SUCCESS" ? "success" : ["FAILED", "CANCELLED", "INTERRUPTED"].includes(value) ? "fail" : ["RUNNING", "PENDING", "READY"].includes(value) ? "running" : "wait";
}
function runIcon(run) {
  const kind = runClass(run);
  return icon(kind === "success" ? "check" : kind === "fail" ? "fail" : "wait");
}
function formatSeconds(seconds) {
  if (seconds == null || !Number.isFinite(seconds)) return "—";
  if (seconds < 60) return `${Math.round(seconds)} 秒`;
  const minutes = Math.floor(seconds / 60);
  const rest = Math.round(seconds % 60);
  return rest ? `${minutes} 分 ${String(rest).padStart(2, "0")} 秒` : `${minutes} 分`;
}
function shortSeconds(seconds) {
  if (seconds == null || !Number.isFinite(seconds)) return "—";
  if (seconds < 60) return `${Math.round(seconds)} s`;
  return `${Math.floor(seconds / 60)}m ${String(Math.round(seconds % 60)).padStart(2, "0")}s`;
}
function startSeconds(start, end) {
  const a = Date.parse(start || "");
  const b = end ? Date.parse(end) : Date.now();
  if (!Number.isFinite(a)) return null;
  return Math.max(0, ((Number.isFinite(b) ? b : Date.now()) - a) / 1000);
}
function taskSeconds(task) {
  if (!task || ["PENDING", "READY", "SKIPPED"].includes(String(task.state || "").toUpperCase())) return null;
  return startSeconds(task.startedAt, task.finishedAt);
}
function fullTime(value) {
  const date = new Date(value || "");
  if (!Number.isFinite(date.getTime())) return "—";
  const pad = n => String(n).padStart(2, "0");
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日 ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}
function clockTime(value) {
  const date = new Date(value || "");
  if (!Number.isFinite(date.getTime())) return "—";
  const pad = n => String(n).padStart(2, "0");
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}
function relativeTime(value) {
  const stamp = typeof value === "number" ? value : Date.parse(value || "");
  if (!Number.isFinite(stamp)) return "";
  const seconds = Math.max(0, (Date.now() - stamp) / 1000);
  if (seconds < 45) return "刚刚";
  if (seconds < 3600) return `${Math.max(1, Math.round(seconds / 60))} 分钟前`;
  if (seconds < 86400) return `${Math.round(seconds / 3600)} 小时前`;
  if (seconds < 86400 * 7) return `${Math.round(seconds / 86400)} 天前`;
  const date = new Date(stamp);
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日`;
}
function taskStateClass(value) {
  return String(value || "PENDING").toLowerCase();
}
function badgeFor(value) {
  const stateValue = String(value || "PENDING").toUpperCase();
  const cls = stateValue === "SUCCESS" ? "success" : ["FAILED", "INTERRUPTED", "CANCELLED"].includes(stateValue) ? "fail" : ["RUNNING", "PENDING", "READY"].includes(stateValue) ? "running" : "skipped";
  const node = el("span", "badge " + cls);
  if (cls === "fail") {
    const t = document.createElement("template");
    t.innerHTML = '<svg class="badge-icon" viewBox="0 0 14 14" fill="none" aria-hidden="true"><circle cx="7" cy="7" r="5.5" fill="#f04438"/><path d="m4.8 4.8 4.4 4.4M9.2 4.8 4.8 9.2" stroke="#fff" stroke-width="1.2" stroke-linecap="round"/></svg>';
    node.append(t.content.firstElementChild);
  }
  node.append(document.createTextNode({
    SUCCESS: "成功", FAILED: "失败", CANCELLED: "已取消", INTERRUPTED: "已中断",
    RUNNING: "运行中", PENDING: "等待中", READY: "就绪", SKIPPED: "已跳过",
  }[stateValue] || stateValue));
  return node;
}

function allWorkspaces() {
  const set = new Set();
  for (const value of state.saved) set.add(value);
  for (const item of state.runs) if (item.workspace) set.add(item.workspace);
  for (const session of state.sessions) if (session.workspace) set.add(session.workspace);
  if (state.workspace) set.add(state.workspace);
  return [...set].filter(value => value && !state.hidden.has(value)).sort((a, b) => workspaceName(a).localeCompare(workspaceName(b)) || a.localeCompare(b));
}
function filteredWorkspaces() {
  const query = state.query.trim().toLowerCase();
  return allWorkspaces().filter(path => !query || (path + " " + workspaceName(path)).toLowerCase().includes(query));
}
function ensureWorkspace() {
  const list = allWorkspaces();
  if (!state.workspace || !list.includes(state.workspace)) {
    state.workspace = list[0] || "";
    savePrefs();
  }
}

function renderWorkspaces() {
  const host = $("workspace-list");
  host.replaceChildren();
  const list = filteredWorkspaces();
  if (!list.length) {
    const empty = el("div", "wb-side-empty", state.query ? "没有匹配的工作区。" : "还没有工作区。点击右上角 + 添加一个本地目录。");
    host.append(empty);
    return;
  }
  for (const path of list) {
    const row = el("div", "tree-row workspace" + (path === state.workspace ? " selected" : ""));
    row.append(icon("folder"));
    const name = el("span", "tree-name", workspaceName(path));
    name.title = path;
    row.append(name);
    const more = button("icon-button row-more", "···", "管理工作区");
    more.onclick = event => {
      event.stopPropagation();
      openWorkspaceDialog();
    };
    row.append(more);
    row.onclick = () => {
      if (path !== state.workspace) selectWorkspace(path);
    };
    row.setAttribute("role", "button");
    row.tabIndex = 0;
    row.onkeydown = event => { if (event.key === "Enter" || event.key === " ") { event.preventDefault(); row.click(); } };
    host.append(row);
  }
}

async function selectWorkspace(path) {
  if (isNarrow()) closeDrawers();
  state.workspace = path;
  state.selectedRun = null;
  state.selectedTask = null;
  state.taskAuto = false;
  state.snapshot = null;
  state.detailKey = "";
  state.selectedWorkflow = null;
  state.selectedResult = null;
  state.chatId = "";
  state.chatEvents = [];
  state.chatError = "";
  state.chatContextTask = null;
  state.resultEntries = [];
  state.taskTab = "result";
  state.runView = "graph";
  state.zoomSet = false;
  const chatInput = $("chat-input");
  if (chatInput) chatInput.value = "";
  for (const tab of document.querySelectorAll("[data-run-view]")) {
    const selected = tab.dataset.runView === "graph";
    tab.classList.toggle("on", selected);
    tab.setAttribute("aria-selected", String(selected));
  }
  savePrefs();
  await loadWorkspaceData();
}

async function loadWorkspaceData() {
  await loadWorkflows();
  chooseChat();
  renderWorkspaces();
  renderChatList();
  renderChatTitle();
  await loadChatEvents(true);
  chooseRun();
  renderWorkflowList();
  if (state.selectedRun) await loadRunDetail(true);
  else clearRun();
}


/* ---------------- workflows and runs ---------------- */
async function loadWorkflows() {
  const workspace = state.workspace;
  state.workflows = [];
  if (!workspace) {
    state.selectedWorkflow = null;
    renderWorkflowList();
    return;
  }
  try {
    const data = await get(`/api/workflows?workspace=${encodeURIComponent(workspace)}`);
    if (workspace !== state.workspace) return;
    state.workflows = Array.isArray(data?.workflows) ? data.workflows : [];
  } catch (error) {
    if (workspace === state.workspace) {
      state.workflows = [];
      renderWorkflowList();
      if (!state.runs.some(item => item.workspace === workspace)) toast(error.message || String(error));
    }
  }
  renderWorkflowList();
}

function workflowGroups() {
  const groups = new Map();
  for (const definition of state.workflows) {
    groups.set(definition.id, {
      id: definition.id,
      source: definition.source || "project",
      path: definition.path || "",
      runs: [],
    });
  }
  for (const item of state.runs) {
    if (item.workspace !== state.workspace) continue;
    const run = item.run;
    const key = run.workflowId || run.target || run.id;
    if (!groups.has(key)) {
      groups.set(key, {id: key, source: "project", path: run.workflowPath || "", runs: []});
    }
    groups.get(key).runs.push(run);
  }
  for (const group of groups.values()) {
    group.runs.sort((a, b) => runTime(b) - runTime(a));
  }
  const query = state.query.trim().toLowerCase();
  return [...groups.values()]
    .filter(group => !query
      || group.id.toLowerCase().includes(query)
      || group.runs.some(run => `${run.target} ${run.id} ${run.state}`.toLowerCase().includes(query)))
    .sort((a, b) => {
      const aTime = a.runs[0] ? runTime(a.runs[0]) : -Infinity;
      const bTime = b.runs[0] ? runTime(b.runs[0]) : -Infinity;
      return bTime - aTime || a.id.localeCompare(b.id);
    });
}

function currentWorkflow() {
  if (!state.selectedWorkflow) return null;
  return workflowGroups().find(group => group.id === state.selectedWorkflow) || null;
}
function workflowDefinition(id) {
  return state.workflows.find(item => item.id === id) || null;
}

function chooseWorkflow() {
  const groups = workflowGroups();
  if (!groups.some(group => group.id === state.selectedWorkflow)) {
    const withRuns = groups.find(group => group.runs.length);
    state.selectedWorkflow = (withRuns || groups[0] || {}).id || null;
  }
}

function chooseRun() {
  chooseWorkflow();
  const workflow = currentWorkflow();
  const runs = workflow?.runs || [];
  if (!state.selectedRun || !runs.some(run => run.id === state.selectedRun)) {
    state.selectedRun = runs[0]?.id || null;
  }
}

function renderWorkflowList() {
  const host = $("workflow-list");
  host.replaceChildren();
  const groups = workflowGroups();
  if (!state.workspace) {
    host.append(el("div", "wb-side-empty", "选择一个工作区后查看工作流。"));
    return;
  }
  if (!groups.length) {
    host.append(el("div", "wb-side-empty", state.query ? "没有匹配的工作流。" : "这个工作区还没有工作流。"));
  }
  for (const group of groups) {
    const open = group.id === state.selectedWorkflow;
    const row = el("button", "workflow-row" + (open ? " open" : ""));
    row.type = "button";
    row.setAttribute("aria-expanded", String(open));
    const chevron = icon("chevron");
    if (open) chevron.classList.add("open");
    row.append(chevron, icon("workflow"));
    row.append(el("strong", null, group.id));
    const failed = group.runs.some(run => ["FAILED", "CANCELLED", "INTERRUPTED"].includes(runState(run)));
    const running = group.runs.some(run => ["RUNNING", "READY", "PENDING"].includes(runState(run)));
    if (failed || running) {
      const status = el("span", "wf-state " + (failed ? "failed" : "running"));
      status.textContent = failed ? "1 失败" : "运行中";
      row.append(status);
    }
    row.onclick = () => {
      state.selectedWorkflow = group.id;
      if (group.runs.length && !group.runs.some(run => run.id === state.selectedRun)) {
        state.selectedRun = group.runs[0].id;
        state.selectedTask = null;
        state.taskAuto = false;
        state.zoomSet = false;
        loadRunDetail(true);
      } else if (!group.runs.length) {
        state.selectedRun = null;
        clearRun();
      }
      renderWorkflowList();
      syncDrawerAfterSelect();
    };
    host.append(row);
    if (!open) continue;
    if (!group.runs.length) {
      host.append(el("div", "wb-side-empty", "还没有运行记录。点击右上角「运行工作流」开始。"));
      continue;
    }
    const runList = el("div", "run-list");
    const visible = state.showAllRuns.has(group.id) ? group.runs : group.runs.slice(0, 3);
    for (const run of visible) {
      const runRow = el("button", "run-row" + (run.id === state.selectedRun ? " selected" : ""));
      runRow.type = "button";
      runRow.setAttribute("aria-current", run.id === state.selectedRun ? "page" : "false");
      runRow.title = `${run.target || ""} · ${run.id}`;
      runRow.append(runIcon(run));
      runRow.append(el("span", "run-label", "#" + runShortId(run.id)));
      runRow.append(el("span", "run-date", relativeTime(run.startedAt || run.queuedAt)));
      runRow.onclick = () => {
        if (run.id === state.selectedRun) return;
        state.selectedRun = run.id;
        state.selectedTask = null;
        state.taskAuto = false;
        state.selectedResult = null;
        state.resultEntries = [];
        state.zoomSet = false;
        renderWorkflowList();
        syncDrawerAfterSelect();
        loadRunDetail(true);
      };
      runList.append(runRow);
    }
    if (group.runs.length > 3) {
      const all = button("view-all", state.showAllRuns.has(group.id) ? "收起运行记录" : `查看全部 ${group.runs.length} 次运行 ›`);
      all.onclick = () => {
        if (state.showAllRuns.has(group.id)) state.showAllRuns.delete(group.id);
        else state.showAllRuns.add(group.id);
        renderWorkflowList();
      };
      runList.append(all);
    }
    host.append(runList);
  }
}

function ensureSelection() {
  if (!state.workspace) return;
  chooseWorkflow();
  chooseRun();
  if (!state.chatId || !state.sessions.some(session => session.id === state.chatId && session.workspace === state.workspace)) {
    chooseChat();
  }
}

async function selectRunAndRender(id) {
  const item = state.runs.find(candidate => candidate.run.id === id);
  if (!item) return;
  state.workspace = item.workspace;
  state.selectedRun = id;
  state.selectedTask = null;
  state.taskAuto = false;
  state.selectedResult = null;
  state.snapshot = null;
  state.detailKey = "";
  state.zoomSet = false;
  savePrefs();
  chooseWorkflow();
  renderWorkflowsAndChats();
  await loadRunDetail(true);
}

function clearRun() {
  state.snapshot = null;
  state.detailKey = "";
  state.selectedTask = null;
  state.resultEntries = [];
  state.selectedResult = null;
  $("run-title").textContent = "选择一个运行";
  $("run-meta").replaceChildren();
  $("run-history").replaceChildren();
  $("run-tabs").hidden = true;
  $("run-counts").replaceChildren();
  $("dag-empty").hidden = false;
  $("graph-panel").hidden = true;
  $("timeline-panel").hidden = true;
  $("tasks-panel").hidden = true;
  $("zoom-controls").hidden = true;
  $("view-definition").disabled = true;
  $("run-workflow").disabled = true;
  $("breadcrumbs").replaceChildren(el("span", "crumb", "devpulse"));
  renderTask(null);
  renderChatContext();
}

function renderWorkflowsAndChats() {
  renderWorkspaces();
  renderWorkflowList();
  renderChatList();
}

function setRunView(view) {
  if (!["graph", "timeline", "tasks"].includes(view)) return;
  state.runView = view;
  for (const tab of document.querySelectorAll("[data-run-view]")) {
    const selected = tab.dataset.runView === view;
    tab.classList.toggle("on", selected);
    tab.setAttribute("aria-selected", String(selected));
  }
  renderRunViews();
}

function renderRunViews() {
  if (!state.snapshot) {
    $("dag-empty").hidden = false;
    $("graph-panel").hidden = true;
    $("timeline-panel").hidden = true;
    $("tasks-panel").hidden = true;
    $("zoom-controls").hidden = true;
    return;
  }
  $("dag-empty").hidden = true;
  const view = state.runView;
  $("graph-panel").hidden = view !== "graph";
  $("timeline-panel").hidden = view !== "timeline";
  $("tasks-panel").hidden = view !== "tasks";
  $("zoom-controls").hidden = view !== "graph";
  if (view === "graph") renderGraph();
  else if (view === "timeline") renderTimeline();
  else renderTaskTable();
}

function renderRunHeader() {
  const snapshot = state.snapshot;
  const run = snapshot || state.runs.find(item => item.run.id === state.selectedRun)?.run || null;
  if (!run) return;
  const title = $("run-title");
  title.replaceChildren(document.createTextNode("运行 "), el("span", "id", "#" + runShortId(run.id)));
  const caret = el("span", "run-caret");
  caret.innerHTML = '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="m4.5 6.2 3.5 3.6 3.5-3.6" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  title.append(caret, badgeFor(runState(run)));
  const meta = $("run-meta");
  meta.replaceChildren();
  const tasks = snapshot?.tasks || [];
  meta.append(el("span", null, run.startedAt ? fullTime(run.startedAt) : "尚未开始"));
  if (run.finishedAt && run.startedAt) {
    meta.append(el("span", null, "·"));
    const duration = el("span", "duration");
    const t = document.createElement("template");
    t.innerHTML = '<svg class="clock" viewBox="0 0 16 16" fill="none" aria-hidden="true"><circle cx="8" cy="8" r="5.4" stroke="currentColor" stroke-width="1.2"/><path d="M8 4.8V8l2.2 1.4" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round"/></svg>';
    duration.append(t.content.firstElementChild, document.createTextNode(formatSeconds(startSeconds(run.startedAt, run.finishedAt))));
    meta.append(duration);
  }
  meta.append(el("span", null, "·"));
  meta.append(el("span", null, `${tasks.length} 个任务`));
  const crumbs = $("breadcrumbs");
  crumbs.replaceChildren();
  if (state.workspace) {
    const ws = el("span", "crumb", workspaceName(state.workspace));
    ws.prepend(icon("folder"));
    crumbs.append(ws);
  }
  if (state.selectedWorkflow) {
    crumbs.append(el("span", "sep", "›"));
    const wf = el("span", "crumb");
    wf.append(icon("workflowDef"), el("strong", null, state.selectedWorkflow));
    crumbs.append(wf);
  }
  if (run.target && run.target !== state.selectedWorkflow) {
    crumbs.append(el("span", "sep", "›"));
    crumbs.append(el("span", "crumb", run.target));
  }
  let failed = 0, running = 0, skipped = 0, success = 0;
  for (const task of tasks) {
    const value = String(task.state || "PENDING").toUpperCase();
    if (value === "SUCCESS") success++;
    else if (["FAILED", "CANCELLED", "INTERRUPTED"].includes(value)) failed++;
    else if (["RUNNING", "READY", "PENDING"].includes(value)) running++;
    else if (value === "SKIPPED") skipped++;
  }
  const counts = $("run-counts");
  counts.replaceChildren(
    countItem("success", success, "成功"),
    countItem("fail", failed, "失败"),
    countItem("wait", skipped, "跳过")
  );
  renderRunHistory();
  const def = state.selectedWorkflow ? workflowDefinition(state.selectedWorkflow) : null;
  $("view-definition").disabled = !def;
  updateRunWorkflowButton();
}

function countItem(kind, count, label) {
  const node = el("span");
  const iconName = kind === "success" ? "check" : kind === "fail" ? "fail" : "wait";
  node.append(icon(iconName), document.createTextNode(`${count} ${label}`));
  return node;
}

function renderRunHistory() {
  const host = $("run-history");
  host.replaceChildren();
  const runs = state.runs.filter(item => item.workspace === state.workspace).map(item => item.run).sort((a, b) => runTime(a) - runTime(b)).slice(-16);
  if (!runs.length) return;
  const durations = runs.map(run => startSeconds(run.startedAt, run.finishedAt) || 0);
  const max = Math.max(1, ...durations);
  const hist = el("div", "hist");
  hist.setAttribute("aria-hidden", "true");
  runs.forEach((run, index) => {
    const bar = el("i");
    bar.style.height = `${Math.round(14 + (Math.min(max, durations[index] || 1) / max) * 22)}px`;
    if (["FAILED", "CANCELLED", "INTERRUPTED"].includes(runState(run))) bar.classList.add("red");
    if (index === runs.length - 1) bar.classList.add("last");
    hist.append(bar);
  });
  const link = button("history-link");
  link.append(icon("history"), el("span", null, "运行历史"));
  link.onclick = () => {
    const group = currentWorkflow();
    if (!group?.runs?.length) {
      toast("这个工作流还没有运行记录。");
      return;
    }
    state.showAllRuns.add(group.id);
    renderWorkflowList();
    const runList = document.querySelector("#workflow-list .run-list");
    runList?.scrollIntoView({block: "nearest", behavior: "smooth"});
  };
  host.append(hist, link);
}

function runnableWorkflow() {
  const def = state.selectedWorkflow ? workflowDefinition(state.selectedWorkflow) : null;
  if (def) return {source: def.source || "project", name: def.id};
  const run = state.runs.find(item => item.run.id === state.selectedRun)?.run || state.snapshot;
  if (run?.workflowPath) return {source: "path", name: run.workflowPath};
  return null;
}

function updateRunWorkflowButton() {
  const buttonNode = $("run-workflow");
  buttonNode.disabled = state.workflowSubmitting || !runnableWorkflow() || !state.workspace;
  buttonNode.lastChild && (buttonNode.lastChild.textContent = state.workflowSubmitting ? "提交中…" : "运行工作流");
}

async function submitWorkflow() {
  const workflow = runnableWorkflow();
  if (!workflow || !state.workspace || state.workflowSubmitting) return;
  state.workflowSubmitting = true;
  updateRunWorkflowButton();
  try {
    const result = await postJson("/api/runs", {
      execution: {directory: state.workspace},
      workflow,
    });
    if (result?.runId) {
      await refreshRuns();
      await selectRunAndRender(result.runId);
      toast("已提交运行");
    } else {
      toast("服务端没有返回运行 ID，请检查运行历史。");
    }
  } catch (error) {
    toast(error.message || String(error));
  } finally {
    state.workflowSubmitting = false;
    updateRunWorkflowButton();
  }
}

async function showDefinition() {
  const def = state.selectedWorkflow ? workflowDefinition(state.selectedWorkflow) : null;
  if (!def || !state.workspace) return;
  const title = $("definition-title");
  const meta = $("definition-meta");
  const code = $("definition-code");
  title.textContent = def.id;
  meta.textContent = `${def.source} · ${def.path || "workflow"}`;
  code.textContent = "加载中…";
  $("definition-dialog").showModal();
  try {
    const data = await get(`/api/workflows/${encodeURIComponent(def.id)}?workspace=${encodeURIComponent(state.workspace)}&source=${encodeURIComponent(def.source || "auto")}`);
    code.textContent = data?.workflow?.content || "这个工作流没有可显示的内容。";
  } catch (error) {
    code.textContent = "加载失败：" + (error.message || String(error));
  }
}

function selectTask(name) {
  if (!state.snapshot?.tasks?.some(task => task.name === name)) return;
  state.selectedTask = name;
  state.taskAuto = false;
  state.selectedResult = null;
  state.resultEntries = [];
  state.chatContextTask = null;
  state.chatError = "";
  state.taskLogCache.delete(`${state.selectedRun}:${name}`);
  renderRunViews();
  renderTask(state.snapshot.tasks.find(task => task.name === name));
  renderChatContext();
  openDetail();
}

async function loadRunDetail(force = false) {
  const runId = state.selectedRun;
  if (!runId) { clearRun(); return; }
  const request = ++state.runRequest;
  const key = `${runId}`;
  try {
    const observed = await get(`/api/runs/${encodeURIComponent(runId)}`);
    if (request !== state.runRequest || runId !== state.selectedRun || state.workspace !== state.runs.find(item => item.run.id === runId)?.workspace) return;
    const nextKey = JSON.stringify(observed);
    if (!force && nextKey === state.detailKey) return;
    state.detailKey = nextKey;
    state.snapshot = observed.snapshot;
    const tasks = state.snapshot?.tasks || [];
    const failed = tasks.find(task => ["FAILED", "CANCELLED", "INTERRUPTED"].includes(String(task.state || "").toUpperCase()));
    if (!state.selectedTask || !tasks.some(task => task.name === state.selectedTask)) {
      state.selectedTask = (failed || tasks[0])?.name || null;
      state.taskAuto = true;
    } else if (state.taskAuto && failed && state.selectedTask !== failed.name) {
      state.selectedTask = failed.name;
    }
    if (state.taskAuto && failed && state.selectedTask === failed.name) state.taskTab = "result";
    $("run-tabs").hidden = false;
    renderRunHeader();
    renderRunViews();
    renderTask(state.selectedTask ? tasks.find(task => task.name === state.selectedTask) : null);
    renderChatContext();
  } catch (error) {
    if (request === state.runRequest && runId === state.selectedRun) {
      toast(error.message || String(error));
      clearRun();
    }
  }
}

/* ---------------- run graph / timeline / tasks ---------------- */
const NODE_W = 156;
const NODE_H = 64;

function graphLayout(tasks) {
  const byName = new Map(tasks.map(task => [task.name, task]));
  const depth = new Map();
  const visiting = new Set();
  const calc = name => {
    if (depth.has(name)) return depth.get(name);
    if (visiting.has(name)) return 0;
    visiting.add(name);
    const task = byName.get(name);
    let value = 0;
    for (const dep of task?.needs || []) {
      if (byName.has(dep)) value = Math.max(value, calc(dep) + 1);
    }
    visiting.delete(name);
    depth.set(name, value);
    return value;
  };
  tasks.forEach(task => calc(task.name));
  const columns = new Map();
  const order = tasks.map((task, index) => ({task, index})).sort((a, b) => depth.get(a.task.name) - depth.get(b.task.name) || a.index - b.index);
  for (const {task} of order) {
    const column = depth.get(task.name) || 0;
    if (!columns.has(column)) columns.set(column, []);
    columns.get(column).push(task);
  }
  const positions = new Map();
  const xGap = 206;
  const yGap = 104;
  let maxX = NODE_W;
  let maxY = NODE_H;
  for (const [column, entries] of columns) {
    entries.forEach((task, row) => {
      const x = column * xGap;
      const y = row * yGap;
      positions.set(task.name, {x, y});
      maxX = Math.max(maxX, x + NODE_W);
      maxY = Math.max(maxY, y + NODE_H);
    });
  }
  return {positions, width: Math.max(520, maxX + 20), height: Math.max(210, maxY + 20)};
}

function graphNodeState(task) {
  const value = String(task.state || "PENDING").toUpperCase();
  if (["FAILED", "CANCELLED", "INTERRUPTED"].includes(value)) return "fail";
  if (value === "SUCCESS") return "ok";
  if (["RUNNING", "READY"].includes(value)) return "running";
  if (value === "SKIPPED") return "blocked";
  return "pending";
}

function graphNodeIcon(kind) {
  if (kind === "ok") {
    return '<strong class="node-status ok"><svg viewBox="0 0 12 12" fill="none" aria-hidden="true"><path d="m2.4 6.1 2.2 2.2 4.9-5.1" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/></svg></strong>';
  }
  if (kind === "fail") {
    return '<strong class="node-status fail"><svg viewBox="0 0 12 12" fill="none" aria-hidden="true"><path d="m3.2 3.2 5.6 5.6M8.8 3.2 3.2 8.8" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/></svg></strong>';
  }
  if (kind === "running") {
    return '<strong class="node-status running"><svg viewBox="0 0 12 12" fill="none" aria-hidden="true"><circle cx="6" cy="6" r="2.2" fill="currentColor"/></svg></strong>';
  }
  return '<strong class="node-status ' + (kind === "blocked" ? "blocked" : "pending") + '"><svg viewBox="0 0 12 12" fill="none" aria-hidden="true"><path d="M2.5 6h7" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg></strong>';
}

function graphNodeMeta(task) {
  const action = task.action || "task";
  const seconds = taskSeconds(task);
  return `${action}${seconds == null ? "" : ` · ${shortSeconds(seconds)}`}`;
}

function applyZoom() {
  const board = $("dag-board");
  if (board) {
    if (CSS.supports("zoom", "1")) {
      board.style.zoom = state.zoom;
      board.style.transform = "none";
    } else {
      board.style.transform = `scale(${state.zoom})`;
      board.style.transformOrigin = "top left";
    }
  }
  const value = $("zoom-value");
  if (value) value.textContent = `${Math.round(state.zoom * 100)}%`;
}

function fitGraph() {
  const zone = $("dag-zone");
  const board = $("dag-board");
  if (!zone || !board) return;
  const width = parseFloat(board.style.width) || board.offsetWidth || 520;
  const height = parseFloat(board.style.height) || board.offsetHeight || 210;
  const fit = Math.min(1.15, (zone.clientWidth - 40) / width, (zone.clientHeight - 60) / height);
  state.zoom = Math.max(0.6, Math.min(1.15, fit));
  applyZoom();
}

function refitGraph() {
  requestAnimationFrame(() => {
    if (state.runView === "graph" && state.snapshot) fitGraph();
  });
}

function renderGraph() {
  const board = $("dag-board");
  const tasks = state.snapshot?.tasks || [];
  board.replaceChildren();
  const layout = graphLayout(tasks);
  board.style.width = `${layout.width}px`;
  board.style.height = `${layout.height}px`;
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("class", "dag-edges");
  svg.setAttribute("viewBox", `0 0 ${layout.width} ${layout.height}`);
  svg.setAttribute("aria-hidden", "true");
  svg.innerHTML = '<defs><marker id="wb-arrow" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0 0 8 4 0 8" fill="#c8cfdb"/></marker><marker id="wb-arrow-red" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0 0 8 4 0 8" fill="#f1a8a0"/></marker></defs>';
  for (const task of tasks) {
    const to = layout.positions.get(task.name);
    if (!to) continue;
    for (const dep of task.needs || []) {
      const from = layout.positions.get(dep);
      if (!from) continue;
      const x1 = from.x + NODE_W;
      const y1 = from.y + NODE_H / 2;
      const x2 = to.x;
      const y2 = to.y + NODE_H / 2;
      const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
      const mid = Math.max(28, (x2 - x1) / 2);
      path.setAttribute("d", `M${x1} ${y1} C${x1 + mid} ${y1}, ${x2 - mid} ${y2}, ${x2} ${y2}`);
      const blocked = String(task.state || "").toUpperCase() === "SKIPPED";
      if (blocked) path.setAttribute("class", "is-blocked");
      path.setAttribute("marker-end", blocked ? "url(#wb-arrow-red)" : "url(#wb-arrow)");
      svg.append(path);
    }
  }
  board.append(svg);
  for (const task of tasks) {
    const pos = layout.positions.get(task.name);
    if (!pos) continue;
    const kind = graphNodeState(task);
    const node = el("button", "dag-node" + (task.name === state.selectedTask ? " selected" : "") + (kind === "fail" ? " failed" : kind === "blocked" ? " skipped" : kind === "pending" ? " pending" : ""));
    node.type = "button";
    node.dataset.task = task.name;
    node.style.left = `${pos.x}px`;
    node.style.top = `${pos.y}px`;
    node.title = [task.name, task.action, task.state].filter(Boolean).join(" · ");
    node.innerHTML = graphNodeIcon(kind);
    const copy = el("span", "node-copy");
    copy.append(el("span", "node-name", task.name));
    copy.append(el("span", "node-meta", graphNodeMeta(task)));
    node.append(copy);
    node.onclick = () => selectTask(task.name);
    board.append(node);
  }
  if (!state.zoomSet) {
    state.zoomSet = true;
    requestAnimationFrame(fitGraph);
  } else {
    applyZoom();
  }
}

function renderTimeline() {
  const host = $("timeline-panel");
  host.replaceChildren();
  const tasks = state.snapshot?.tasks || [];
  if (!tasks.length) {
    host.append(el("div", "wb-empty", "这个运行还没有任务。"));
    return;
  }
  const run = state.snapshot || {};
  const starts = tasks.map(task => Date.parse(task.startedAt || "")).filter(Number.isFinite);
  const base = Date.parse(run.startedAt || "") || (starts.length ? Math.min(...starts) : Date.now());
  const end = run.finishedAt ? Date.parse(run.finishedAt) : Date.now();
  const span = Math.max(1000, end - base);
  const head = el("div", "wb-tl-head");
  head.append(el("span", null, "任务"), el("span", null, "执行时间"), el("span", null, "耗时"));
  host.append(head);
  for (const task of tasks) {
    const row = el("div", "wb-tl-row" + (task.name === state.selectedTask ? " selected" : ""));
    const label = el("div", "wb-tl-label");
    const dot = el("span", "wb-tl-dot " + taskStateClass(task.state));
    label.append(dot, el("strong", null, task.name));
    const track = el("div", "wb-tl-track");
    const start = Date.parse(task.startedAt || "");
    if (Number.isFinite(start)) {
      const finish = task.finishedAt ? Date.parse(task.finishedAt) : Date.now();
      const left = Math.max(0, Math.min(100, ((start - base) / span) * 100));
      const right = Math.max(left + 0.6, Math.min(100, ((finish - base) / span) * 100));
      const bar = el("span", "wb-tl-bar " + taskStateClass(task.state));
      bar.style.left = `${left}%`;
      bar.style.width = `${Math.max(0.6, right - left)}%`;
      bar.title = `${task.name} · ${formatSeconds(taskSeconds(task))}`;
      track.append(bar);
    } else {
      track.append(el("span", null, task.state === "SKIPPED" ? "跳过" : "等待"));
    }
    const time = el("span", "wb-tl-time", taskSeconds(task) == null ? "—" : shortSeconds(taskSeconds(task)));
    row.append(label, track, time);
    row.onclick = () => selectTask(task.name);
    host.append(row);
  }
}

function renderTaskTable() {
  const host = $("tasks-panel");
  host.replaceChildren();
  const tasks = state.snapshot?.tasks || [];
  if (!tasks.length) {
    host.append(el("div", "wb-empty", "这个运行还没有任务。"));
    return;
  }
  const table = el("table", "wb-task-table");
  const head = el("thead");
  const headRow = el("tr");
  for (const label of ["任务", "状态", "动作", "尝试", "耗时", "退出码", "依赖"]) headRow.append(el("th", null, label));
  head.append(headRow);
  const body = el("tbody");
  for (const task of tasks) {
    const row = el("tr", task.name === state.selectedTask ? "selected" : "");
    const stateValue = String(task.state || "PENDING").toUpperCase();
    row.append(el("td", null, task.name));
    const stateCell = el("td");
    const badge = el("span", "wb-state " + taskStateClass(task.state));
    badge.append(document.createTextNode({
      SUCCESS: "成功", FAILED: "失败", CANCELLED: "已取消", INTERRUPTED: "已中断",
      RUNNING: "运行中", PENDING: "等待中", READY: "就绪", SKIPPED: "已跳过",
    }[stateValue] || stateValue));
    stateCell.append(badge);
    row.append(stateCell, el("td", null, task.action || "—"), el("td", null, String(task.attempts ?? 0)), el("td", null, taskSeconds(task) == null ? "—" : shortSeconds(taskSeconds(task))), el("td", null, task.exitCode == null ? "—" : String(task.exitCode)));
    const needs = el("td");
    if ((task.needs || []).length) for (const dep of task.needs) needs.append(el("span", "wb-need", dep));
    else needs.append(document.createTextNode("—"));
    row.append(needs);
    row.onclick = () => selectTask(task.name);
    body.append(row);
  }
  table.append(head, body);
  host.append(table);
}

/* ---------------- task detail and results ---------------- */
function resultEntriesFor(task) {
  if (!task) return [];
  const result = task.result || {};
  const entries = [];
  let index = 0;
  const add = entry => entries.push({key: `r${index++}`, ...entry});
  if (Array.isArray(result.artifacts)) {
    for (const artifact of result.artifacts) {
      if (!artifact || !artifact.kind) continue;
      const kind = String(artifact.kind).toLowerCase();
      add({
        kind,
        title: artifact.name || artifact.title || artifact.filename || `artifact.${kind}`,
        subtitle: artifact.subtitle || artifact.description || (kind === "screenshot" ? "系统截图" : kind === "table" ? "数据库查询" : kind === "json" ? "结构化响应" : "结果"),
        text: artifact.text ?? (artifact.data != null ? JSON.stringify(artifact.data, null, 2) : ""),
        data: artifact.data,
        url: artifact.url || "",
        columns: artifact.columns || [],
        rows: artifact.rows || [],
      });
    }
  }
  const outputs = result.outputs && Object.keys(result.outputs).length ? result.outputs : null;
  if (outputs) add({
    kind: "json",
    title: "outputs.json",
    subtitle: `任务输出 · ${Object.keys(outputs).length} 项`,
    text: JSON.stringify(outputs, null, 2),
    data: outputs,
  });
  if (result.stdout) add({
    kind: "text",
    title: "stdout",
    subtitle: `标准输出 · ${String(result.stdout).split("\n").length} 行`,
    text: result.stdout,
  });
  if (result.stderr) add({
    kind: "text",
    title: "stderr",
    subtitle: `错误输出 · ${String(result.stderr).split("\n").length} 行`,
    text: result.stderr,
  });
  if (Array.isArray(result.results) && result.results.length) add({
    kind: "json",
    title: "loop-results.json",
    subtitle: `循环结果 · ${result.results.length} 项`,
    text: JSON.stringify(result.results.map(item => ({
      item: item.item, outcome: item.outcome, attempts: item.attempts,
      rc: item.rc, skipReason: item.skipReason, outputs: item.outputs,
    })), null, 2),
  });
  if (!entries.length && task.error) add({
    kind: "text",
    title: "error",
    subtitle: "任务错误",
    text: task.error,
  });
  return entries;
}

function renderTask(task) {
  if (!task) {
    $("detail-empty").hidden = false;
    $("detail-content").hidden = true;
    $("detail-actions").hidden = true;
    return;
  }
  $("detail-empty").hidden = true;
  $("detail-content").hidden = false;
  $("detail-actions").hidden = false;
  const run = state.snapshot || {};
  $("task-title").textContent = task.name;
  $("task-badge").replaceChildren(badgeFor(task.state));
  const times = task.startedAt ? `${clockTime(task.startedAt)}${task.finishedAt ? " - " + clockTime(task.finishedAt) : " - 运行中"}` : "尚未开始";
  $("task-sub").textContent = `${state.selectedWorkflow || run.workflowId || "run"} / #${runShortId(state.selectedRun || run.id)} · ${times}`;
  const metrics = $("task-metrics");
  metrics.replaceChildren(
    metric("用时", shortSeconds(taskSeconds(task))),
    metric("尝试次数", String(task.attempts ?? 0)),
    metric("退出码", task.exitCode == null ? "—" : String(task.exitCode), task.exitCode != null && task.exitCode !== 0)
  );
  state.resultEntries = resultEntriesFor(task);
  if (!state.resultEntries.some(entry => entry.key === state.selectedResult)) state.selectedResult = state.resultEntries[0]?.key || null;
  if (!state.resultEntries.length && state.taskTab === "result") state.taskTab = "details";
  $("result-count").textContent = String(state.resultEntries.length);
  renderTaskTabs();
  renderTaskDetails(task);
  renderResultList();
  renderTaskResultPreview();
  if (state.taskTab === "log") loadTaskLog();
}

function metric(label, value, red = false) {
  const cell = el("div", "metric");
  cell.append(el("span", null, label), el("b", red ? "red" : null, value));
  return cell;
}

function renderTaskTabs() {
  for (const tab of document.querySelectorAll("[data-task-tab]")) {
    const selected = tab.dataset.taskTab === state.taskTab;
    tab.classList.toggle("on", selected);
    tab.setAttribute("aria-selected", String(selected));
  }
  $("task-details-panel").hidden = state.taskTab !== "details";
  $("task-result-panel").hidden = state.taskTab !== "result";
  $("task-log-panel").hidden = state.taskTab !== "log";
}

function renderTaskDetails(task) {
  const facts = $("task-facts");
  facts.replaceChildren();
  const add = (label, value, strong = false) => {
    facts.append(el("dt", null, label), el("dd", strong ? "wb-strong" : null, value == null || value === "" ? "—" : String(value)));
  };
  add("任务", task.name, true);
  add("动作", (task.action || "—") + (task.outcome ? ` · ${task.outcome}` : ""), true);
  add("状态", task.state || "—", true);
  add("开始时间", task.startedAt ? fullTime(task.startedAt) : "—", true);
  add("结束时间", task.finishedAt ? fullTime(task.finishedAt) : "—", true);
  add("尝试次数", task.attempts ?? 0);
  add("退出码", task.exitCode == null ? "—" : task.exitCode);
  if (task.skipReason) add("跳过原因", task.skipReason, true);
  if (task.error) add("错误", task.error);
  const outputs = Object.entries(task.result?.outputs || task.outputs || {});
  if (outputs.length) add("Outputs", outputs.map(([key, value]) => `${key} = ${value}`).join("\n"), true);
}

function resultGlyph(kind) {
  const map = {text: "text", json: "json", table: "table", screenshot: "image", image: "image"};
  const glyph = el("span", "result-glyph " + (map[kind] || "text"));
  glyph.append(icon(map[kind] || "text"));
  return glyph;
}

function renderResultList() {
  const host = $("result-list");
  host.replaceChildren();
  const list = state.resultEntries;
  $("result-empty").hidden = list.length > 0;
  $("result-preview-wrap").hidden = !list.length;
  for (const entry of list) {
    const selected = entry.key === state.selectedResult;
    const row = el("button", "result-item" + (selected ? " selected" : ""));
    row.type = "button";
    row.setAttribute("role", "listitem");
    row.append(resultGlyph(entry.kind));
    const copy = el("span", "result-copy");
    copy.append(el("strong", null, entry.title), el("span", null, entry.subtitle));
    row.append(copy);
    const stateIcon = el("span", "result-state");
    stateIcon.innerHTML = selected
      ? '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="m3.2 8.2 2.9 3 6.7-7" stroke="#4f5fe8" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/></svg>'
      : '<svg viewBox="0 0 10 16" fill="none" aria-hidden="true"><path d="m3 3 5 5-5 5" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round"/></svg>';
    row.append(stateIcon);
    row.onclick = () => {
      state.selectedResult = entry.key;
      renderResultList();
      renderTaskResultPreview();
    };
    host.append(row);
  }
}

function renderTaskResultPreview() {
  const entry = state.resultEntries.find(item => item.key === state.selectedResult);
  const host = $("result-preview");
  host.replaceChildren();
  if (!entry) return;
  $("result-preview-title").textContent = entry.kind === "screenshot" || entry.kind === "image" ? "截图预览" : entry.kind === "json" ? "响应预览" : entry.kind === "table" ? "查询预览" : "结果预览";
  if (entry.kind === "screenshot" || entry.kind === "image") {
    if (entry.url) {
      const image = el("img");
      image.src = entry.url;
      image.alt = entry.title;
      image.style.width = "100%";
      image.style.display = "block";
      host.append(image);
    } else {
      host.append(el("div", "wb-empty", "这个结果没有可用的图片地址。"));
    }
  } else if (entry.kind === "table") {
    const table = el("table", "table-view");
    const head = el("thead");
    const headRow = el("tr");
    for (const column of entry.columns) headRow.append(el("th", null, column));
    head.append(headRow);
    const body = el("tbody");
    for (const row of entry.rows) {
      const tr = el("tr");
      for (const cell of row) tr.append(el("td", null, cell == null ? "—" : String(cell)));
      body.append(tr);
    }
    table.append(head, body);
    host.append(table);
  } else {
    const pre = el("pre", entry.kind === "json" ? "wb-result-json" : "wb-result-text", entry.text || "No output captured.");
    host.append(pre);
  }
  host.dataset.kind = entry.kind;
}

function taskTabChanged(tab) {
  state.taskTab = tab;
  state.taskAuto = false;
  renderTaskTabs();
  if (tab === "log") loadTaskLog();
}

async function loadTaskLog() {
  const runId = state.selectedRun;
  const task = state.selectedTask;
  const key = `${runId}:${task}`;
  if (!runId || !task) return;
  const node = $("task-log");
  const hint = $("task-log-hint");
  node.textContent = "加载中…";
  hint.hidden = true;
  try {
    if (!state.taskLogCache.has(key)) {
      const data = await get(`/api/runs/${encodeURIComponent(runId)}/logs/${encodeURIComponent(task)}`);
      state.taskLogCache.set(key, data);
    }
    if (state.selectedRun !== runId || state.selectedTask !== task) return;
    const data = state.taskLogCache.get(key);
    node.textContent = data?.text || "No output yet.";
    if (data?.truncated) {
      hint.textContent = "仅显示最近 64 KiB 的日志。";
      hint.hidden = false;
    }
  } catch (error) {
    if (state.selectedRun === runId && state.selectedTask === task) {
      node.textContent = "无法加载日志：" + (error.message || String(error));
    }
  }
}

function downloadResult() {
  const entry = state.resultEntries.find(item => item.key === state.selectedResult);
  if (!entry) return;
  const text = entry.text || (entry.kind === "table" ? entry.rows.map(row => row.join("\t")).join("\n") : "");
  const blob = new Blob([text], {type: "text/plain;charset=utf-8"});
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = entry.title || "result.txt";
  link.click();
  URL.revokeObjectURL(link.href);
}

async function referenceToChat() {
  const task = state.selectedTask;
  const run = state.snapshot;
  if (!task || !run) return;
  state.chatContextTask = task;
  $("chat-input").value = `关于 ${run.target || "运行"} / #${runShortId(state.selectedRun || run.id)} 的 ${task}：`;
  if (!state.chatId) clearChatMessages();
  $("chat-input").dispatchEvent(new Event("input", {bubbles: true}));
  renderChatContext();
  $("chat-input").focus();
  toast("已添加到对话输入框");
}

/* ---------------- chat ---------------- */
function workspaceSessions() {
  return state.sessions.filter(session => session.workspace === state.workspace).sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
}
function chooseChat() {
  const sessions = workspaceSessions();
  if (!state.chatId || !sessions.some(session => session.id === state.chatId)) {
    state.chatId = sessions[0]?.id || "";
  }
}
function chatTitleOf(session) {
  return session?.title || "新会话";
}
function renderChatList() {
  const host = $("chat-list");
  host.replaceChildren();
  const query = state.query.trim().toLowerCase();
  const sessions = workspaceSessions().filter(session => !query || `${session.title || ""} ${session.id}`.toLowerCase().includes(query));
  if (!state.workspace) {
    host.append(el("div", "wb-side-empty", "选择一个工作区后查看 AI 会话。"));
    return;
  }
  if (!sessions.length) {
    host.append(el("div", "wb-side-empty", "这个工作区还没有 AI 会话。"));
    return;
  }
  for (const session of sessions) {
    const row = el("button", "chat-row" + (session.id === state.chatId ? " selected" : ""));
    row.type = "button";
    row.append(icon("chat"), el("span", "chat-name", chatTitleOf(session)), el("span", "chat-time", relativeTime(session.createdAt)));
    const more = el("span", "ellipsis", "···");
    more.setAttribute("aria-hidden", "true");
    row.append(more);
    row.onclick = () => {
      if (session.id === state.chatId) return;
      state.chatId = session.id;
      state.chatEvents = [];
      state.chatAfter = 0;
      state.chatError = "";
      renderChatTitle();
      renderChatList();
      syncDrawerAfterSelect();
      loadChatEvents(true);
    };
    host.append(row);
  }
}

function renderChatTitle() {
  const session = state.sessions.find(item => item.id === state.chatId);
  const title = $("chat-title");
  title.replaceChildren();
  const t = document.createElement("template");
  t.innerHTML = '<svg viewBox="0 0 16 16" fill="none" aria-hidden="true"><path d="M2.5 3.5h11v7.2h-6l-2.8 2.2v-2.2H2.5V3.5Z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round"/></svg>';
  title.append(t.content.firstElementChild, document.createTextNode(chatTitleOf(session)));
  const status = $("chat-status");
  const connected = Boolean(state.opencode?.mode) && !state.opencode?.lastError;
  status.classList.toggle("off", !connected);
  status.classList.toggle("busy", state.chatSending);
  status.textContent = connected ? "OpenCode" : "OpenCode 未连接";
  const input = $("chat-input");
  input.disabled = !state.workspace;
  input.placeholder = state.workspace ? "继续提问，或输入 @ 引用其他任务…" : "先选择一个工作区…";
  $("chat-send").disabled = !state.workspace || state.chatSending || !$("chat-input").value.trim();
  renderChatContext();
}

function renderChatContext() {
  const host = $("chat-context");
  host.replaceChildren();
  if (!state.snapshot) return;
  const task = state.chatContextTask === null ? state.selectedTask : state.chatContextTask;
  const chip = el("span", "context-chip");
  const t = document.createElement("template");
  t.innerHTML = '<svg viewBox="0 0 14 14" fill="none" aria-hidden="true"><circle cx="3" cy="7" r="1.5" stroke="currentColor"/><circle cx="11" cy="3" r="1.5" stroke="currentColor"/><circle cx="11" cy="11" r="1.5" stroke="currentColor"/><path d="m4.3 6.3 5.2-2.6M4.3 7.7l5.2 2.6" stroke="currentColor" stroke-width="1"/></svg>';
  chip.append(t.content.firstElementChild);
  const label = [`${state.selectedWorkflow || state.snapshot.workflowId || "run"} / #${runShortId(state.selectedRun || state.snapshot.id)}`, task].filter(Boolean).join(" / ");
  chip.append(el("span", "context-text", label));
  if (task) {
    const clear = button("x", "×", "清除任务上下文");
    clear.onclick = () => {
      state.chatContextTask = "";
      renderChatContext();
    };
    chip.append(clear);
  }
  host.append(chip);
}

function clearChatMessages() {
  state.chatEvents = [];
  state.chatAfter = 0;
  state.chatError = "";
  renderChatMessages();
}

function renderChatMessages() {
  const host = $("chat-messages");
  host.replaceChildren();
  if (!state.workspace) {
    host.append(el("div", "wb-chat-empty", "选择一个工作区开始对话。"));
    return;
  }
  if (!state.chatId && !state.chatEvents.length) {
    const empty = el("div", "wb-chat-empty");
    empty.append(el("strong", null, "新会话"), el("span", null, "继续提问，或输入 @ 引用其他任务。"));
    host.append(empty);
    return;
  }
  const messages = chatMessagesFromEvents();
  if (!messages.length) {
    const empty = el("div", "wb-chat-empty");
    empty.append(el("strong", null, "还没有消息"), el("span", null, "在下方输入问题，开始这段会话。"));
    host.append(empty);
  }
  for (const message of messages) {
    const row = el("div", "wb-msg " + message.role);
    if (message.role === "user") {
      row.append(el("p", null, message.text));
    } else {
      row.append(el("div", "wb-who", "devpulse"));
      const p = el("p", null, message.text);
      row.append(p);
      if (message.error) row.append(el("p", "wb-msg-error", message.error));
    }
    host.append(row);
  }
  if (state.chatError) {
    const row = el("div", "wb-msg assistant");
    row.append(el("div", "wb-who", "devpulse"), el("p", "wb-msg-error", state.chatError));
    host.append(row);
  }
  host.scrollTop = host.scrollHeight;
}

function chatMessagesFromEvents() {
  const messages = [];
  const byKey = new Map();
  const dataOf = event => event?.data?.data && typeof event.data.data === "object" ? event.data.data : event?.data || {};
  for (const event of [...state.chatEvents].sort((a, b) => a.seq - b.seq)) {
    const data = dataOf(event);
    if (event.kind === "chat.user") {
      const text = data.text || "";
      if (text) messages.push({role: "user", text});
    } else if (event.kind === "session.text.delta" || event.kind === "session.text.ended" || event.kind === "session.text") {
      const key = data.assistantMessageID || data.messageID || data.id || "assistant";
      let message = byKey.get(key);
      if (!message) {
        message = {role: "assistant", text: "", error: ""};
        byKey.set(key, message);
        messages.push(message);
      }
      if (event.kind === "session.text.ended" && typeof data.text === "string") message.text = data.text;
      else if (typeof data.delta === "string") message.text += data.delta;
      else if (typeof data.text === "string") message.text += data.text;
    } else if (["session.execution.failed", "session.execution.interrupted", "bridge.error", "chat.send.failed"].includes(event.kind)) {
      messages.push({role: "assistant", text: "", error: data.error?.message || data.message || event.kind});
    }
  }
  return messages.filter(message => message.text || message.error);
}

async function loadChatEvents(reset = false) {
  if (reset) {
    state.chatEvents = [];
    state.chatAfter = 0;
    state.chatError = "";
  }
  if (!state.chatId) {
    renderChatMessages();
    return;
  }
  const generation = ++state.chatGeneration;
  const id = state.chatId;
  try {
    const events = await get(`/api/opencode/sessions/${encodeURIComponent(id)}/events?after=${state.chatAfter}&limit=500`);
    if (generation !== state.chatGeneration || id !== state.chatId) return;
    for (const event of events || []) {
      if (event.seq > state.chatAfter) {
        state.chatEvents.push(event);
        state.chatAfter = event.seq;
      }
    }
    renderChatMessages();
  } catch (error) {
    if (generation === state.chatGeneration && id === state.chatId) {
      state.chatError = error.message || String(error);
      renderChatMessages();
    }
  }
}

async function sendChat(event) {
  event.preventDefault();
  const text = $("chat-input").value.trim();
  if (!text || !state.workspace || state.chatSending) return;
  state.chatSending = true;
  state.chatError = "";
  renderChatTitle();
  $("chat-input").readOnly = true;
  try {
    if (!state.chatId) {
      const created = await postJson("/api/opencode/sessions", {
        title: Array.from(text).slice(0, 48).join("") || "新会话",
        workspace: state.workspace,
        directory: state.workspace,
      });
      if (!created?.id) throw new Error("服务端没有返回会话 ID。");
      state.sessions = [created, ...state.sessions.filter(item => item.id !== created.id)];
      state.chatId = created.id;
      state.chatEvents = [];
      state.chatAfter = 0;
      renderChatList();
      renderChatTitle();
    }
    await postJson(`/api/opencode/sessions/${encodeURIComponent(state.chatId)}/prompt`, {text});
    $("chat-input").value = "";
    await loadChatEvents(true);
  } catch (error) {
    state.chatError = error.message || String(error);
    renderChatMessages();
    toast(state.chatError);
  } finally {
    state.chatSending = false;
    $("chat-input").readOnly = false;
    renderChatTitle();
    $("chat-input").focus();
  }
}

function newChat() {
  state.chatId = "";
  state.chatEvents = [];
  state.chatAfter = 0;
  state.chatError = "";
  state.chatContextTask = null;
  $("chat-input").value = "";
  $("chat-input").dispatchEvent(new Event("input", {bubbles: true}));
  renderChatList();
  renderChatTitle();
  renderChatMessages();
  syncDrawerAfterSelect();
  $("chat-input").focus();
}

/* ---------------- dialogs, base refresh, boot ---------------- */
function openWorkspaceDialog() {
  const options = $("workspace-options");
  options.replaceChildren();
  const workspaces = allWorkspaces();
  if (!workspaces.length) options.append(el("div", "wb-side-empty", "还没有工作区。"));
  for (const path of workspaces) {
    const row = el("div", "wb-workspace-option");
    const label = el("span", null, workspaceName(path));
    label.title = path;
    const remove = button(null, path === state.workspace ? "当前" : "移除", "移除工作区");
    remove.disabled = path === state.workspace;
    remove.onclick = () => removeWorkspace(path);
    row.append(label, remove);
    options.append(row);
  }
  $("workspace-path").value = "";
  const dialog = $("workspace-dialog");
  if (!dialog.open) dialog.showModal();
  setTimeout(() => $("workspace-path").focus(), 20);
}

function removeWorkspace(path) {
  state.hidden.add(path);
  state.saved.delete(path);
  savePrefs();
  $("workspace-dialog").close();
  if (state.workspace === path) {
    state.workspace = allWorkspaces()[0] || "";
    savePrefs();
    if (state.workspace) selectWorkspace(state.workspace);
    else {
      renderWorkspaces();
      renderWorkflowList();
      renderChatList();
      renderChatTitle();
      renderChatMessages();
      clearRun();
    }
  } else {
    renderWorkspaces();
  }
}

async function refreshBase(initial = false) {
  const results = await Promise.allSettled([
    get("/api/runs"),
    get("/api/opencode/sessions"),
    get("/api/opencode/status"),
  ]);
  if (results[0].status === "fulfilled") state.runs = Array.isArray(results[0].value?.runs) ? results[0].value.runs : [];
  if (results[1].status === "fulfilled") state.sessions = Array.isArray(results[1].value) ? results[1].value : [];
  state.opencode = results[2].status === "fulfilled" ? results[2].value : null;
  if (results[0].status === "rejected" && initial) throw results[0].reason;
  ensureWorkspace();
  renderWorkspaces();
  renderChatList();
  renderChatTitle();
  renderWorkflowList();
  if (state.selectedRun && !state.runs.some(item => item.run.id === state.selectedRun)) {
    state.selectedRun = null;
    state.selectedTask = null;
    state.snapshot = null;
    state.detailKey = "";
    clearRun();
  }
  if (!state.selectedRun && state.workspace) {
    chooseRun();
    if (state.selectedRun) await loadRunDetail(true);
  }
}

async function poll() {
  if (state.pollBusy || document.hidden) return;
  state.pollBusy = true;
  try {
    await refreshBase(false);
    if (state.chatId) await loadChatEvents();
    if (state.selectedRun) await loadRunDetail(false);
    else if (state.workspace) {
      chooseRun();
      if (state.selectedRun) await loadRunDetail(true);
      else clearRun();
    }
    if (state.opencode) renderChatTitle();
  } catch {
    // transient refresh failures keep the last rendered state
  } finally {
    state.pollBusy = false;
  }
}

function refreshRuns() {
  return refreshBase(false);
}

const narrowQuery = window.matchMedia("(max-width: 1100px)");
function isNarrow() {
  return narrowQuery.matches;
}
function drawerState() {
  return document.querySelector(".app");
}
function syncBackdrop() {
  const app = drawerState();
  if (!app) return;
  const open = app.classList.contains("wb-nav-open") || app.classList.contains("wb-detail-open");
  $("wb-backdrop").hidden = !open;
  const nav = $("nav-toggle");
  const detail = $("detail-toggle");
  if (nav) nav.setAttribute("aria-expanded", String(app.classList.contains("wb-nav-open")));
  if (detail) detail.setAttribute("aria-expanded", String(isNarrow() ? app.classList.contains("wb-detail-open") : !app.classList.contains("wb-detail-closed")));
}
function openNav() {
  const app = drawerState();
  if (!app) return;
  app.classList.add("wb-nav-open");
  app.classList.remove("wb-detail-open");
  syncBackdrop();
}
function closeNav() {
  drawerState()?.classList.remove("wb-nav-open");
  syncBackdrop();
}
function openDetail() {
  const app = drawerState();
  if (!app) return;
  if (isNarrow()) {
    app.classList.add("wb-detail-open");
    app.classList.remove("wb-nav-open");
  } else {
    app.classList.remove("wb-detail-closed");
    refitGraph();
  }
  syncBackdrop();
}
function closeDetail() {
  const app = drawerState();
  if (!app) return;
  if (isNarrow()) app.classList.remove("wb-detail-open");
  else {
    app.classList.add("wb-detail-closed");
    refitGraph();
  }
  syncBackdrop();
}
function closeDrawers() {
  const app = drawerState();
  if (!app) return;
  app.classList.remove("wb-nav-open", "wb-detail-open");
  syncBackdrop();
}
function syncDrawerLabels() {
  const collapse = $("sidebar-collapse");
  if (!collapse) return;
  const label = isNarrow() ? "关闭导航" : "折叠侧栏";
  collapse.setAttribute("aria-label", label);
  collapse.title = label;
}
function syncResponsive() {
  const app = drawerState();
  if (!app) return;
  if (isNarrow()) {
    app.classList.remove("wb-collapsed", "wb-detail-closed");
  } else {
    closeDrawers();
    syncDetailWidth();
  }
  syncDrawerLabels();
}
function syncDrawerAfterSelect() {
  if (isNarrow()) closeNav();
}

function detailBounds() {
  const app = drawerState();
  if (!app) return {min: 300, max: 760};
  const sidebar = parseFloat(getComputedStyle(app).getPropertyValue("--sidebar-w")) || 252;
  const max = Math.min(760, Math.max(300, app.clientWidth - sidebar - 360));
  return {min: 300, max};
}
function clampDetailWidth(width) {
  const bounds = detailBounds();
  return Math.max(bounds.min, Math.min(bounds.max, width));
}
function setDetailWidth(width) {
  const app = drawerState();
  if (!app) return;
  if (width == null) app.style.removeProperty("--detail-w");
  else app.style.setProperty("--detail-w", `${Math.round(width)}px`);
}
function syncDetailWidth() {
  const app = drawerState();
  if (!app || isNarrow()) return;
  if (app.classList.contains("wb-detail-expanded")) {
    setDetailWidth(detailBounds().max);
  } else if (state.detailWidth != null) {
    setDetailWidth(clampDetailWidth(state.detailWidth));
  } else if (!app.style.getPropertyValue("--detail-w")) {
    setDetailWidth(null);
  }
}
function applyStoredDetailWidth() {
  const app = drawerState();
  if (!app || isNarrow()) return;
  if (state.detailWidth != null) setDetailWidth(clampDetailWidth(state.detailWidth));
}
function detailExpandLabel(expanded) {
  const button = $("detail-expand");
  if (!button) return;
  const label = expanded ? "还原任务详情" : "展开任务详情";
  button.title = label;
  button.setAttribute("aria-label", label);
}
function toggleDetailExpand() {
  const app = drawerState();
  if (!app || isNarrow() || app.classList.contains("wb-detail-closed")) return;
  if (app.classList.contains("wb-detail-expanded")) {
    app.classList.remove("wb-detail-expanded");
    state.detailExpanded = false;
    setDetailWidth(state.detailExpandRestore);
    state.detailExpandRestore = null;
    detailExpandLabel(false);
    refitGraph();
    return;
  }
  state.detailExpandRestore = state.detailWidth;
  app.classList.add("wb-detail-expanded");
  state.detailExpanded = true;
  setDetailWidth(detailBounds().max);
  detailExpandLabel(true);
  refitGraph();
}


function initDetailResizer() {
  const handle = $("detail-resizer");
  if (!handle) return;
  let startX = 0;
  let startWidth = 0;
  let dragging = false;
  const finish = () => {
    if (!dragging) return;
    dragging = false;
    handle.classList.remove("dragging");
    document.body.classList.remove("wb-resizing");
    savePrefs();
    refitGraph();
  };
  handle.addEventListener("pointerdown", event => {
    if (isNarrow() || !drawerState() || drawerState().classList.contains("wb-detail-closed")) return;
    event.preventDefault();
    startX = event.clientX;
    startWidth = $("task-detail").getBoundingClientRect().width;
    dragging = true;
    handle.classList.add("dragging");
    document.body.classList.add("wb-resizing");
    handle.setPointerCapture?.(event.pointerId);
  });
  handle.addEventListener("pointermove", event => {
    if (!dragging) return;
    state.detailWidth = clampDetailWidth(startWidth - (event.clientX - startX));
    state.detailExpanded = false;
    drawerState()?.classList.remove("wb-detail-expanded");
    detailExpandLabel(false);
    setDetailWidth(state.detailWidth);
  });
  handle.addEventListener("pointerup", finish);
  handle.addEventListener("pointercancel", finish);
  handle.addEventListener("keydown", event => {
    if (isNarrow() || !drawerState() || drawerState().classList.contains("wb-detail-closed")) return;
    const current = $("task-detail").getBoundingClientRect().width;
    if (event.key === "ArrowLeft") state.detailWidth = clampDetailWidth(current + 20);
    else if (event.key === "ArrowRight") state.detailWidth = clampDetailWidth(current - 20);
    else if (event.key === "Home") state.detailWidth = detailBounds().min;
    else if (event.key === "End") state.detailWidth = detailBounds().max;
    else return;
    event.preventDefault();
    state.detailExpanded = false;
    drawerState()?.classList.remove("wb-detail-expanded");
    detailExpandLabel(false);
    setDetailWidth(state.detailWidth);
    savePrefs();
    refitGraph();
  });
}

function bindEvents() {
  $("wb-search").addEventListener("input", event => {
    state.query = event.target.value || "";
    renderWorkspaces();
    renderChatList();
    renderWorkflowList();
  });
  document.addEventListener("keydown", event => {
    if (event.key !== "/" || event.ctrlKey || event.metaKey || event.altKey) return;
    const tag = event.target?.tagName;
    if (["INPUT", "TEXTAREA", "SELECT"].includes(tag) || event.target?.isContentEditable) return;
    event.preventDefault();
    $("wb-search").focus();
  });
  document.addEventListener("keydown", event => {
    if (event.key !== "Escape") return;
    if (document.querySelector("dialog[open]")) return;
    const app = drawerState();
    if (app?.classList.contains("wb-nav-open") || app?.classList.contains("wb-detail-open")) {
      event.preventDefault();
      closeDrawers();
      if (isNarrow()) $("nav-toggle").focus();
    }
  });
  $("workspace-add").onclick = openWorkspaceDialog;
  $("workspace-cancel").onclick = () => $("workspace-dialog").close();
  $("workspace-form").addEventListener("submit", event => {
    event.preventDefault();
    const path = normalizePath($("workspace-path").value);
    if (!path) {
      toast("请输入工作区目录。");
      return;
    }
    state.saved.add(path);
    state.hidden.delete(path);
    savePrefs();
    $("workspace-dialog").close();
    selectWorkspace(path);
  });
  $("workflow-refresh").onclick = async () => {
    await loadWorkflows();
    chooseWorkflow();
    chooseRun();
    renderWorkflowList();
    if (state.selectedRun) await loadRunDetail(true);
    else clearRun();
  };
  $("run-workflow").onclick = submitWorkflow;
  $("view-definition").onclick = showDefinition;
  for (const tab of document.querySelectorAll("[data-run-view]")) {
    tab.onclick = () => setRunView(tab.dataset.runView);
  }
  $("zoom-in").onclick = () => { state.zoom = Math.min(1.6, state.zoom * 1.1); applyZoom(); };
  $("zoom-out").onclick = () => { state.zoom = Math.max(0.35, state.zoom / 1.1); applyZoom(); };
  $("zoom-fit").onclick = fitGraph;
  for (const tab of document.querySelectorAll("[data-task-tab]")) {
    tab.onclick = () => taskTabChanged(tab.dataset.taskTab);
  }
  $("result-expand").onclick = event => {
    event.preventDefault();
    const target = $("result-preview");
    if (document.fullscreenElement) document.exitFullscreen?.();
    else target.requestFullscreen?.().catch(() => toast("当前浏览器不支持放大预览。"));
  };
  $("download-result").onclick = downloadResult;
  $("reference-to-chat").onclick = referenceToChat;
  $("detail-expand").onclick = toggleDetailExpand;
  initDetailResizer();
  $("chat-new").onclick = newChat;
  $("chat-new-dock").onclick = newChat;
  $("chat-form").addEventListener("submit", sendChat);
  $("chat-input").addEventListener("input", () => {
    $("chat-send").disabled = !state.workspace || state.chatSending || !$("chat-input").value.trim();
  });
  $("chat-add-context").onclick = () => {
    if (!state.selectedTask) { toast("先选择一个任务。"); return; }
    state.chatContextTask = state.selectedTask;
    const input = $("chat-input");
    const prefix = `@${state.selectedTask} `;
    if (!input.value.startsWith(prefix)) input.value = prefix + input.value;
    input.dispatchEvent(new Event("input", {bubbles: true}));
    renderChatContext();
    input.focus();
  };
  $("sidebar-collapse").onclick = () => {
    if (isNarrow()) closeNav();
    else document.querySelector(".app").classList.toggle("wb-collapsed");
  };
  $("nav-toggle").onclick = () => {
    const app = drawerState();
    if (app.classList.contains("wb-nav-open")) closeNav();
    else openNav();
  };
  $("detail-toggle").onclick = () => {
    const app = drawerState();
    if (app.classList.contains("wb-detail-open")) closeDetail();
    else openDetail();
  };
  $("detail-close").onclick = closeDetail;
  $("wb-backdrop").onclick = closeDrawers;
  $("settings-link").onclick = () => {
    window.open("/dashboard.html", "_blank", "noopener");
  };
  $("definition-close").onclick = () => $("definition-dialog").close();
  $("workspace-dialog").addEventListener("click", event => {
    if (event.target === $("workspace-dialog")) $("workspace-dialog").close();
  });
  $("definition-dialog").addEventListener("click", event => {
    if (event.target === $("definition-dialog")) $("definition-dialog").close();
  });
  window.addEventListener("resize", () => {
    syncResponsive();
    if (state.runView === "graph" && state.snapshot) fitGraph();
  });
  narrowQuery.addEventListener?.("change", syncResponsive);
}

async function boot() {
  readPrefs();
  bindEvents();
  syncResponsive();
  applyStoredDetailWidth();
  try {
    await refreshBase(true);
  } catch (error) {
    toast(error.message || String(error));
  }
  if (state.workspace) {
    await loadWorkspaceData();
  } else {
    renderWorkspaces();
    renderWorkflowList();
    renderChatList();
    renderChatTitle();
    renderChatMessages();
    clearRun();
  }
  setInterval(poll, 2500);
  document.addEventListener("visibilitychange", () => { if (!document.hidden) poll(); });
}

boot();
