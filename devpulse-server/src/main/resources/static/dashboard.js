let selectedRun = null, selectedTask = null, busy = false, listKey = "", detailKey = "";
let snapshot = null, dagView = "graph", dagCritical = true, dagFilter = "all", runRequest = 0, logRequest = 0;
let dagState = null, dagScale = 1, dagTx = 0, dagTy = 0, dagDrag = null;
let latestRuns = [], activeFilter = "all";
let linkedTask = location.hash.slice(1);
const $ = id => document.getElementById(id);
const el = (tag, text, cls) => {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (cls) node.className = cls;
  return node;
};
const badge = state => el("span", state, "badge " + state);
const runHistoryDate = new Intl.DateTimeFormat(undefined, {year: "numeric", month: "short", day: "numeric"});
const runHistoryClock = new Intl.DateTimeFormat(undefined, {hour: "numeric", minute: "2-digit"});
const time = value => value ? new Date(value).toLocaleString() : "—";
const shortTime = value => value ? new Date(value).toLocaleString([], {month: "short", day: "numeric", hour: "numeric", minute: "2-digit"}) : "—";
const ago = value => {
  const timestamp = Date.parse(value || "");
  if (!Number.isFinite(timestamp)) return "—";
  const seconds = Math.max(0, Math.round((Date.now() - timestamp) / 1000));
  if (seconds < 60) return seconds + "s ago";
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return minutes + "m ago";
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return hours + "h ago";
  return Math.floor(hours / 24) + "d ago";
};
function svgIcon(name, cls = "icon") {
  const ns = "http://www.w3.org/2000/svg";
  const ids = {more: "ellipsis", chevron: "chevron-right"};
  const icon = document.createElementNS(ns, "svg");
  icon.setAttribute("viewBox", "0 0 16 16");
  icon.setAttribute("class", cls);
  icon.setAttribute("aria-hidden", "true");
  const use = document.createElementNS(ns, "use");
  use.setAttribute("href", "#dsh-icon-" + (ids[name] || name));
  icon.append(use);
  return icon;
}
const duration = (start, end) => {
  const from = Date.parse(start || "");
  const parsedEnd = end ? Date.parse(end) : Date.now();
  const to = Number.isFinite(parsedEnd) ? parsedEnd : Date.now();
  if (!Number.isFinite(from)) return "—";
  const seconds = Math.max(0, Math.floor((to - from) / 1000));
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ${seconds % 60}s`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
};
const isActive = state => ["PENDING", "RUNNING", "READY"].includes(state);
const isFailed = state => ["FAILED", "INTERRUPTED"].includes(state);
const isComplete = state => ["SUCCESS", "FAILED", "SKIPPED", "CANCELLED", "INTERRUPTED"].includes(state);

async function get(path) {
  return requestJson(path, {cache: "no-store"});
}

function postJson(path, body) {
  return requestJson(path, {
    method: "POST",
    headers: {"Content-Type": "application/json", "X-Devpulse-Client": "dashboard"},
    body: JSON.stringify(body)
  });
}

async function requestJson(path, options) {
  const response = await fetch(path, options);
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new Error(body?.error?.message || `Request failed (${response.status})`);
  }
  if (response.status === 204) return null;
  if (response.status === 202) {
    const body = await response.text();
    return body ? JSON.parse(body) : null;
  }
  return response.json();
}

function workspaceRuns() {
  return workspace ? latestRuns.filter(item => item.workspace === workspace) : latestRuns;
}

function runTimestamp(run) {
  const started = Date.parse(run.startedAt);
  if (Number.isFinite(started)) return started;
  const queued = Date.parse(run.queuedAt);
  return Number.isFinite(queued) ? queued : -Infinity;
}

function runMatches(item, query) {
  if (!query) return true;
  const state = item.run.state;
  const haystack = [item.run.target, item.run.id, item.workspace, workspaceLabel(item.workspace), state].join(" ").toLowerCase();
  return haystack.includes(query);
}

function filteredRuns() {
  const query = $("global-search").value.trim().toLowerCase();
  const runs = query ? latestRuns : workspaceRuns();
  return runs.filter(item => {
    const state = item.run.state;
    const matchesFilter = activeFilter === "all"
      || (activeFilter === "active" && isActive(state))
      || (activeFilter === "failed" && isFailed(state))
      || (activeFilter === "success" && state === "SUCCESS");
    return matchesFilter && runMatches(item, query);
  }).sort((a, b) => runTimestamp(b.run) - runTimestamp(a.run));
}

function renderSummary() {
  const runs = $("global-search").value.trim() ? latestRuns : workspaceRuns();
  $("summary-total").textContent = runs.length;
  $("summary-active").textContent = runs.filter(item => isActive(item.run.state)).length;
  $("summary-success").textContent = runs.filter(item => item.run.state === "SUCCESS").length;
  $("summary-failed").textContent = runs.filter(item => isFailed(item.run.state)).length;
}

function renderList(items = filteredRuns()) {
  const list = $("runs");
  const query = $("global-search").value.trim().toLowerCase();
  const hasRuns = (query ? latestRuns : workspaceRuns()).length > 0;
  const today = new Date();
  const yesterday = new Date(today);
  yesterday.setDate(today.getDate() - 1);
  const todayLabel = runHistoryDate.format(today), yesterdayLabel = runHistoryDate.format(yesterday);
  const rows = items.map(({run, workspace: path}) => {
    const started = runTimestamp(run);
    const date = Number.isFinite(started) ? new Date(started) : null;
    const day = date ? runHistoryDate.format(date) : "";
    const heading = !date ? "Undated" : day === todayLabel ? "Today" : day === yesterdayLabel ? "Yesterday" : day;
    return {run, path, heading, started: date ? started : null,
      stamp: date ? runHistoryClock.format(date) : "",
      context: query || !workspace ? workspaceLabel(path) : ""};
  });
  const nextListKey = JSON.stringify([workspace, rows, hasRuns, selectedRun]);
  const listScroll = list.scrollTop;
  if (nextListKey === listKey) return;
  const focused = list.contains(document.activeElement) ? document.activeElement.dataset.focus : null;
  list.replaceChildren();
  if (!items.length) {
    const empty = el("div", null, "empty");
    empty.append(
      el("strong", hasRuns ? "No matching runs" : "No recent runs"),
      el("span", hasRuns
        ? "Try another filter or search term."
        : "Start a workflow and its runs will appear here."));
    list.append(empty);
  }
  let group, currentHeading;
  for (const {run, path, heading, started, stamp, context} of rows) {
    if (heading !== currentHeading) {
      currentHeading = heading;
      group = el("section");
      group.append(el("h3", heading, "run-date-heading"));
      list.append(group);
    }
    const button = el("button", null, "run" + (run.id === selectedRun ? " selected" : ""));
    button.type = "button";
    button.dataset.focus = "run:" + run.id;
    button.setAttribute("aria-pressed", String(run.id === selectedRun));
    button.title = [run.target, run.state, started === null ? "—" : time(new Date(started)), path, run.id].join(" · ");
    const status = el("span", null, "run-status-dot " + run.state);
    status.setAttribute("aria-hidden", "true");
    const label = el("span", null, "run-label");
    label.append(el("span", run.target, "run-target"), el("span", run.state, "sr-only"));
    if (context) label.append(el("span", context, "run-context"));
    button.append(status, label, el("span", stamp, "run-time"));
    button.onclick = () => {
      awaitingSubmittedRun = null;
      const changed = selectRun(run.id);
      if (page !== "runs") showPage("runs");
      else toggleMobileWorkspaces(false);
      if (changed) {
        renderList();
        renderRun().catch(showError);
      }
      if (matchMedia("(max-width: 800px)").matches) $("dag-title").focus();
    };
    group.append(button);
  }
  listKey = nextListKey;
  list.scrollTop = listScroll;
  if (focused) [...list.querySelectorAll("[data-focus]")].find(node => node.dataset.focus === focused)?.focus({preventScroll: true});
}

function setInspectorVisible(visible) {
  $("task-inspector").hidden = !visible;
  document.querySelector(".run-workbench").classList.toggle("has-inspector", visible);
}

function selectRun(id) {
  if (id === selectedRun) return false;
  selectedRun = id;
  selectedTask = null;
  snapshot = null;
  detailKey = "";
  runRequest++;
  logRequest++;
  $("dag-state").replaceChildren();
  $("dag-meta").replaceChildren();
  setInspectorVisible(false);
  $("dag-insights").hidden = true;
  if (id) {
    $("dag-title").textContent = "Loading run...";
    $("dag-stats").hidden = true;
    $("dag-canvas").hidden = true;
    $("dag-timeline").hidden = true;
    $("dag-table").hidden = true;
    $("dag-empty").hidden = false;
    $("dag-empty").replaceChildren(placeholder("Loading run", "Reading the latest snapshot..."));
  } else {
    clearDag();
  }
  renderWorkspaces();
  return true;
}

async function renderRun() {
  const runId = selectedRun;
  if (!runId) return;
  const request = ++runRequest;
  let observed;
  try {
    observed = await get("/api/runs/" + encodeURIComponent(runId));
  } catch (error) {
    if (request === runRequest && runId === selectedRun) throw error;
    return;
  }
  if (request !== runRequest || runId !== selectedRun) return;
  const nextDetailKey = JSON.stringify(observed);
  if (nextDetailKey !== detailKey) {
    detailKey = nextDetailKey;
    snapshot = observed.snapshot;
    renderDag(snapshot, observed.warning);
    if (linkedTask) {
      const wanted = linkedTask;
      linkedTask = "";
      try {
        openDagTask(decodeURIComponent(wanted), false);
      } catch (error) {
        if (!(error instanceof URIError)) throw error;
      }
    }
  }
  if (selectedTask) await loadTaskLog();
}

const DAG = { NW: 150, NH: 58, GX: 46, GY: 30 };
const stateClass = state => String(state || "PENDING").toLowerCase();
const formatSeconds = seconds => {
  if (seconds == null || !Number.isFinite(seconds)) return "—";
  if (seconds < 60) return Math.round(seconds) + "s";
  const minutes = Math.floor(seconds / 60);
  const rest = Math.floor(seconds % 60);
  return rest ? `${minutes}m ${rest}s` : `${minutes}m`;
};
const taskSeconds = task => {
  if (!task || task.state === "PENDING" || task.state === "SKIPPED") return null;
  const start = Date.parse(task.startedAt || "");
  if (!Number.isFinite(start)) return null;
  const finished = task.finishedAt ? Date.parse(task.finishedAt) : Date.now();
  return Math.max(0, Math.round(((Number.isFinite(finished) ? finished : Date.now()) - start) / 1000));
};
const taskSub = task => {
  if (task.state === "SKIPPED") return task.skipReason === "DEPENDENCY_FAILED" ? "blocked" : "skipped";
  if (task.state === "PENDING") return "waiting";
  if (task.state === "READY") return "ready";
  const seconds = taskSeconds(task);
  const elapsed = seconds == null ? "" : (task.state === "RUNNING" ? "running " : "") + formatSeconds(seconds);
  if (task.exitCode != null) return (elapsed ? elapsed + " · " : "") + "exit " + task.exitCode;
  return elapsed || stateClass(task.state);
};

function criticalPath(tasks) {
  const byName = new Map(tasks.map(task => [task.name, task]));
  const order = [];
  const seen = new Set();
  const visit = name => {
    if (seen.has(name) || !byName.has(name)) return;
    seen.add(name);
    for (const dep of byName.get(name).needs || []) visit(dep);
    order.push(name);
  };
  tasks.forEach(task => visit(task.name));
  const best = new Map();
  let end = null, max = -1;
  for (const name of order) {
    const task = byName.get(name);
    const cost = taskSeconds(task) ?? 0;
    let prev = null, value = cost;
    for (const dep of task.needs || []) {
      if (!byName.has(dep)) continue;
      const candidate = (best.get(dep)?.value ?? 0) + cost;
      if (candidate > value) { value = candidate; prev = dep; }
    }
    best.set(name, {value, prev});
    if (value >= max) { max = value; end = name; }
  }
  const path = [], nodes = new Set(), edges = new Set();
  for (let name = end; name; name = best.get(name)?.prev) {
    path.unshift(name);
    nodes.add(name);
  }
  for (let index = 1; index < path.length; index++) edges.add(path[index - 1] + ">" + path[index]);
  return {path, nodes, edges, seconds: Math.max(0, max)};
}

function layoutDag(tasks) {
  const byName = new Map(tasks.map(task => [task.name, task]));
  const level = new Map(), indegree = new Map();
  for (const task of tasks) {
    indegree.set(task.name, (task.needs || []).filter(name => byName.has(name)).length);
  }
  const queue = tasks.filter(task => indegree.get(task.name) === 0).map(task => task.name);
  for (const name of queue) level.set(name, 0);
  while (queue.length) {
    const name = queue.shift();
    for (const task of tasks) {
      if (!(task.needs || []).includes(name)) continue;
      level.set(task.name, Math.max(level.get(task.name) ?? 0, (level.get(name) ?? 0) + 1));
      indegree.set(task.name, indegree.get(task.name) - 1);
      if (indegree.get(task.name) === 0) queue.push(task.name);
    }
  }
  const groups = [];
  for (const task of tasks) {
    const column = level.get(task.name) ?? 0;
    (groups[column] ||= []).push(task);
  }
  for (let pass = 0; pass < 3; pass++) {
    for (let column = 1; column < groups.length; column++) {
      const previous = groups[column - 1];
      const position = new Map(previous.map((task, index) => [task.name, index]));
      groups[column].sort((left, right) => {
        const rank = task => (task.needs || []).reduce((sum, name) => sum + (position.get(name) ?? 0), 0) / Math.max(1, (task.needs || []).length);
        return rank(left) - rank(right) || left.name.localeCompare(right.name);
      });
    }
  }
  const rows = Math.max(1, ...groups.map(group => group.length));
  const levelHeight = rows * DAG.NH + (rows - 1) * DAG.GY;
  const nodes = new Map();
  groups.forEach((group, column) => {
    const groupHeight = group.length * DAG.NH + (group.length - 1) * DAG.GY;
    const top = 30 + (levelHeight - groupHeight) / 2;
    group.forEach((task, row) => {
      nodes.set(task.name, {...task, x: 40 + column * (DAG.NW + DAG.GX), y: top + row * (DAG.NH + DAG.GY)});
    });
  });
  const width = 40 + Math.max(1, groups.length - 1) * (DAG.NW + DAG.GX) + DAG.NW + 40;
  return {nodes, groups, width, height: 30 + levelHeight + 30};
}

function relatedNames(name) {
  if (!dagState) return new Set();
  const related = new Set([name]);
  const up = current => {
    for (const dep of dagState.byName.get(current)?.needs || []) {
      if (related.has(dep)) continue;
      related.add(dep);
      up(dep);
    }
  };
  up(name);
  const down = current => {
    for (const task of dagState.tasks) {
      if (related.has(task.name) || !(task.needs || []).includes(current)) continue;
      related.add(task.name);
      down(task.name);
    }
  };
  down(name);
  return related;
}

const dagNamespace = "http://www.w3.org/2000/svg";
const svgNode = (tag, attrs = {}, text) => {
  const node = document.createElementNS(dagNamespace, tag);
  for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
  if (text != null) node.textContent = text;
  return node;
};

function renderDagGraph() {
  if (!dagState) return;
  const svg = $("dag-svg");
  svg.replaceChildren();
  const defs = svgNode("defs");
  const marker = svgNode("marker", {id: "dag-arrow", viewBox: "0 0 8 8", refX: "7", refY: "4", markerWidth: "5", markerHeight: "5", orient: "auto-start-reverse"});
  marker.append(svgNode("path", {d: "M0 0 L8 4 L0 8 z", fill: "#c4ccd9"}));
  defs.append(marker);
  svg.append(defs);
  const viewport = svgNode("g", {id: "dag-viewport"});
  svg.append(viewport);
  const nodes = dagState.layout.nodes;
  for (const task of dagState.tasks) {
    for (const dep of task.needs || []) {
      const from = nodes.get(dep), to = nodes.get(task.name);
      if (!from || !to) continue;
      const x1 = from.x + DAG.NW, y1 = from.y + DAG.NH / 2;
      const x2 = to.x, y2 = to.y + DAG.NH / 2;
      const dx = Math.max(28, (x2 - x1) / 2);
      const classes = ["dag-edge"];
      if (task.skipReason === "DEPENDENCY_FAILED") classes.push("blocked");
      if (dagState.byName.get(dep)?.state === "FAILED") classes.push("failed");
      if (dagState.crit.edges.has(dep + ">" + task.name)) classes.push("crit");
      viewport.append(svgNode("path", {
        d: `M${x1} ${y1} C${x1 + dx} ${y1}, ${x2 - dx} ${y2}, ${x2 - 6} ${y2}`,
        class: classes.join(" "),
        "data-edge": dep + ">" + task.name
      }));
    }
  }
  for (const task of dagState.tasks) {
    const point = nodes.get(task.name);
    if (!point) continue;
    const group = svgNode("g", {class: `dag-node ${stateClass(task.state)}`, transform: `translate(${point.x},${point.y})`, role: "button", "aria-label": `${task.name}, ${task.state}`});
    group.append(svgNode("rect", {class: "box", width: DAG.NW, height: DAG.NH, rx: "9"}));
    group.append(svgNode("circle", {class: "ring", cx: DAG.NW - 12, cy: 12, r: 5}));
    group.append(svgNode("circle", {class: "dot", cx: 14, cy: 16, r: 3.5}));
    group.append(svgNode("text", {class: "name", x: 24, y: 20}, task.name.length > 19 ? task.name.slice(0, 18) + "…" : task.name));
    group.append(svgNode("title", {}, [task.displayName, task.action, task.outcome, skipReasonLabel(task.skipReason)].filter(Boolean).join(" · ")));
    group.append(svgNode("text", {class: "meta", x: 14, y: 39}, [task.action, taskSub(task)].filter(Boolean).join(" · ")));
    const needs = task.needs || [];
    group.append(svgNode("text", {class: "needs", x: 14, y: 53}, needs.length ? "needs " + needs[0] + (needs.length > 1 ? " +" + (needs.length - 1) : "") : "root"));
    bindTaskSelection(group, task.name);
    group.addEventListener("mouseenter", () => highlightDag(task.name));
    group.addEventListener("mouseleave", () => highlightDag(null));
    viewport.append(group);
  }
  dagFit();
  applyDagFilter();
  applyDagCritical();
  markDagSelected();
}

function highlightDag(name) {
  const svg = $("dag-svg");
  if (!svg) return;
  const nodes = svg.querySelectorAll(".dag-node");
  const edges = svg.querySelectorAll(".dag-edge");
  if (!name) {
    nodes.forEach(node => node.classList.remove("dim", "hl"));
    edges.forEach(edge => edge.classList.remove("hl", "dim"));
    if (selectedTask) markDagSelected();
    return;
  }
  const related = relatedNames(name);
  nodes.forEach(node => node.classList.toggle("dim", !related.has(node.dataset.name)));
  edges.forEach(edge => {
    const [from, to] = edge.dataset.edge.split(">");
    const lit = related.has(from) && related.has(to);
    edge.classList.toggle("hl", lit);
    edge.classList.toggle("dim", !lit);
  });
}

function markDagSelected() {
  for (const node of $("dag-svg").querySelectorAll(".dag-node")) {
    const selected = node.dataset.name === selectedTask;
    node.classList.toggle("sel", selected);
    node.setAttribute("aria-pressed", String(selected));
  }
  for (const row of document.querySelectorAll(".dag-tl-row, .dag-task-table tr[data-name]")) {
    row.classList.toggle("selected", row.dataset.name === selectedTask);
  }
}

function applyDagFilter() {
  for (const node of $("dag-svg").querySelectorAll(".dag-node")) {
    const task = dagState?.byName.get(node.dataset.name);
    if (!task) continue;
    const dim = dagFilter === "problems"
      ? !["FAILED", "CANCELLED", "INTERRUPTED"].includes(task.state) && task.skipReason !== "DEPENDENCY_FAILED"
      : dagFilter === "open"
        ? !["RUNNING", "PENDING", "READY"].includes(task.state)
        : false;
    node.classList.toggle("dim", dim);
  }
}

function applyDagCritical() {
  for (const node of $("dag-svg").querySelectorAll(".dag-node")) {
    node.classList.toggle("crit", dagCritical && dagState?.crit.nodes.has(node.dataset.name));
  }
  for (const edge of $("dag-svg").querySelectorAll(".dag-edge")) {
    edge.classList.toggle("crit", dagCritical && dagState?.crit.edges.has(edge.dataset.edge));
  }
}

function dagFit() {
  if (!dagState || dagView !== "graph") return;
  const canvas = $("dag-canvas");
  const width = canvas.clientWidth, height = canvas.clientHeight;
  if (!width || !height) return;
  const wide = width >= 1500;
  const maxScale = wide ? 1.45 : width >= 1000 ? 1.12 : 1;
  dagScale = Math.min(maxScale, (width - 48) / dagState.layout.width, (height - 48) / dagState.layout.height);
  dagTx = (width - dagState.layout.width * dagScale) / 2;
  dagTy = wide ? Math.max(22, (height - dagState.layout.height * dagScale) / 2) : 22;
  applyDagTransform();
}

function applyDagTransform() {
  const viewport = $("dag-svg").querySelector("#dag-viewport");
  if (viewport) viewport.setAttribute("transform", `translate(${dagTx} ${dagTy}) scale(${dagScale})`);
}

const skipReasonLabel = reason => ({
  CONDITION_FALSE: "Condition was false",
  DEPENDENCY_FAILED: "Blocked by a failed dependency",
  EMPTY_LOOP: "Loop was empty",
  ALL_ITEMS_SKIPPED: "All loop items were skipped",
  ARGUMENT_SKIP: "args.creates/removes condition",
  END_PLAY: "Stopped by meta: end_play"
}[reason] || reason || "");

const resultItemLabel = value => {
  if (value == null) return "null";
  if (typeof value === "string") return value;
  try { return JSON.stringify(value); } catch { return String(value); }
};

const outputText = value => !value ? "No output captured." : value;
const outputMeta = (text, truncated) => {
  const value = text || "";
  const lines = value ? value.split("\n").length : 0;
  const bytes = new TextEncoder().encode(value).length;
  return `${lines} lines · ${bytes} B` + (truncated ? " · truncated" : "");
};

function resultBlock(title, text, truncated, action) {
  const block = el("section", null, "result-block");
  const head = el("div", null, "result-block-head");
  head.append(el("strong", title, "result-block-title"), el("span", outputMeta(text, truncated), "result-meta"));
  if (truncated) head.append(el("span", "truncated", "result-meta"));
  block.append(head);
  if (!text) {
    block.append(el("p", action === "shell" || action === "command" ? "No output captured." : "No text result recorded.", "result-empty"));
    return block;
  }
  const pre = el("pre", text, "result-output");
  pre.tabIndex = 0;
  block.append(pre);
  return block;
}

function paintTaskResult(task) {
  const host = $("task-result");
  if (!host) return;
  host.replaceChildren();
  const result = task.result || null;
  const summary = el("div", null, "result-summary");
  const metric = (label, value) => {
    const cell = el("div", null, "result-metric");
    cell.append(el("span", label, "result-metric-label"));
    if (value instanceof Node) cell.append(value);
    else cell.append(el("strong", value == null ? "—" : String(value)));
    summary.append(cell);
  };
  const outcome = result?.outcome || task.outcome || task.state;
  metric("Outcome", badge(outcome));
  metric("Attempts", result?.attempts ?? task.attempts ?? 0);
  metric("Exit", result?.rc ?? task.exitCode ?? "—");
  metric("Duration", taskSeconds(task) == null ? "—" : formatSeconds(taskSeconds(task)));
  const skip = result?.skipReason || task.skipReason;
  if (skip) metric("Skipped", skipReasonLabel(skip));
  if (task.daemonHealth) metric("Daemon", task.daemonHealth);
  if (task.action) metric("Action", task.action);
  host.append(summary);
  if (task.error) host.append(el("div", task.error, "result-error"));
  if (!result) {
    host.append(el("p", "No detailed result is recorded for this task.", "result-empty"));
    return;
  }

  const outputs = Object.entries(result.outputs || task.outputs || {});
  if (outputs.length) {
    const block = el("section", null, "result-block");
    const head = el("div", null, "result-block-head");
    head.append(el("strong", "Outputs", "result-block-title"), el("span", `${outputs.length} declared`, "result-meta"));
    const table = el("table", null, "result-outputs");
    const tbody = el("tbody");
    for (const [key, value] of outputs) {
      const row = el("tr");
      row.append(el("td", key), el("td", value == null ? "—" : String(value)));
      tbody.append(row);
    }
    table.append(tbody);
    block.append(head, table);
    host.append(block);
  }

  const items = Array.isArray(result.results) ? result.results : [];
  if (items.length) {
    const loop = el("section", null, "result-block result-loop");
    const head = el("div", null, "result-block-head");
    head.append(el("strong", "Loop results", "result-block-title"), el("span", `${items.length} items`, "result-meta"));
    loop.append(head);
    items.forEach((item, index) => {
      const card = el("div", null, "result-item");
      const itemHead = el("div", null, "result-item-head");
      itemHead.append(
        el("strong", `Item ${index + 1} · ${resultItemLabel(item.item)}`),
        badge(item.outcome || (item.skipped ? "SKIPPED" : item.failed ? "FAILED" : "SUCCESS")),
        el("span", `${item.attempts ?? 0} attempts${item.rc == null ? "" : ` · exit ${item.rc}`}`, "result-meta")
      );
      if (item.skipReason || item.failed || item.skipped) {
        itemHead.append(el("span", item.skipReason ? skipReasonLabel(item.skipReason) : "", "result-meta"));
      }
      card.append(itemHead);
      const body = el("div", null, "result-item-body");
      if (task.action === "shell" || task.action === "command" || item.stdout || item.stderr) {
        body.append(resultBlock("stdout", item.stdout, item.stdoutTruncated, task.action));
        if (item.stderr || task.action === "shell" || task.action === "command") {
          body.append(resultBlock("stderr", item.stderr, item.stderrTruncated, task.action));
        }
      }
      if (item.outputs && Object.keys(item.outputs).length) {
        const values = el("div", null, "result-meta");
        values.textContent = "outputs: " + Object.entries(item.outputs).map(([k, v]) => `${k}=${v}`).join(", ");
        body.append(values);
      }
      if (body.childNodes.length) card.append(body);
      loop.append(card);
    });
    host.append(loop);
  } else if (task.action === "shell" || task.action === "command" || result.stdout || result.stderr) {
    host.append(resultBlock("stdout", result.stdout, result.stdoutTruncated, task.action));
    if (result.stderr || task.action === "shell" || task.action === "command") {
      host.append(resultBlock("stderr", result.stderr, result.stderrTruncated, task.action));
    }
  }
}

function paintDagTask(task) {
  $("dag-task-name").textContent = task.name;
  $("dag-task-state").replaceChildren(badge(task.state));
  const facts = $("dag-task-facts");
  facts.replaceChildren();
  const add = (label, value, cls) => {
    facts.append(el("dt", label));
    const dd = el("dd", value == null ? "—" : String(value), cls);
    facts.append(dd);
  };
  if (task.displayName && task.displayName !== task.name) add("Name", task.displayName);
  if (task.action) add("Action", task.action);
  if (task.outcome) add("Outcome", task.outcome);
  add("Needs", (task.needs || []).length ? task.needs.join(", ") : "— (root)");
  add("Started", task.startedAt ? shortTime(task.startedAt) : "not started");
  add("Duration", taskSeconds(task) == null ? "—" : formatSeconds(taskSeconds(task)));
  add("Exit", task.exitCode == null ? "—" : task.exitCode);
  add("Attempts", task.attempts ?? 0);
  const outputs = Object.entries(task.outputs || {});
  if (outputs.length) add("Outputs", outputs.map(([key, value]) => key + " = " + value).join("; "));
  if (task.error) add("Error", task.error, "dag-error");
  if (task.daemonError) add("Daemon", task.daemonError, "dag-error");
  if (task.skipReason) add("Skipped", skipReasonLabel(task.skipReason));
  for (const [index, item] of (task.result?.results || []).entries()) {
    add(`Item ${index + 1}`, `${JSON.stringify(item.item ?? null)} · ${item.outcome} · ${item.attempts} attempts`
      + (item.skipReason ? ` · ${skipReasonLabel(item.skipReason)}` : "") + (item.rc == null ? "" : ` · exit ${item.rc}`));
  }
  paintTaskResult(task);
}

function bindTaskSelection(node, name) {
  node.dataset.name = name;
  node.setAttribute("tabindex", "0");
  node.setAttribute("aria-controls", "task-inspector");
  node.addEventListener("click", () => openDagTask(name));
  node.addEventListener("keydown", event => {
    if (event.key !== "Enter" && event.key !== " ") return;
    event.preventDefault();
    openDagTask(name);
  });
}

function openDagTask(name, reveal = true) {
  if (!dagState || !dagState.byName.has(name)) return;
  if (selectedTask !== name) {
    $("task-log").textContent = "Loading output...";
    $("log-hint").hidden = true;
    $("task-details-panel").scrollTop = 0;
    $("task-result-panel").scrollTop = 0;
    $("task-log").scrollTop = 0;
  }
  selectedTask = name;
  paintDagTask(dagState.byName.get(name));
  const inspector = $("task-inspector");
  setInspectorVisible(true);
  markDagSelected();
  if (reveal) {
    $("task-inspector-title").focus({preventScroll: true});
    if (matchMedia("(max-width: 1119px)").matches) inspector.scrollIntoView({block: "start"});
    loadTaskLog();
  }
}

function closeTaskInspector() {
  if (!selectedTask) return;
  const view = $(dagView === "graph" ? "dag-svg" : dagView === "tasks" ? "dag-table" : "dag-timeline");
  const trigger = [...view.querySelectorAll("[data-name]")].find(node => node.dataset.name === selectedTask);
  selectedTask = null;
  logRequest++;
  setInspectorVisible(false);
  markDagSelected();
  (trigger?.getClientRects().length ? trigger : $("dag-title")).focus();
}

function renderDag(run, warning) {
  const tasks = Array.isArray(run.tasks) ? run.tasks : [];
  dagState = {run, tasks, byName: new Map(tasks.map(task => [task.name, task])), layout: layoutDag(tasks), crit: criticalPath(tasks)};
  $("dag-title").textContent = run.target || "Run";
  $("dag-state").replaceChildren(badge(run.state));
  const meta = $("dag-meta");
  meta.replaceChildren();
  const facts = [
    ["Workspace", run.workspace],
    ["Started", shortTime(run.startedAt)],
    ["Duration", duration(run.startedAt, run.finishedAt)],
    ["Concurrency", run.parallelism ?? "—"]
  ];
  for (const [label, value] of facts) {
    const item = el("span", null, "dag-meta-item");
    item.append(el("span", label, "dag-meta-label"), el("span", value == null ? "—" : String(value)));
    meta.append(item);
  }
  $("dag-browse").hidden = false;
  $("dag-browse").onclick = () => {
    if (hiddenWorkspaces.delete(run.workspace)) saveWorkspaces();
    openWorkspace(run.workspace, "workflows");
  };
  const counts = {done: 0, running: 0, failed: 0, skipped: 0, pending: 0, cancelled: 0};
  for (const task of tasks) {
    if (task.outcome === "SUCCESS" || task.state === "SUCCESS") counts.done++;
    else if (task.state === "CANCELLED" || task.state === "INTERRUPTED") counts.cancelled++;
    else if (task.state === "RUNNING") counts.running++;
    else if (task.state === "FAILED") counts.failed++;
    else if (task.state === "SKIPPED") counts.skipped++;
    else counts.pending++;
  }
  const stats = $("dag-stats");
  stats.replaceChildren();
  const addStat = (label, value, cls) => {
    const item = el("span", null, "dag-stat " + (cls || ""));
    item.append(el("span", label), el("strong", String(value)));
    stats.append(item);
  };
  addStat("Tasks", tasks.length, "total");
  addStat("Done", counts.done, "success");
  addStat("Running", counts.running, "active");
  addStat("Failed", counts.failed, "failed");
  addStat("Skipped", counts.skipped, "skipped");
  if (counts.cancelled) addStat("Cancelled / interrupted", counts.cancelled, "skipped");
  addStat("Pending", counts.pending, "pending");
  const crit = el("span", null, "dag-stat dag-crit-stat");
  crit.append(el("span", "Critical path"), el("strong", formatSeconds(dagState.crit.seconds)));
  stats.append(crit);
  stats.hidden = false;
  document.querySelector(".dag-workspace").classList.add("has-run");
  $("dag-empty").hidden = true;
  if (warning) {
    const note = el("p", warning, "warning");
    $("dag-stats").append(note);
  }
  if (selectedTask && !dagState.byName.has(selectedTask)) selectedTask = null;
  setInspectorVisible(Boolean(selectedTask));
  renderDagView();
  renderDagInsights();
  if (selectedTask) {
    paintDagTask(dagState.byName.get(selectedTask));
  }
}

function clearDag() {
  dagState = null;
  $("dag-title").textContent = "Select a run";
  $("dag-state").replaceChildren();
  $("dag-meta").replaceChildren();
  $("dag-stats").hidden = true;
  $("dag-stats").replaceChildren();
  $("dag-canvas").hidden = true;
  $("dag-timeline").hidden = true;
  $("dag-table").hidden = true;
  setInspectorVisible(false);
  $("dag-insights").hidden = true;
  $("dag-empty").hidden = false;
  $("dag-empty").replaceChildren(placeholder("Select a run", "Its dependency graph and logs will appear here."));
  document.querySelector(".dag-workspace").classList.remove("has-run");
}

function renderDagView() {
  if (!dagState) return;
  const graph = dagView === "graph", timeline = dagView === "timeline", table = dagView === "tasks";
  $("dag-canvas").hidden = !graph;
  $("dag-timeline").hidden = !timeline;
  $("dag-table").hidden = !table;
  if (graph) renderDagGraph();
  else if (timeline) renderDagTimeline();
  else renderDagTable();
}

function renderDagInsights() {
  const host = $("dag-insights");
  host.replaceChildren();
  if (!dagState) {
    host.hidden = true;
    return;
  }
  host.hidden = dagView !== "graph";
  if (host.hidden) return;
  const {crit, run, tasks, byName} = dagState;
  const critCell = el("div", null, "dag-insight");
  const critHead = el("h4", "Critical path");
  critHead.append(el("span", formatSeconds(crit.seconds), "dag-insight-value"));
  critCell.append(critHead);
  const chain = el("div", null, "dag-chain");
  crit.path.forEach((name, index) => {
    if (index) chain.append(el("span", "→", "dag-arrow-text"));
    const chip = el("button", name, "dag-chip");
    chip.type = "button";
    chip.onclick = () => openDagTask(name);
    chain.append(chip);
  });
  critCell.append(chain);

  const failCell = el("div", null, "dag-insight");
  failCell.append(el("h4", "Failure"));
  const failed = tasks.find(task => task.state === "FAILED" || task.state === "INTERRUPTED");
  const skipped = tasks.filter(task => task.skipReason === "DEPENDENCY_FAILED");
  if (failed) {
    const title = el("div", null, "dag-fail-title");
    title.append(el("strong", failed.name), el("span", [failed.exitCode != null ? "exit " + failed.exitCode : "failed", formatSeconds(taskSeconds(failed))].join(" · "), "dag-muted"));
    failCell.append(title);
    const reason = (failed.error || failed.daemonError || "No error message recorded.").split(";")[0];
    failCell.append(el("p", reason, "dag-fail-text"));
    if (skipped.length) failCell.append(el("p", "Skipped: " + skipped.map(task => task.name).join(", "), "dag-muted"));
  } else {
    failCell.append(el("p", "No failures in this run.", "dag-muted"));
  }

  const slotsCell = el("div", null, "dag-insight");
  const running = tasks.filter(task => task.state === "RUNNING").length;
  const pending = tasks.filter(task => task.state === "PENDING");
  const ready = pending.filter(task => (task.needs || []).every(name => {
    const dep = byName.get(name);
    return dep?.outcome === "SUCCESS" || (dep?.skipped && dep.skipReason !== "DEPENDENCY_FAILED");
  }));
  slotsCell.append(el("h4", "Slots and waiting"));
  slotsCell.append(el("p", `${running} running · ${run.parallelism ?? "?"} slots`, "dag-fail-title"));
  slotsCell.append(el("p", `${ready.length} ready · ${Math.max(0, pending.length - ready.length)} blocked · ${pending.length} pending`, "dag-muted"));
  host.append(critCell, failCell, slotsCell);
}

function dagOrder() {
  const order = [], seen = new Set();
  const visit = name => {
    if (seen.has(name) || !dagState.byName.has(name)) return;
    seen.add(name);
    for (const dep of dagState.byName.get(name).needs || []) visit(dep);
    order.push(name);
  };
  dagState.tasks.forEach(task => visit(task.name));
  return order;
}

function renderDagTimeline() {
  const host = $("dag-timeline");
  host.replaceChildren();
  if (!dagState) return;
  const {run, tasks, crit} = dagState;
  const starts = tasks.map(task => Date.parse(task.startedAt || "")).filter(Number.isFinite);
  const base = Date.parse(run.startedAt || "") || (starts.length ? Math.min(...starts) : Date.now());
  const end = run.finishedAt ? Date.parse(run.finishedAt) : Date.now();
  const span = Math.max(1000, end - base);
  const head = el("div", null, "dag-tl-head");
  head.append(el("span", "Task", "dag-tl-label"), el("span", "Elapsed", "dag-tl-axis-title"));
  const axis = el("div", null, "dag-tl-axis");
  for (let index = 0; index <= 4; index++) {
    const tick = el("span", index === 0 ? "0:00" : "+" + Math.round(span / 60000 * index / 4) + "m", "dag-tl-tick");
    tick.style.left = (index * 25) + "%";
    axis.append(tick);
  }
  host.append(head, axis);
  const order = dagOrder();
  for (const name of order) {
    const task = dagState.byName.get(name);
    if (!task) continue;
    const row = el("div", null, "dag-tl-row");
    if (task.name === selectedTask) row.classList.add("selected");
    const label = el("div", null, "dag-tl-label");
    const dot = el("span", null, "dag-tl-dot " + stateClass(task.state));
    label.append(dot, el("span", task.name));
    const track = el("div", null, "dag-tl-track");
    const start = Date.parse(task.startedAt || "");
    if (Number.isFinite(start)) {
      const left = Math.max(0, Math.min(100, (start - base) / span * 100));
      const finish = task.finishedAt ? Date.parse(task.finishedAt) : Date.now();
      const right = Math.max(left + 0.4, Math.min(100, (finish - base) / span * 100));
      const bar = el("span", null, "dag-tl-bar " + stateClass(task.state) + (crit.nodes.has(task.name) ? " crit" : ""));
      bar.style.left = left + "%";
      bar.style.width = Math.max(0.6, right - left) + "%";
      bar.title = `${task.name} · ${formatSeconds(taskSeconds(task))}`;
      track.append(bar);
    } else {
      const queued = el("span", "queued", "dag-tl-queued");
      track.append(queued);
    }
    row.append(label, track);
    bindTaskSelection(row, task.name);
    host.append(row);
  }
}

function setDagView(view) {
  if (!["graph", "timeline", "tasks"].includes(view)) return;
  dagView = view;
  for (const tab of document.querySelectorAll("[data-dag-view]")) {
    const selected = tab.dataset.dagView === view;
    tab.classList.toggle("selected", selected);
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
  }
  if (!dagState) return;
  renderDagView();
  renderDagInsights();
  if (view === "graph") setTimeout(dagFit, 30);
}

function renderDagTable() {
  const host = $("dag-table");
  host.replaceChildren();
  if (!dagState) return;
  const table = el("table", null, "dag-task-table");
  const thead = el("thead");
  const headRow = el("tr");
  for (const label of ["Task", "Action", "State", "Outcome", "Needs", "Started", "Duration", "Exit", "Attempts"]) {
    headRow.append(el("th", label));
  }
  thead.append(headRow);
  const body = el("tbody");
  for (const name of dagOrder()) {
    const task = dagState.byName.get(name);
    if (!task) continue;
    const row = el("tr", null, task.name === selectedTask ? "selected" : "");
    const nameCell = el("td");
    nameCell.append(el("strong", task.name));
    row.append(nameCell);
    row.append(el("td", task.action || "—"));
    const stateCell = el("td");
    stateCell.append(badge(task.state));
    row.append(stateCell);
    const outcomeCell = el("td");
    if (task.outcome) outcomeCell.append(badge(task.outcome));
    else outcomeCell.append("—");
    row.append(outcomeCell);
    const needsCell = el("td");
    if ((task.needs || []).length) {
      for (const dep of task.needs) needsCell.append(el("span", dep, "dag-need"));
    } else {
      needsCell.append("—");
    }
    row.append(needsCell);
    row.append(el("td", task.startedAt ? shortTime(task.startedAt) : "—"));
    row.append(el("td", taskSeconds(task) == null ? "—" : formatSeconds(taskSeconds(task))));
    row.append(el("td", task.exitCode == null ? "—" : String(task.exitCode)));
    row.append(el("td", String(task.attempts ?? 0)));
    bindTaskSelection(row, task.name);
    body.append(row);
  }
  table.append(thead, body);
  host.append(table);
}

async function loadTaskLog() {
  const request = ++logRequest;
  const runId = selectedRun, task = selectedTask;
  if (!runId || !task) return;
  const hint = $("log-hint");
  try {
    const log = await get(`/api/runs/${encodeURIComponent(runId)}/logs/${encodeURIComponent(task)}`);
    if (request !== logRequest || runId !== selectedRun || task !== selectedTask) return;
    const output = $("task-log");
    const text = log.text || "No output yet.";
    if (text !== output.textContent) {
      const scroll = output.scrollTop;
      output.textContent = text;
      output.scrollTop = $("follow-log").checked ? output.scrollHeight : scroll;
    }
    hint.textContent = "Showing the most recent 64 KiB of output.";
    hint.hidden = !log.truncated;
  } catch (error) {
    if (request !== logRequest || runId !== selectedRun || task !== selectedTask) return;
    hint.textContent = "Could not load output: " + error.message;
    hint.hidden = false;
    if ($("task-log").textContent === "Loading output...") $("task-log").textContent = "";
  }
}

function showError(error) {
  $("error").textContent = error.message || String(error);
  $("error").hidden = false;
}

async function refresh() {
  if (busy) return;
  busy = true;
  try {
    const data = await get("/api/runs");
    latestRuns = data.runs || [];
    renderWorkspaces();
    renderSummary();
    updateSearchSummary();
    updateVisibleRuns();
    if (page === "runs") await renderRun();
    $("error").hidden = true;
    $("updated").textContent = "Updates automatically";
    $("updated").title = "Last updated " + new Date().toLocaleTimeString();
  } catch (error) {
    showError(error);
    $("updated").textContent = "Refresh failed";
    $("updated").removeAttribute("title");
  } finally {
    busy = false;
  }
}

function updateVisibleRuns() {
  const visible = filteredRuns();
  if (awaitingSubmittedRun && visible.some(item => item.run.id === awaitingSubmittedRun)) {
    awaitingSubmittedRun = null;
  }
  const changed = !awaitingSubmittedRun && !visible.some(item => item.run.id === selectedRun)
    && selectRun(visible[0]?.run.id || null);
  renderList(visible);
  return changed;
}

function syncFilterButton() {
  const button = $("toggle-run-filters");
  button.classList.toggle("has-filters", activeFilter !== "all");
  button.setAttribute("aria-expanded", String(!$("run-tools").hidden));
}

function setRunFilter(value) {
  activeFilter = value;
  for (const filter of document.querySelectorAll("[data-filter]")) {
    const selected = filter.dataset.filter === value;
    filter.classList.toggle("selected", selected);
    filter.setAttribute("aria-pressed", String(selected));
  }
  syncFilterButton();
}

function setRunFilters(visible) {
  $("run-tools").hidden = !visible;
  syncFilterButton();
}

$("toggle-run-filters").addEventListener("click", () => setRunFilters($("run-tools").hidden));
document.querySelectorAll("[data-filter]").forEach(button => {
  button.addEventListener("click", () => {
    setRunFilter(button.dataset.filter);
    if (updateVisibleRuns()) renderRun().catch(showError);
  });
});
function updateSearchSummary() {
  const query = $("global-search").value.trim();
  const summary = $("search-summary");
  if (!query) {
    summary.hidden = true;
    return;
  }
  const workspaces = document.querySelectorAll("#workspace-list .workspace-row").length - 1;
  const runs = filteredRuns().length;
  const chats = document.querySelectorAll("#workspace-list .agent-session").length;
  summary.textContent = `${workspaces} workspace${workspaces === 1 ? "" : "s"} · ${chats} chat${chats === 1 ? "" : "s"} · ${runs} run${runs === 1 ? "" : "s"}`;
  summary.hidden = false;
}
function applySearch() {
  renderSummary();
  renderWorkspaces();
  if (updateVisibleRuns()) renderRun().catch(showError);
  updateSearchSummary();
}
$("global-search").addEventListener("input", () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(applySearch, 120);
});
$("global-search").addEventListener("keydown", event => {
  if (event.key !== "Escape" || !event.target.value) return;
  event.preventDefault();
  clearTimeout(searchTimer);
  event.target.value = "";
  applySearch();
});
document.addEventListener("keydown", event => {
  if (event.key !== "/" || event.metaKey || event.ctrlKey || event.altKey) return;
  const tag = event.target.tagName;
  if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || event.target.isContentEditable) return;
  event.preventDefault();
  revealWorkspaces();
  $("global-search").focus();
});
$("refresh-button").addEventListener("click", refresh);

function bindTabs(tabs, select) {
  for (const [index, tab] of tabs.entries()) {
    tab.addEventListener("click", () => select(tab));
    tab.addEventListener("keydown", event => {
      let next;
      if (event.key === "ArrowRight") next = (index + 1) % tabs.length;
      else if (event.key === "ArrowLeft") next = (index + tabs.length - 1) % tabs.length;
      else if (event.key === "Home") next = 0;
      else if (event.key === "End") next = tabs.length - 1;
      else return;
      event.preventDefault();
      select(tabs[next]);
      tabs[next].focus();
    });
  }
}

bindTabs(document.querySelectorAll("[data-dag-view]"), tab => setDagView(tab.dataset.dagView));
const sessionTabs = document.querySelectorAll("#session-tabs [role=tab]");
bindTabs(sessionTabs, tab => showPage($(tab.getAttribute("aria-controls")).dataset.page));
$("dag-critical").addEventListener("change", event => {
  dagCritical = event.target.checked;
  applyDagCritical();
});
$("dag-filter").addEventListener("change", event => {
  dagFilter = event.target.value;
  applyDagFilter();
  if (dagView === "tasks") renderDagTable();
});
$("dag-fit").addEventListener("click", dagFit);
$("dag-zoom-in").addEventListener("click", () => {
  dagScale = Math.min(2.4, dagScale * 1.15);
  applyDagTransform();
});
$("dag-zoom-out").addEventListener("click", () => {
  dagScale = Math.max(0.4, dagScale / 1.15);
  applyDagTransform();
});
const dagCanvas = $("dag-canvas");
dagCanvas.addEventListener("wheel", event => {
  if (!dagState || dagView !== "graph") return;
  event.preventDefault();
  const rect = dagCanvas.getBoundingClientRect();
  const mx = event.clientX - rect.left, my = event.clientY - rect.top;
  const next = Math.max(0.4, Math.min(2.4, dagScale * (event.deltaY < 0 ? 1.1 : 0.9)));
  dagTx = mx - (mx - dagTx) * (next / dagScale);
  dagTy = my - (my - dagTy) * (next / dagScale);
  dagScale = next;
  applyDagTransform();
}, {passive: false});
dagCanvas.addEventListener("pointerdown", event => {
  if (event.target.closest(".dag-node") || !dagState) return;
  dagDrag = {x: event.clientX, y: event.clientY, tx: dagTx, ty: dagTy};
  dagCanvas.classList.add("dragging");
  dagCanvas.setPointerCapture(event.pointerId);
});
dagCanvas.addEventListener("pointermove", event => {
  if (!dagDrag) return;
  dagTx = dagDrag.tx + event.clientX - dagDrag.x;
  dagTy = dagDrag.ty + event.clientY - dagDrag.y;
  applyDagTransform();
});
dagCanvas.addEventListener("pointerup", () => {
  dagDrag = null;
  dagCanvas.classList.remove("dragging");
});
$("task-inspector-close").addEventListener("click", closeTaskInspector);
const taskTabs = document.querySelectorAll("[data-task-view]");
bindTabs(taskTabs, selectedTab => {
  for (const tab of taskTabs) {
    const selected = tab === selectedTab;
    tab.classList.toggle("selected", selected);
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
    $(tab.getAttribute("aria-controls")).hidden = !selected;
  }
  if (selectedTab.dataset.taskView === "log" && $("follow-log").checked) {
    $("task-log").scrollTop = $("task-log").scrollHeight;
  }
});
$("follow-log").addEventListener("change", event => {
  if (event.target.checked) $("task-log").scrollTop = $("task-log").scrollHeight;
});
$("copy-log").addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText($("task-log").textContent);
    $("copy-log").title = "Copied";
    $("copy-log").classList.add("copied");
    setTimeout(() => {
      $("copy-log").title = "Copy output";
      $("copy-log").classList.remove("copied");
    }, 1200);
  } catch {
    $("copy-log").title = "Could not copy output";
  }
});
new ResizeObserver(dagFit).observe(dagCanvas);

const workspaceKey = "devpulse.workspace-list.v1";
function readWorkspaces() {
  try { return JSON.parse(localStorage.getItem(workspaceKey)) || {}; }
  catch { return {}; }
}

const preferences = readWorkspaces();
const paths = values => new Set(Array.isArray(values) ? values.filter(value => typeof value === "string" && value) : []);
const savedWorkspaces = paths(preferences.saved), hiddenWorkspaces = paths(preferences.hidden);
const archivedWorkspaces = paths(preferences.archived);
const collapsedWorkspaces = paths(preferences.collapsed);
const workspaceLabels = new Map(Object.entries(preferences.labels || {}).filter(([, label]) => typeof label === "string" && label));
let showArchived = false, actionPath = "", actionTrigger = null, renamePath = "";
let page = "runs", workspace = typeof preferences.selected === "string" ? preferences.selected : "";
let workflowId = null, workflowSource = null, workspaceListKey = "", searchTimer = 0;
let workflowRequest = 0, workflowDetailRequest = 0;
let systemView = "", systemRequest = 0;

function saveWorkspaces() {
  try {
    localStorage.setItem(workspaceKey, JSON.stringify({
      selected: workspace, saved: [...savedWorkspaces], hidden: [...hiddenWorkspaces],
      archived: [...archivedWorkspaces], collapsed: [...collapsedWorkspaces], labels: Object.fromEntries(workspaceLabels)
    }));
    return true;
  } catch { return false; }
}

function workspaceName(path) {
  return path.split(/[\\/]/).filter(Boolean).at(-1) || path;
}

function workspaceLabel(path) {
  return workspaceLabels.get(path) || workspaceName(path);
}

function folderIcon() {
  const ns = "http://www.w3.org/2000/svg";
  const icon = document.createElementNS(ns, "svg");
  icon.setAttribute("viewBox", "0 0 16 16");
  icon.setAttribute("class", "workspace-folder");
  icon.setAttribute("aria-hidden", "true");
  const use = document.createElementNS(ns, "use");
  use.setAttribute("href", "#dsh-icon-folder");
  icon.append(use);
  return icon;
}

function announceWorkspace(message) {
  $("workspace-note").textContent = message;
  $("workspace-note").hidden = false;
}

function renderWorkspaces() {
  const list = $("workspace-list");
  const query = $("global-search").value.trim().toLowerCase();
  $("session-tabs").hidden = !workspace || archivedWorkspaces.has(workspace);
  document.querySelector(".run-panel").hidden = page !== "runs" && !query;
  const available = new Set([...savedWorkspaces, ...latestRuns.map(item => item.workspace)]);
  const chats = new Map();
  for (const session of agentSessions) {
    if (!session.workspace) continue;
    available.add(session.workspace);
    if (query && ![session.title, session.workspace, workspaceLabel(session.workspace)].join(" ").toLowerCase().includes(query)) continue;
    if (!chats.has(session.workspace)) chats.set(session.workspace, []);
    chats.get(session.workspace).push(session);
  }
  if (workspace) available.add(workspace);
  const matchingRunWorkspaces = new Set(latestRuns.filter(item => runMatches(item, query)).map(item => item.workspace));
  const visible = [...available].filter(path => !hiddenWorkspaces.has(path)
    && archivedWorkspaces.has(path) === showArchived
    && (!query || (path + " " + workspaceLabel(path)).toLowerCase().includes(query) || matchingRunWorkspaces.has(path) || chats.has(path)));
  const visibleSet = new Set(visible);
  const pinned = [...savedWorkspaces].filter(path => visibleSet.has(path));
  const recent = [...available].filter(path => path && !savedWorkspaces.has(path) && visibleSet.has(path));
  const groups = showArchived
    ? [["Archived", [...visible]]]
    : [["Pinned", pinned], ["Recent", recent]];
  const key = JSON.stringify([workspace, page, agentSelected, [...collapsedWorkspaces], [...chats], agentPermissions.map(p => p.sessionId), showArchived,
    groups.map(([label, items]) => [label, items.map(path => [path, workspaceLabels.get(path)])]), query]);
  if (key === workspaceListKey || $("workspace-actions").matches(":popover-open")) return;
  workspaceListKey = key;
  const active = document.activeElement;
  const focused = list.contains(active) ? active.dataset.focus : null;
  const sidebarContent = list.closest(".sidebar-content");
  const scrollTop = sidebarContent.scrollTop;
  list.replaceChildren();
  const scope = $("workspace-scope");
  scope.textContent = workspace ? workspaceLabel(workspace) : "All workspaces";
  scope.title = workspace;

  function appendRow(path) {
    const selected = path === workspace;
    const row = el("div", null, "workspace-row" + (selected ? " selected" : ""));
    const expanded = !collapsedWorkspaces.has(path) || !!query;
    if (path && !showArchived) {
      const toggle = el("button", null, "workspace-icon workspace-toggle");
      toggle.append(svgIcon("chevron"));
      toggle.dataset.focus = "toggle:" + path;
      toggle.setAttribute("aria-expanded", String(expanded));
      toggle.setAttribute("aria-label", "Toggle chats for " + workspaceLabel(path));
      toggle.disabled = !!query;
      toggle.onclick = () => {
        if (expanded) collapsedWorkspaces.add(path);
        else collapsedWorkspaces.delete(path);
        saveWorkspaces();
        renderWorkspaces();
      };
      row.append(toggle);
    }
    const button = el("button", null, "workspace-select");
    button.type = "button";
    button.dataset.focus = "select:" + path;
    button.setAttribute("aria-pressed", String(selected));
    button.title = path || "All workspaces";
    const entry = el("span", null, "workspace-entry");
    entry.append(el("span", path ? workspaceLabel(path) : "All workspaces", "workspace-name"));
    if (path) {
      entry.append(el("span", path, "workspace-path"));
      button.append(folderIcon());
    }
    button.append(entry);
    button.onclick = () => {
      if (!path || showArchived) openWorkspace(path, "runs");
      else openChat(path);
    };
    row.append(button);
    if (!showArchived) {
      const action = el("button", null, "workspace-icon");
      action.append(svgIcon(path ? "plus" : "folder"));
      action.title = path ? "New chat in " + workspaceLabel(path) : "Browse personal workflows";
      action.setAttribute("aria-label", action.title);
      action.onclick = () => path ? openChat(path) : openWorkspace("", "workflows");
      row.append(action);
    }
    if (path) {
      const more = el("button", null, "workspace-icon");
      more.type = "button";
      more.append(svgIcon("more"));
      more.dataset.focus = "actions:" + path;
      more.title = "Workspace actions";
      more.setAttribute("aria-label", "Actions for " + workspaceLabel(path));
      more.setAttribute("aria-controls", "workspace-actions");
      more.setAttribute("aria-expanded", "false");
      more.onclick = () => openWorkspaceActions(path, more);
      row.append(more);
    }
    list.append(row);
    if (path && expanded && !showArchived) {
      const children = el("div", null, "agent-session-list");
      const sessions = chats.get(path) || [];
      for (const session of sessions) {
        const chat = el("button", null, "agent-session");
        chat.dataset.focus = "chat:" + session.id;
        chat.title = session.title || session.id;
        chat.append(el("span", chat.title));
        if (selected && session.id === agentSelected) {
          chat.classList.add("selected");
          chat.setAttribute("aria-current", "page");
        }
        const pending = agentPermissions.some(p => p.sessionId === session.id);
        if (pending || session.state !== "IDLE") chat.append(el("small", pending ? "Approval needed" : session.state));
        chat.onclick = () => openChat(path, session.id);
        children.append(chat);
      }
      if (selected && !sessions.length && !query) children.append(el("span", "No chats yet", "workspace-note"));
      if (children.childElementCount) list.append(children);
    }
  }

  appendRow("");
  for (const [label, paths] of groups) {
    if (!paths.length) continue;
    list.append(el("h3", label, "workspace-group-title"));
    for (const path of paths.sort((a, b) => workspaceLabel(a).localeCompare(workspaceLabel(b)))) appendRow(path);
  }
  if (!visible.length) list.append(el("p", query ? "No matching workspaces."
    : showArchived ? "No archived workspaces." : "Add a folder or run a workflow to get started.", "workspace-note"));
  sidebarContent.scrollTop = scrollTop;
  if (focused) [...list.querySelectorAll("[data-focus]")].find(node => node.dataset.focus === focused)?.focus({preventScroll: true});
  updateSearchSummary();
}

function pageError(id, error) {
  $(id).textContent = error.message || String(error);
  $(id).hidden = false;
}

function placeholder(title, description) {
  const node = el("div", null, "empty");
  node.append(el("strong", title), el("span", description));
  return node;
}

function showPage(name) {
  page = name;
  toggleMobileWorkspaces(false);
  document.body.classList.toggle("chat-view", name === "agent");
  $("run-overview").hidden = name !== "runs";
  for (const tab of sessionTabs) {
    const view = $(tab.getAttribute("aria-controls"));
    const selected = view.dataset.page === name;
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
    view.hidden = !selected;
  }
  $("agent-debug").open = $("agent-settings").open = false;
  updateChat();
  renderWorkspaces();
  if (name === "runs") refresh();
  if (name === "workflows") loadWorkflows();
  if (name === "agent") {
    loadAgent();
    loadAgentEvents();
  }
}

let agentSelected = "", agentAfter = 0, agentMode = "";
let agentSessions = [], agentPermissions = [], agentLoading = false, agentSending = false;
let agentGeneration = 0, agentReading = null;
const agentReplies = new Map(), agentDrafts = new Map();
const promptBox = $("agent-prompt");
const agentPath = id => "/api/opencode/sessions/" + encodeURIComponent(id);
function agentError(error) {
  $("agent-error").textContent = error.message || String(error);
  $("agent-error").hidden = false;
}
async function loadAgent() {
  if (agentLoading) return;
  agentLoading = true;
  try {
    const [status, sessions, permissions] = await Promise.all([
      get("/api/opencode/status"),
      get("/api/opencode/sessions"),
      get("/api/opencode/permissions")
    ]);
    if (agentMode !== status.mode) {
      agentMode = status.mode;
      $("agent-mode-select").value = agentMode;
    }
    $("agent-directory").hidden = $("agent-channel").hidden = agentMode !== "bridge";
    $("agent-endpoint").textContent = agentMode === "direct" ? status.url : status.bridgeRoot;
    agentSessions = sessions.reverse();
    agentPermissions = permissions;
    renderWorkspaces();
    updateSearchSummary();
    updateChat();
  } catch (error) {
    agentError(error);
  } finally {
    agentLoading = false;
  }
}
function updateChat() {
  const current = agentSessions.find(item => item.id === agentSelected);
  const canChat = !!workspace && !archivedWorkspaces.has(workspace);
  const title = current?.title || (canChat && page === "agent" ? "New chat" : "");
  $("agent-conversation-title").textContent = title;
  $("agent-conversation-title").title = title;
  $("agent-context").textContent = canChat ? workspace : "Select a workspace to chat with OpenCode.";
  $("agent-choose").hidden = canChat;
  $("agent-prompt-form").hidden = !canChat;
  $("agent-settings").hidden = !canChat;
  $("agent-debug").hidden = !agentSelected;
  $("agent-mode").textContent = "OpenCode · " + (current?.mode || agentMode || "…");
  $("agent-session-state").textContent = agentSending ? "Sending…" :
    current?.state === "RUNNING" ? "Working…" : current?.state === "WAITING_PERMISSION" ? "Approval needed" : "";
  $("agent-stop").hidden = !current || current.state === "IDLE";
  $("agent-welcome").hidden = !!agentSelected;
  $("agent-create-run").disabled = !canChat || agentSending || !agentMode;
  $("agent-send").disabled = !canChat || agentSending || !agentMode || !promptBox.value.trim();
  renderAgentPermissions(agentPermissions.filter(item => item.sessionId === agentSelected));
}
function openChat(path, id = "") {
  if (!path || archivedWorkspaces.has(path)) return;
  collapsedWorkspaces.delete(path);
  if ($("global-search").value) {
    $("global-search").value = "";
    applySearch();
  }
  openWorkspace(path, "agent");
  selectAgent(id);
  saveWorkspaces();
}
let draftKey = "new:" + workspace;
function selectAgent(id, created = false) {
  if (created && !agentSelected) agentDrafts.delete(draftKey);
  else agentDrafts.set(draftKey, promptBox.value);
  draftKey = id ? "chat:" + id : "new:" + workspace;
  if (!created || agentSelected) promptBox.value = agentDrafts.get(draftKey) || "";
  resizePrompt();
  agentGeneration++;
  agentSelected = id;
  agentAfter = 0;
  agentReplies.clear();
  $("agent-events").replaceChildren();
  $("agent-messages").replaceChildren();
  $("agent-error").hidden = true;
  $("agent-debug").open = $("agent-settings").open = false;
  renderWorkspaces();
  updateChat();
  if (page === "agent") {
    loadAgentEvents();
    promptBox.focus();
  }
}
function appendChatEvent(event) {
  const messages = $("agent-messages");
  const data = event.data?.data || event.data || {};
  if (event.kind === "chat.user") {
    messages.append(el("div", data.text, "chat-message user"));
  } else if (event.kind === "session.text.delta" || event.kind === "session.text.ended") {
    const key = JSON.stringify([data.assistantMessageID, data.ordinal ?? 0]);
    let reply = agentReplies.get(key);
    const text = data.delta ?? data.text;
    if (typeof text !== "string" || !text) return;
    if (!reply) {
      reply = el("div", "", "chat-message assistant");
      agentReplies.set(key, reply);
      messages.append(reply);
    }
    if (event.kind === "session.text.ended") reply.textContent = text;
    else reply.append(text);
  } else if (["session.execution.failed", "session.execution.interrupted", "bridge.error", "chat.send.failed"].includes(event.kind)) {
    messages.append(el("p", data.error?.message || data.message || event.kind, "chat-note"));
  }
}
async function loadAgentEvents() {
  const generation = agentGeneration;
  if (!agentSelected || agentReading === generation) return;
  agentReading = generation;
  try {
    while (page === "agent") {
      const events = await get(agentPath(agentSelected) + "/events?after=" + agentAfter + "&limit=500");
      if (generation !== agentGeneration || !events.length) return;
      const thread = $("agent-thread"), raw = $("agent-events");
      const follow = thread.scrollHeight - thread.scrollTop - thread.clientHeight < 64;
      if (events[0].seq > agentAfter + 1) {
        $("agent-messages").append(el("p", "Earlier events are no longer available.", "chat-note"));
      }
      for (const event of events) {
        if (event.seq <= agentAfter) continue;
        agentAfter = event.seq;
        appendChatEvent(event);
        raw.append(el("div", `#${event.seq} ${event.kind}\n${JSON.stringify(event.data)}\n\n`));
        if (raw.childElementCount > 500) raw.firstElementChild.remove();
      }
      if (follow) thread.scrollTop = thread.scrollHeight;
      if (events.length < 500) break;
    }
  } catch (error) {
    if (generation === agentGeneration) agentError(error);
  } finally {
    if (agentReading === generation) agentReading = null;
  }
}
function renderAgentPermissions(permissions) {
  const host = $("agent-permissions");
  const key = JSON.stringify(permissions.map(item => [item.sessionId, item.requestId]));
  if (host.dataset.key === key) return;
  host.dataset.key = key;
  host.replaceChildren();
  if (!permissions.length) return;
  for (const permission of permissions) {
    const card = el("div", null, "agent-permission");
    card.append(el("strong", permission.action || "Permission"));
    card.append(el("span", (permission.resources || []).join("\n")));
    if (permission.message) card.append(el("span", permission.message));
    const actions = el("div", null, "agent-permission-actions");
    for (const decision of ["once", "always", "reject"]) {
      const button = el("button", null, "workspace-button");
      button.type = "button";
      button.textContent = decision;
      button.onclick = () => replyAgentPermission(permission, decision);
      actions.append(button);
    }
    card.append(actions);
    host.append(card);
  }
}
async function replyAgentPermission(permission, decision) {
  try {
    await postJson(agentPath(permission.sessionId) + "/permissions/" + encodeURIComponent(permission.requestId) + "/reply", {decision});
    await loadAgent();
  } catch (error) {
    $("agent-error").textContent = error.message || String(error);
    $("agent-error").hidden = false;
  }
}
async function sendAgentPrompt(createOnly = false) {
  const text = promptBox.value.trim();
  if (!workspace || archivedWorkspaces.has(workspace) || agentSending || !agentMode || (!createOnly && !text)) return;
  let generation = agentGeneration;
  let id = agentSelected;
  let sentDraft = draftKey;
  agentSending = true;
  promptBox.readOnly = true;
  $("agent-error").hidden = true;
  updateChat();
  try {
    if (!id || createOnly) {
      const created = await postJson("/api/opencode/sessions", {
        title: $("agent-title").value.trim() || Array.from(text).slice(0, 48).join("") || "New chat",
        workspace,
        directory: agentMode === "direct" ? workspace : $("agent-directory").value.trim() || null,
        channel: agentMode === "bridge" ? $("agent-channel").value.trim() || null : null
      });
      id = created.id;
      agentSessions = [created, ...agentSessions.filter(item => item.id !== created.id)];
      if (generation === agentGeneration) {
        $("agent-title").value = $("agent-channel").value = "";
        selectAgent(id, true);
        generation = agentGeneration;
        sentDraft = draftKey;
      }
      if (createOnly) return;
    }
    await postJson(agentPath(id) + "/prompt", {text});
    agentDrafts.delete(sentDraft);
    if (generation !== agentGeneration) return;
    promptBox.value = "";
    $("agent-thread").scrollTop = $("agent-thread").scrollHeight;
    loadAgentEvents();
  } catch (error) {
    if (generation === agentGeneration) agentError(error);
    else announceWorkspace(error.message);
  } finally {
    agentSending = false;
    promptBox.readOnly = false;
    resizePrompt();
    updateChat();
    loadAgent();
    if (page === "agent" && generation === agentGeneration) promptBox.focus();
  }
}
function resizePrompt() {
  promptBox.style.height = "auto";
  if (promptBox.scrollHeight) promptBox.style.height = promptBox.scrollHeight + "px";
}
promptBox.addEventListener("input", () => {
  resizePrompt();
  $("agent-send").disabled = agentSending || !agentMode || !promptBox.value.trim();
});
promptBox.addEventListener("keydown", event => {
  if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    sendAgentPrompt();
  }
});
$("agent-choose").onclick = () => {
  revealWorkspaces();
  setArchiveFilter(false);
  $("global-search").value = "";
  applySearch();
  const first = $("workspace-list").querySelector(".workspace-toggle + .workspace-select");
  if (first) first.focus();
  else $("add-workspace").click();
};
$("agent-create-run").onclick = () => sendAgentPrompt(true);
$("agent-stop").onclick = async () => {
  try {
    await postJson(agentPath(agentSelected) + "/interrupt", {});
    loadAgent();
  } catch (error) { agentError(error); }
};
$("agent-mode-apply").addEventListener("click", async () => {
  try {
    await postJson("/api/opencode/mode", {mode: $("agent-mode-select").value});
    agentMode = "";
    await loadAgent();
  } catch (error) {
    $("agent-error").textContent = error.message || String(error);
    $("agent-error").hidden = false;
  }
});
$("agent-prompt-form").addEventListener("submit", event => { event.preventDefault(); sendAgentPrompt(); });
setInterval(() => {
  if (document.hidden) return;
  loadAgent();
  if (page === "agent") loadAgentEvents();
}, 800);

function workflowPath(id, source) {
  return "/api/workflows/" + encodeURIComponent(id) + "?preview=true&source=" + encodeURIComponent(source)
    + (workspace ? "&workspace=" + encodeURIComponent(workspace) : "");
}

function openWorkspace(value, destination = page) {
  toggleMobileWorkspaces(false);
  if (value !== workspace) {
    awaitingSubmittedRun = null;
    workspace = value;
    $("agent-directory").value = $("agent-channel").value = $("agent-title").value = "";
    if (destination !== "agent" || !value) selectAgent("");
    $("global-search").value = "";
    if (value) setArchiveFilter(archivedWorkspaces.has(value));
    workflowId = null;
    workflowSource = null;
    saveWorkspaces();
    renderSummary();
    updateSearchSummary();
    if (updateVisibleRuns() && page === "runs" && destination === page) renderRun().catch(showError);
  }
  if (destination === "workflows" || destination !== page) showPage(destination);
  else renderWorkspaces();
}

let workflowSubmitting = false, awaitingSubmittedRun = null;

function updateWorkflowRunButton() {
  const button = $("run-workflow");
  if (!button) return;
  button.disabled = workflowSubmitting || button.dataset.runnable !== "true";
  button.textContent = workflowSubmitting ? "Submitting…" : "Run workflow";
}

async function submitWorkflow(directory, source, name) {
  if (!directory || workflowSubmitting) return;
  workflowSubmitting = true;
  updateWorkflowRunButton();
  $("workflow-error").hidden = true;
  try {
    const {runId} = await postJson("/api/runs", {execution: {directory}, workflow: {source, name}});
    if (typeof runId !== "string" || !runId) {
      throw new Error("The server did not return a run ID. Check run history before trying again.");
    }
    openWorkspace(directory, "runs");
    $("global-search").value = "";
    setRunFilter("all");
    awaitingSubmittedRun = runId;
    selectRun(runId);
    updateVisibleRuns();
    updateSearchSummary();
    if (minimizedPanels.has("dag-workspace")) applyPanelMinimized("dag-workspace", false);
    $("dag-title").focus();
    renderRun().catch(showError);
  } catch (error) {
    if (page === "workflows") pageError("workflow-error", error);
    else showError(error);
  } finally {
    workflowSubmitting = false;
    updateWorkflowRunButton();
  }
}

function setArchiveFilter(active) {
  showArchived = active;
  const button = $("show-archived");
  const label = active ? "Show active workspaces" : "Show archived workspaces";
  button.setAttribute("aria-pressed", String(active));
  button.title = label;
  $("workspace-title").textContent = active ? "Archived workspaces" : "Workspaces";
}

function workspaceActionButton(path) {
  return [...$("workspace-list").querySelectorAll("[data-focus]")].find(node => node.dataset.focus === "actions:" + path);
}

const workspaceActions = $("workspace-actions");
function openWorkspaceActions(path, trigger) {
  if (workspaceActions.matches(":popover-open")) {
    const same = path === actionPath;
    workspaceActions.hidePopover();
    if (same) return;
  }
  actionPath = path;
  actionTrigger = trigger;
  $("archive-workspace").textContent = archivedWorkspaces.has(path) ? "Restore workspace" : "Archive workspace";
  workspaceActions.showPopover({source: trigger});
  const anchor = trigger.getBoundingClientRect();
  const {width, height} = workspaceActions.getBoundingClientRect();
  const below = anchor.bottom + 5;
  workspaceActions.style.left = Math.max(8, Math.min(anchor.left, window.innerWidth - width - 8)) + "px";
  workspaceActions.style.top = Math.max(8, below + height <= window.innerHeight - 8 ? below : anchor.top - height - 5) + "px";
  trigger.setAttribute("aria-expanded", "true");
  workspaceActions.querySelector("button").focus({preventScroll: true});
}

workspaceActions.addEventListener("beforetoggle", event => {
  if (event.newState === "closed") actionTrigger?.setAttribute("aria-expanded", "false");
});
window.addEventListener("resize", () => {
  if (workspaceActions.matches(":popover-open")) workspaceActions.hidePopover();
});

function saveWorkspaceChange(message) {
  announceWorkspace(saveWorkspaces() ? message : message + " Browser storage is unavailable; this change lasts for this session.");
  renderWorkspaces();
}

const workspaceNameDialog = $("workspace-name-dialog");
workspaceNameDialog.addEventListener("close", () => workspaceActionButton(renamePath)?.focus({preventScroll: true}));
$("cancel-workspace-name").addEventListener("click", () => workspaceNameDialog.close());
$("workspace-name-form").addEventListener("submit", event => {
  event.preventDefault();
  const value = $("workspace-name-input").value.trim();
  if (value) {
    workspaceLabels.set(renamePath, value);
    savedWorkspaces.add(renamePath);
  } else {
    workspaceLabels.delete(renamePath);
  }
  saveWorkspaceChange(value ? "Workspace renamed in this list." : "Default display name restored.");
  if (updateVisibleRuns()) renderRun().catch(showError);
  workspaceNameDialog.close();
});

for (const button of workspaceActions.querySelectorAll("[data-workspace-action]")) {
  button.addEventListener("click", async () => {
    const path = actionPath;
    workspaceActions.hidePopover();
    switch (button.dataset.workspaceAction) {
      case "rename":
        renamePath = path;
        $("workspace-name-input").value = workspaceLabels.get(path) || "";
        workspaceNameDialog.showModal();
        break;
      case "copy":
        try {
          await navigator.clipboard.writeText(path);
          announceWorkspace("Directory path copied.");
        } catch {
          announceWorkspace("Could not copy the path. " + path);
        }
        break;
      case "runs":
      case "workflows":
        openWorkspace(path, button.dataset.workspaceAction);
        break;
      case "archive":
        if (archivedWorkspaces.delete(path)) {
          savedWorkspaces.add(path);
          saveWorkspaceChange("Workspace restored to the active list.");
        } else {
          archivedWorkspaces.add(path);
          savedWorkspaces.add(path);
          if (workspace === path) openWorkspace("");
          saveWorkspaceChange("Workspace archived. Restore it from the archived list.");
        }
        $("show-archived").focus({preventScroll: true});
        break;
      case "remove":
        savedWorkspaces.delete(path);
        hiddenWorkspaces.add(path);
        archivedWorkspaces.delete(path);
        workspaceLabels.delete(path);
        if (workspace === path) openWorkspace("");
        saveWorkspaceChange("Removed from this list. Files and runs are unchanged.");
        $("workspace-list").querySelector("button")?.focus({preventScroll: true});
        break;
    }
  });
}

function clearWorkflowDetail(title, description) {
  workflowDetailRequest++;
  $("workflow-detail").replaceChildren(placeholder(title, description));
}

async function loadWorkflows() {
  const requestedWorkspace = workspace;
  const request = ++workflowRequest;
  workflowDetailRequest++;
  $("workflow-error").hidden = true;
  $("workflows").replaceChildren(el("div", "Loading workflows...", "empty"));
  $("workflow-count").textContent = "";
  clearWorkflowDetail("Loading workflows", "Please wait.");
  try {
    const query = requestedWorkspace
      ? "?workspace=" + encodeURIComponent(requestedWorkspace) : "?source=user";
    const data = await get("/api/workflows" + query);
    if (request !== workflowRequest || requestedWorkspace !== workspace) return;
    const workflows = data.workflows || [];
    if (!workflows.some(item => item.id === workflowId && item.source === workflowSource)) {
      workflowId = workflowSource = null;
    }
    $("workflow-count").textContent = workflows.length + (workflows.length === 1 ? " workflow" : " workflows");
    const list = $("workflows");
    list.replaceChildren();
    if (requestedWorkspace) {
      const directory = (data.workspace || requestedWorkspace).replace(/[\\/]$/, "");
      appendWorkflowGroup(list, workflows, "project", "Project workflows",
        "No YAML workflows found in " + directory + (directory.includes("\\") ? "\\" : "/") + ".workflow");
    } else {
      list.append(el("p", "Select a workspace to see its project workflows.", "workspace-note"));
    }
    appendWorkflowGroup(list, workflows, "user", "Personal workflows", "No personal workflows found.");
    if (workflowId) await loadWorkflowDetail();
    else clearWorkflowDetail("Select a workflow", "Its source will appear here.");
  } catch (error) {
    if (request !== workflowRequest || requestedWorkspace !== workspace) return;
    $("workflows").replaceChildren(placeholder("Could not load workflows", "Check the workspace path and try again."));
    clearWorkflowDetail("No workflow selected", "Choose a valid workspace to continue.");
    pageError("workflow-error", error);
  }
}

function appendWorkflowGroup(list, workflows, source, title, emptyMessage) {
  const group = el("section", null, "workflow-group");
  group.setAttribute("aria-label", title);
  group.append(el("h3", title));
  const files = workflows.filter(item => item.source === source);
  if (!files.length) group.append(el("p", emptyMessage, "workspace-note"));
  for (const item of files) {
    const selected = item.id === workflowId && item.source === workflowSource;
    const button = el("button", null, "workflow-item" + (selected ? " selected" : ""));
    button.type = "button";
    button.setAttribute("aria-pressed", String(selected));
    button.append(el("span", item.id, "workflow-name"), el("span", item.path, "workflow-sub"));
    button.onclick = () => {
      workflowId = item.id;
      workflowSource = item.source;
      for (const other of list.querySelectorAll(".workflow-item")) {
        const selected = other === button;
        other.classList.toggle("selected", selected);
        other.setAttribute("aria-pressed", String(selected));
      }
      loadWorkflowDetail();
    };
    group.append(button);
  }
  list.append(group);
}

function workflowGraph(tasks) {
  const {nodes, width, height} = layoutDag(tasks);
  const graph = el("div", null, "workflow-graph");
  graph.tabIndex = 0;
  graph.setAttribute("role", "region");
  graph.setAttribute("aria-label", "Workflow dependency graph");
  const svg = svgNode("svg", {width, height, role: "img",
    "aria-label": tasks.map(task => task.name + (task.needs.length ? " needs " + task.needs.join(", ") : "")).join("; ")});
  const defs = svgNode("defs");
  const marker = svgNode("marker", {id: "workflow-arrow", viewBox: "0 0 8 8", refX: "7", refY: "4", markerWidth: "6", markerHeight: "6", orient: "auto"});
  marker.append(svgNode("path", {d: "M0 0 L8 4 L0 8 z", fill: "#8996aa"}));
  defs.append(marker);
  svg.append(defs);
  for (const task of tasks) {
    const to = nodes.get(task.name);
    for (const dependency of task.needs) {
      const from = nodes.get(dependency);
      const x1 = from.x + DAG.NW, x2 = to.x;
      const y1 = from.y + DAG.NH / 2, y2 = to.y + DAG.NH / 2;
      const middle = (x1 + x2) / 2;
      svg.append(svgNode("path", {d: `M${x1} ${y1} C${middle} ${y1}, ${middle} ${y2}, ${x2} ${y2}`,
        class: "dag-edge", "marker-end": "url(#workflow-arrow)"}));
    }
  }
  for (const task of tasks) {
    const {x, y} = nodes.get(task.name);
    const node = svgNode("g", {class: "dag-node", transform: `translate(${x},${y})`});
    node.append(svgNode("title", {}, `${task.name} · ${task.displayName} · ${task.action}`),
      svgNode("rect", {class: "box", width: DAG.NW, height: DAG.NH, rx: 8}),
      svgNode("text", {x: DAG.NW / 2, y: DAG.NH / 2, "text-anchor": "middle", "dominant-baseline": "central"},
        task.name.length > 20 ? task.name.slice(0, 19) + "…" : task.name));
    svg.append(node);
  }
  graph.append(svg);
  return graph;
}

async function loadWorkflowDetail() {
  if (!workflowId) return;
  const id = workflowId, sourceKind = workflowSource, requestedWorkspace = workspace;
  const request = ++workflowDetailRequest;
  $("workflow-error").hidden = true;
  $("workflow-detail").replaceChildren(el("div", "Loading workflow...", "empty"));
  try {
    const data = await get(workflowPath(id, sourceKind));
    if (request !== workflowDetailRequest || id !== workflowId || requestedWorkspace !== workspace || sourceKind !== workflowSource) return;
    const workflow = data.workflow;
    const detail = $("workflow-detail");
    detail.replaceChildren();
    const header = el("div", null, "workflow-detail-header");
    const metadata = el("div");
    const description = el("div", workflow.source + " · " + workflow.path, "detail-target");
    metadata.append(el("h2", id), description);
    const run = el("button", null, "workspace-button");
    run.id = "run-workflow";
    run.type = "button";
    const runnable = Boolean(requestedWorkspace && data.preview?.tasks?.length && !data.preview.error);
    run.dataset.runnable = String(runnable);
    run.onclick = () => submitWorkflow(requestedWorkspace, sourceKind, id);
    header.append(metadata, run);
    detail.append(header);
    updateWorkflowRunButton();
    if (!requestedWorkspace) {
      detail.append(el("p", "Select a workspace to run this workflow.", "workspace-note"));
    }
    if (data.preview?.error) {
      const error = el("p", "Invalid workflow: " + data.preview.error, "error");
      error.setAttribute("role", "alert");
      detail.append(error);
    } else if (data.preview?.tasks?.length) {
      const tasks = data.preview.tasks;
      detail.append(el("h3", `Dependency graph · ${tasks.length} ${tasks.length === 1 ? "task" : "tasks"}`, "section-heading"),
        workflowGraph(tasks));
    }
    const heading = el("div", null, "section-heading");
    const actions = el("div", null, "section-actions");
    const copy = el("button", null, "icon-button");
    copy.type = "button";
    copy.title = "Copy workflow source";
    copy.setAttribute("aria-label", "Copy workflow source");
    copy.append($("copy-log").querySelector("svg").cloneNode(true));
    copy.onclick = async () => {
      try {
        await navigator.clipboard.writeText(workflow.content || "");
        copy.classList.add("copied");
        copy.title = "Copied";
        setTimeout(() => { copy.classList.remove("copied"); copy.title = "Copy workflow source"; }, 1200);
      } catch {
        copy.title = "Could not copy";
      }
    };
    actions.append(el("span", "Read only", "section-note"), copy);
    heading.append(el("h3", "Workflow source"), actions);
    detail.append(heading);
    const source = el("pre", workflow.content || "", "workflow-content");
    source.setAttribute("aria-label", "Workflow source");
    source.tabIndex = 0;
    detail.append(source);
  } catch (error) {
    if (request !== workflowDetailRequest || id !== workflowId || requestedWorkspace !== workspace || sourceKind !== workflowSource) return;
    clearWorkflowDetail("Could not load " + id, error.message || String(error));
  }
}

function systemPanel(title) {
  const panel = el("section", null, "panel");
  const heading = el("div", null, "panel-heading");
  heading.append(el("h3", title));
  panel.append(heading);
  return panel;
}

function systemCheck(name, detail, status, style) {
  const row = el("div", null, "tool-row");
  const info = el("div");
  info.append(el("div", name, "tool-name"), el("div", detail, "tool-location"));
  row.append(info, el("span", status, "badge " + style));
  return row;
}

function renderEnvironment(content, health, doctor) {
  if (doctor.error) content.append(el("p", doctor.error, "warning"));
  const cards = el("div", null, "environment-grid");
  const fields = [
    ["Operating system", doctor.environment?.os || "Unavailable"],
    ["Java", doctor.environment?.java || "Unavailable"],
    ["Bash", doctor.environment?.bash || "Unavailable"],
    ["Server version", health.version || "Unknown"],
    ["Server PID", health.pid],
    ["Diagnostics directory", health.directory || "Unknown"]
  ];
  for (const [label, value] of fields) {
    const card = el("div", null, "environment-card");
    card.append(el("span", label, "summary-label"), el("strong", value == null ? "—" : String(value)));
    cards.append(card);
  }
  const checks = systemPanel("Readiness checks");
  for (const check of doctor.checks || []) {
    checks.append(systemCheck(check.name, check.detail, check.ok ? "PASS" : "FAIL", check.ok ? "SUCCESS" : "FAILED"));
  }
  if (!doctor.checks?.length) checks.append(el("p", "No diagnostics reported.", "workspace-note"));
  const tools = systemPanel("Available tools");
  for (const tool of doctor.tools || []) {
    tools.append(systemCheck(tool.name, tool.location || "Not found", tool.available ? "FOUND" : "MISSING", tool.available ? "SUCCESS" : "SKIPPED"));
  }
  if (!doctor.tools?.length) tools.append(el("p", "No tool inventory reported.", "workspace-note"));
  content.append(cards, checks, tools);
}

function renderConfiguration(content, config) {
  const summary = el("p", "Effective settings for the running server (read-only). Changes to the startup file apply after a restart.", "subtitle");
  const startup = el("div", null, "environment-card");
  startup.append(el("span", "Startup configuration file", "summary-label"),
    el("strong", config.file || "Not reported"));
  const cards = el("div", null, "environment-grid");
  cards.append(startup);
  content.append(summary, cards);
  const groups = new Map([
    ["server", systemPanel("Server")],
    ["run", systemPanel("Execution")],
    ["storage", systemPanel("Storage")],
    ["log", systemPanel("Logging")],
    ["other", systemPanel("Other settings")]
  ]);
  for (const [key, value] of Object.entries(config.values || {}).sort(([a], [b]) => a.localeCompare(b))) {
    const group = groups.get(key.split(".")[0]) || groups.get("other");
    const row = el("div", null, "tool-row");
    const info = el("div");
    info.append(el("div", key, "setting-name"), el("code", String(value), "setting-value"));
    if (config.sources?.[key]) info.append(el("div", "Source: " + config.sources[key], "tool-location"));
    row.append(info);
    group.append(row);
  }
  for (const group of groups.values()) {
    if (group.childElementCount > 1) content.append(group);
  }
}

async function loadSystemInformation() {
  const request = ++systemRequest;
  const view = systemView;
  const content = $("system-content");
  $("system-error").hidden = true;
  content.replaceChildren(el("div", "Loading system information...", "empty"));
  try {
    if (view === "environment") {
      const [health, doctor] = await Promise.all([get("/api/health"), get("/api/doctor")]);
      if (request !== systemRequest) return;
      content.replaceChildren();
      renderEnvironment(content, health, doctor);
    } else {
      const config = await get("/api/server/config");
      if (request !== systemRequest) return;
      content.replaceChildren();
      renderConfiguration(content, config);
    }
  } catch (error) {
    if (request !== systemRequest) return;
    content.replaceChildren();
    pageError("system-error", error);
  }
}

function toggleSystemMenu(open) {
  $("system-entries").hidden = !open;
  $("system-trigger").setAttribute("aria-expanded", String(open));
}

$("system-trigger").addEventListener("click", () => toggleSystemMenu($("system-entries").hidden));
document.addEventListener("click", event => {
  if (!$("system-menu").contains(event.target)) toggleSystemMenu(false);
});
$("system-menu").addEventListener("keydown", event => {
  if (event.key === "Escape" && !$("system-entries").hidden) {
    toggleSystemMenu(false);
    $("system-trigger").focus();
  }
});
const systemDialog = $("system-dialog");
for (const button of document.querySelectorAll("[data-system]")) {
  button.addEventListener("click", () => {
    systemView = button.dataset.system;
    $("system-title").textContent = button.textContent;
    toggleSystemMenu(false);
    systemDialog.scrollTop = 0;
    systemDialog.showModal();
    loadSystemInformation();
  });
}
systemDialog.addEventListener("close", () => {
  systemRequest++;
  $("system-trigger").focus();
});

function toggleMobileWorkspaces(open) {
  document.querySelector(".sidebar").classList.toggle("mobile-open", open);
  $("mobile-workspaces").setAttribute("aria-expanded", String(open));
}
function revealWorkspaces() {
  if (matchMedia("(max-width: 800px)").matches) toggleMobileWorkspaces(true);
  else applyPanelMinimized("sidebar", false);
}
$("mobile-workspaces").onclick = () => toggleMobileWorkspaces($("mobile-workspaces").getAttribute("aria-expanded") !== "true");
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && !document.querySelector("dialog[open], :popover-open")) toggleMobileWorkspaces(false);
});
$("show-archived").addEventListener("click", () => {
  setArchiveFilter(!showArchived);
  renderWorkspaces();
});
const workspacePicker = $("workspace-picker");
let pickerDirectory = null, pickerRequest = 0, pickerPath = "", pickerReady = false;

function updatePickerConfirm() {
  $("save-workspace").disabled = !pickerReady || $("workspace-path").value !== pickerDirectory?.path;
}

async function browseDirectories(path = "") {
  const request = ++pickerRequest;
  const input = $("workspace-path"), folders = $("workspace-directories"), status = $("workspace-picker-status");
  pickerPath = path;
  pickerReady = false;
  updatePickerConfirm();
  $("workspace-error").hidden = true;
  folders.replaceChildren();
  status.textContent = "Reading directories…";
  input.value = path;
  try {
    const params = new URLSearchParams({hidden: String($("workspace-show-hidden").checked)});
    if (path) params.set("path", path);
    const data = await get("/api/workspaces/directories?" + params);
    if (!workspacePicker.open || request !== pickerRequest) return;
    pickerDirectory = data;
    pickerPath = data.path;
    if (input.value === path) input.value = data.path;
    $("workspace-up").disabled = !data.parent;
    for (const entry of data.directories) {
      const button = el("button", null, "picker-folder");
      button.type = "button";
      const arrow = svgIcon("chevron", "icon picker-arrow");
      button.append(folderIcon(), el("span", entry.name, "workspace-name"), arrow);
      button.onclick = () => {
        input.focus();
        browseDirectories(entry.path);
      };
      folders.append(button);
    }
    $("workspace-picker-content").scrollTop = 0;
    status.textContent = data.truncated ? "Showing the first 300 folders. Enter a path to reach another folder."
      : data.directories.length ? "" : "No subdirectories. You can still open this folder.";
    pickerReady = true;
    updatePickerConfirm();
  } catch (error) {
    if (!workspacePicker.open || request !== pickerRequest) return;
    status.textContent = "";
    pageError("workspace-error", error);
  }
}

$("add-workspace").addEventListener("click", () => {
  pickerDirectory = null;
  $("workspace-path").value = "";
  $("workspace-up").disabled = true;
  workspacePicker.showModal();
  browseDirectories();
});
workspacePicker.addEventListener("close", () => {
  if (workspacePicker.open) return;
  pickerRequest++;
  $("add-workspace").focus();
});
$("workspace-form").addEventListener("submit", event => {
  event.preventDefault();
  const path = $("workspace-path").value.trim();
  if (path) browseDirectories(path);
});
$("workspace-path").addEventListener("input", updatePickerConfirm);
$("workspace-home").addEventListener("click", () => browseDirectories());
$("workspace-up").addEventListener("click", () => {
  if (pickerDirectory?.parent) browseDirectories(pickerDirectory.parent);
});
$("workspace-show-hidden").addEventListener("change", () => browseDirectories(pickerPath));
$("save-workspace").addEventListener("click", () => {
  if ($("save-workspace").disabled) return;
  const path = pickerDirectory.path;
  savedWorkspaces.add(path);
  hiddenWorkspaces.delete(path);
  archivedWorkspaces.delete(path);
  setArchiveFilter(false);
  $("global-search").value = "";
  openChat(path);
  saveWorkspaceChange("Workspace added to this list.");
  workspacePicker.close();
});
$("refresh-workflows").addEventListener("click", loadWorkflows);
$("refresh-system").addEventListener("click", loadSystemInformation);
setArchiveFilter(archivedWorkspaces.has(workspace));
const minimizedKey = "devpulse.ui.minimized.v1";
const panelLabels = {
  "run-panel": "run history",
  "dag-workspace": "run session",
  "workflow-list": "workflow files",
  "workflow-detail": "workflow details"
};
let minimizedPanels;
try {
  minimizedPanels = new Set(JSON.parse(localStorage.getItem(minimizedKey) || "[]"));
} catch {
  minimizedPanels = new Set();
}

function applyPanelMinimized(id, minimized, persist = true) {
  const panel = document.querySelector(`[data-panel="${id}"]`);
  if (!panel) return;
  if (id === "sidebar") {
    panel.classList.toggle("collapsed", minimized);
  } else {
    panel.classList.toggle("minimized", minimized);
  }
  const button = document.querySelector(`[data-minimize="${id}"]`);
  if (button) {
    button.setAttribute("aria-expanded", String(!minimized));
    const label = id === "sidebar" ? "sidebar" : panelLabels[id] || id;
    button.title = (minimized ? "Restore " : "Minimize ") + label;
    button.setAttribute("aria-label", (minimized ? "Restore " : "Minimize ") + label);
  }
  if (!minimized && id === "dag-workspace") setTimeout(dagFit, 60);
  if (persist) {
    if (minimized) minimizedPanels.add(id);
    else minimizedPanels.delete(id);
    try {
      localStorage.setItem(minimizedKey, JSON.stringify([...minimizedPanels]));
    } catch {
      // A private window can reject storage; the in-memory state still works.
    }
  }
}

for (const button of document.querySelectorAll("[data-minimize]")) {
  button.addEventListener("click", () => {
    const id = button.dataset.minimize;
    const panel = document.querySelector(`[data-panel="${id}"]`);
    if (!panel) return;
    const minimized = id === "sidebar" ? panel.classList.contains("collapsed") : panel.classList.contains("minimized");
    applyPanelMinimized(id, !minimized);
  });
}
for (const id of minimizedPanels) applyPanelMinimized(id, true, false);

const initialView = new URLSearchParams(location.search).get("view");
if (linkedTask || (initialView && initialView !== "chat")) {
  showPage("runs");
  setDagView(initialView || "graph");
  loadAgent();
} else {
  showPage("agent");
  refresh();
}
setInterval(() => {
  if (page === "runs" && !document.hidden) refresh();
}, 2000);

