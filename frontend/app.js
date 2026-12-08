/*
 * Basic Needs Impact Dashboard: frontend logic (vanilla JavaScript).
 * Sections: 1 state, 2 helpers, 3 API client, 4 session, 5 date range, 6 charts, 7 table,
 *           8 breakdown, 9 stories, 10 audit log, 11 upload, 12 briefing, 13 start-up,
 *           14 sign-up and profile, 15 upload history, 16 user management (administrators).
 */
"use strict";

// ---------------------------------------------------------------- 1. state
const state = {
  token: null,
  user: null,          // { role, displayName, email, jobTitle, departmentCode, permissions }
  departments: [],     // from GET /api/departments
  from: "2020-01-01",  // "All time" start
  to: todayIso(),
  groupBy: "month",
  department: "",      // "" = all departments, otherwise "RE" or "CARE"
  site: "",            // "" = all sites; used by the data table only
  view: "charts",
  charts: {},          // Chart.js instances by name, so we can destroy them before redrawing
  loadCounter: 0       // lets us ignore answers from an older request
};

const PALETTE = ["#FDB515", "#E8466F", "#3FC1C9", "#F7E7B4", "#8E7CC3", "#FF8A4C", "#7BC47F"];

// ---------------------------------------------------------------- 2. helpers
const $ = (id) => document.getElementById(id);

function todayIso() { return toIso(new Date()); }

function toIso(d) {
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return d.getFullYear() + "-" + m + "-" + day;
}

function fmtInt(n) { if (n == null) return "N/A"; return Number(n).toLocaleString("en-US"); }
function fmtDec(n) { if (n == null) return "N/A"; return Number(n).toLocaleString("en-US", { maximumFractionDigits: 1 }); }
function fmtMoney(n) { if (n == null) return "N/A"; return "$" + Number(n).toLocaleString("en-US", { maximumFractionDigits: 0 }); }

/** Remove all children of an element. */
function clear(el) { while (el.firstChild) el.removeChild(el.firstChild); }

/** Build an element safely: text goes in with textContent, so server data can never inject HTML. */
function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = text;
  return node;
}

function showStatus(message, isError) {
  const box = $("status");
  box.textContent = message;
  box.className = "status" + (isError ? " error" : "");
}
function hideStatus() { $("status").className = "status hidden"; }

// ---------------------------------------------------------------- 3. API client
// The only code that calls fetch(). It adds the token and sends the user back to sign-in on a 401.
async function api(path, options) {
  const opts = options || {};
  const headers = Object.assign({}, opts.headers || {});
  if (state.token) headers["Authorization"] = "Bearer " + state.token;
  const response = await fetch(path, Object.assign({}, opts, { headers: headers }));
  if (response.status === 401 && path !== "/api/auth/login") {
    handleAuthError();
    throw new Error("Your session has ended. Please sign in again.");
  }
  return response;
}

async function readJson(response) {
  let body = null;
  try { body = await response.json(); } catch (e) { /* no body */ }
  if (!response.ok) {
    const message = body && (body.error || body.message) ? (body.error || body.message) : "Request failed (" + response.status + ")";
    const err = new Error(message);
    err.body = body;
    throw err;
  }
  return body;
}

function queryString(params) {
  const q = new URLSearchParams();
  Object.keys(params).forEach((k) => { if (params[k] !== "" && params[k] != null) q.set(k, params[k]); });
  return q.toString();
}

async function apiGet(path, params) {
  const url = params ? path + "?" + queryString(params) : path;
  return readJson(await api(url));
}

async function apiPostJson(path, body) {
  return readJson(await api(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  }));
}

/** POST, PATCH, or DELETE with an optional JSON body. */
async function apiSend(method, path, body) {
  const opts = { method: method };
  if (body !== undefined) {
    opts.headers = { "Content-Type": "application/json" };
    opts.body = JSON.stringify(body);
  }
  return readJson(await api(path, opts));
}

function rangeParams(extra) {
  return Object.assign({ from: state.from, to: state.to, department: state.department }, extra || {});
}

// ---------------------------------------------------------------- 4. session
function handleAuthError() {
  sessionStorage.removeItem("bnd-session");
  state.token = null;
  state.user = null;
  showLogin();
}

function showLogin() {
  $("app-view").classList.add("hidden");
  $("login-view").classList.remove("hidden");
  $("login-password").value = "";
  showAuthPane("login");
}

/** The sign-in screen has three forms; show one at a time. */
function showAuthPane(name) {
  ["login", "request", "invite"].forEach((n) => $(n + "-form").classList.toggle("hidden", n !== name));
}

async function onLogin(event) {
  event.preventDefault();
  const errorBox = $("login-error");
  errorBox.classList.add("hidden");
  try {
    const result = await readJson(await api("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: $("login-email").value, password: $("login-password").value })
    }));
    state.token = result.token;
    state.user = { role: result.role, displayName: result.displayName, email: result.email, jobTitle: result.jobTitle,
                   departmentCode: result.departmentCode, permissions: result.permissions };
    try { sessionStorage.setItem("bnd-session", JSON.stringify({ token: state.token, user: state.user })); } catch (e) { /* storage blocked */ }
    await enterApp();
  } catch (err) {
    errorBox.textContent = err.message;
    errorBox.classList.remove("hidden");
  }
}

async function onLogout() {
  try { await api("/api/auth/logout", { method: "POST" }); } catch (e) { /* ignore: we sign out locally anyway */ }
  handleAuthError();
}

/** Show the dashboard for the signed-in user, hiding anything their role cannot use. */
async function enterApp() {
  const p = state.user.permissions;
  $("login-view").classList.add("hidden");
  $("app-view").classList.remove("hidden");
  showUserLine();
  $("btn-upload").classList.toggle("hidden", !p.uploadData);
  $("btn-briefing").classList.toggle("hidden", !p.exportBriefing || !p.viewDashboard);
  $("btn-csv").classList.toggle("hidden", !p.exportBriefing);
  $("story-form").classList.toggle("hidden", !p.uploadData);
  $("controls").classList.toggle("hidden", !p.viewDashboard);

  // Which tabs this role can see.
  document.querySelectorAll("#tabs button").forEach((b) => {
    const v = b.dataset.view;
    let allowed = p.viewDashboard;                 // charts, table, stories
    if (v === "audit") allowed = p.viewAuditLog;
    if (v === "uploads") allowed = p.uploadData;
    if (v === "users") allowed = p.manageUsers;
    b.classList.toggle("hidden", !allowed);
  });

  if (!p.viewDashboard && p.uploadData) {
    await loadDepartments();
    $("btn-upload").click();
    return;
  }
  if (!p.viewDashboard && p.viewAuditLog) {
    // Auditor: only the audit log.
    state.view = "audit";
    switchView("audit");
    return;
  }
  state.view = "charts";
  await loadDepartments();
  switchView("charts");
}

async function loadDepartments() {
  try {
    state.departments = await apiGet("/api/departments");
    fillSourceSelect();
    fillStoryDeptSelect();
  } catch (err) {
    showStatus(err.message, true);
  }
}

function switchView(view) {
  state.view = view;
  document.querySelectorAll("#tabs button").forEach((b) => b.classList.toggle("active", b.dataset.view === view));
  ["charts", "table", "stories", "audit", "uploads", "users"].forEach((v) => $("view-" + v).classList.toggle("hidden", v !== view));
  // The date and department controls only matter for the data screens.
  const dataView = view === "charts" || view === "table" || view === "stories" || view === "audit";
  $("controls").classList.toggle("hidden", !dataView || !(state.user.permissions.viewDashboard || state.user.permissions.viewAuditLog));
  refresh();
}

// ---------------------------------------------------------------- 5. date range and reloading
function setRange(from, to) {
  state.from = from;
  state.to = to;
  $("range-from").value = from;
  $("range-to").value = to;
}

function applyPreset(preset) {
  const end = new Date();
  const start = new Date();
  if (preset === "week") start.setDate(end.getDate() - 6);
  else if (preset === "month") start.setDate(end.getDate() - 29);
  else if (preset === "quarter") start.setDate(end.getDate() - 89);
  else if (preset === "year") { start.setMonth(0); start.setDate(1); }
  else { start.setFullYear(2020, 0, 1); }
  setRange(toIso(start), toIso(end));
  document.querySelectorAll("#presets button").forEach((b) => b.classList.toggle("active", b.dataset.preset === preset));
  refresh();
}

function onCustomRange() {
  const from = $("range-from").value;
  const to = $("range-to").value;
  if (!from || !to) return;
  if (from > to) { showStatus("The start date must not be after the end date.", true); return; }
  state.from = from;
  state.to = to;
  document.querySelectorAll("#presets button").forEach((b) => b.classList.remove("active"));
  refresh();
}

/** Reload whatever the current view needs. Called whenever the range, department, grouping, or tab changes. */
async function refresh() {
  if (!state.user) return;
  const ticket = ++state.loadCounter;
  hideStatus();
  $("print-range").textContent = "Date range: " + state.from + " to " + state.to
    + (state.department ? " | Department: " + state.department : " | All departments");
  try {
    if (state.view === "charts" && state.user.permissions.viewDashboard) {
      showStatus("Loading...", false);
      const [summary, metrics, breakdown] = await Promise.all([
        apiGet("/api/summary", rangeParams()),
        apiGet("/api/metrics", rangeParams({ groupBy: state.groupBy })),
        apiGet("/api/metrics/breakdown", rangeParams({ by: $("breakdown-by").value }))
      ]);
      if (ticket !== state.loadCounter) return; // a newer request replaced this one
      renderKpis(summary);
      showNoData(summary);
      renderTrend(metrics.series);
      renderMix(metrics.serviceMix);
      renderDept(metrics.departmentComparison);
      renderBreakdown(breakdown);
      hideStatus();
    } else if (state.view === "table") {
      showStatus("Loading...", false);
      // Fill the site list first so a site that does not exist for this department is dropped from the filter.
      // If the server has no site list (older backend), the table still loads, just without the site filter choices.
      let sites = [];
      try { sites = await apiGet("/api/metrics/sites", { department: state.department }); } catch (e) { state.site = ""; }
      fillSiteFilter(sites);
      const table = await apiGet("/api/metrics/table", rangeParams({ groupBy: state.groupBy, site: state.site }));
      if (ticket !== state.loadCounter) return;
      renderTable(table);
      hideStatus();
    } else if (state.view === "stories") {
      const page = await apiGet("/api/stories", { department: state.department, size: 30 });
      if (ticket !== state.loadCounter) return;
      renderStories(page.items);
    } else if (state.view === "audit") {
      const page = await apiGet("/api/audit-log", { from: state.from, to: state.to, size: 100 });
      if (ticket !== state.loadCounter) return;
      renderAudit(page.items);
    } else if (state.view === "uploads") {
      const batches = await apiGet("/api/upload/batches");
      if (ticket !== state.loadCounter) return;
      renderUploads(batches);
    } else if (state.view === "users") {
      const [people, invites] = await Promise.all([apiGet("/api/admin/users"), apiGet("/api/admin/invites")]);
      if (ticket !== state.loadCounter) return;
      renderUsers(people, invites);
    }
  } catch (err) {
    if (ticket === state.loadCounter) showStatus(err.message, true); // keep the old charts on screen
  }
}

// ---------------------------------------------------------------- 6. KPI cards and charts
/** Show a clear message instead of a page of zeros when nothing matches the filters (FR-3.5). */
function showNoData(s) {
  const box = $("no-data");
  const empty = !s || (!s.visits && !s.studentsServed && !s.pounds && !s.meals && !s.hygieneKits && !s.financialAid);
  if (!empty) { box.classList.add("hidden"); return; }
  const dept = state.department === "RE" ? "Retriever Essentials"
    : state.department === "CARE" ? "Retriever CARE" : "any department";
  box.textContent = "No data for " + dept + " between " + state.from + " and " + state.to
    + ". Try All time, a longer date range, or another department.";
  box.classList.remove("hidden");
}

/** Put the site names into the table's Site list and keep the user's choice if it is still valid. */
function fillSiteFilter(sites) {
  const select = $("site-filter");
  clear(select);
  const all = el("option", "", "All sites");
  all.value = "";
  select.appendChild(all);
  sites.forEach((name) => {
    const o = el("option", "", name);
    o.value = name;
    select.appendChild(o);
  });
  if (state.site && sites.indexOf(state.site) === -1) state.site = "";
  select.value = state.site;
}

function renderKpis(s) {
  const cards = [
    ["Students served", fmtInt(s.studentsServed), "students"],
    ["Reported cases", fmtInt(s.visits), "cases"],
    ["Food distributed", fmtDec(s.pounds), "pounds"],
    ["Meals", fmtInt(s.meals), "meal kits"],
    ["SNAP screenings", fmtInt(s.snapScreenings), "screenings"],
    ["Hygiene kits", fmtInt(s.hygieneKits), "kits"],
    ["Emergency aid", fmtMoney(s.financialAid), "US dollars"]
  ];
  const grid = $("kpis");
  clear(grid);
  cards.forEach((c) => {
    const card = el("div", "kpi");
    card.appendChild(el("div", "kpi-label", c[0]));
    card.appendChild(el("div", "kpi-value", c[1]));
    card.appendChild(el("div", "kpi-unit", c[2]));
    grid.appendChild(card);
  });
}

/** Draw (or redraw) a chart. The old instance is destroyed first so charts never stack. */
function drawChart(name, canvasId, config) {
  if (state.charts[name]) state.charts[name].destroy();
  const light = window.matchMedia && window.matchMedia("print").matches;
  Chart.defaults.color = light ? "#222" : "#d8cfba";
  Chart.defaults.borderColor = light ? "#ccc" : "#3a352c";
  config.options = Object.assign({ responsive: true, maintainAspectRatio: false }, config.options || {});
  state.charts[name] = new Chart($(canvasId), config);
}

function titleOpt(text) {
  return { display: true, text: text, font: { size: 15, weight: "600" }, color: "#f7f1e3" };
}

function renderTrend(series) {
  drawChart("trend", "chart-trend", {
    type: "bar",
    data: {
      labels: series.map((p) => p.label),
      datasets: [
        { type: "bar", label: "Reported cases", data: series.map((p) => p.visits), backgroundColor: PALETTE[0], yAxisID: "y" },
        { type: "line", label: "Students served", data: series.map((p) => p.students), borderColor: PALETTE[1],
          backgroundColor: PALETTE[1], tension: 0.25, pointRadius: 2, yAxisID: "y" }
      ]
    },
    options: {
      plugins: { title: titleOpt("Activity over time (by " + state.groupBy + ")"), legend: { position: "bottom" } },
      scales: { y: { beginAtZero: true, title: { display: true, text: "Count" } } }
    }
  });
}

// The service mix can have a dozen or more slices, so it gets its own longer colour list
// (the shorter PALETTE would repeat colours and make two slices look the same).
const MIX_COLORS = ["#FDB515", "#E8466F", "#3FC1C9", "#F7E7B4", "#8E7CC3", "#FF8A4C", "#7BC47F",
  "#C9A227", "#B5294E", "#2A8F96", "#D8C9A0", "#5F4F99", "#D96A2B", "#4E9A58"];

function renderMix(mix) {
  drawChart("mix", "chart-mix", {
    type: "doughnut",
    data: {
      labels: mix.map((m) => m.name),
      datasets: [{ data: mix.map((m) => m.total), backgroundColor: mix.map((m, i) => MIX_COLORS[i % MIX_COLORS.length]), borderWidth: 0 }]
    },
    
options: {
    plugins: {
        title: titleOpt("Service mix (aggregate records)"),
        legend: {
            position: "bottom",
            labels: {
                boxWidth: 12,
                boxHeight: 12,
                padding: 8,
                font: { size: 11 }
            }
        }
    }
}
    
  });
}

function renderDept(rows) {
  drawChart("dept", "chart-dept", {
    type: "bar",
    data: {
      labels: rows.map((r) => r.name),
      datasets: [
        { label: "Reported cases", data: rows.map((r) => r.visits), backgroundColor: PALETTE[0] },
        { label: "Students served", data: rows.map((r) => r.students), backgroundColor: PALETTE[1] }
      ]
    },
    options: {
      plugins: { title: titleOpt("Department comparison"), legend: { position: "bottom" } },
      scales: { y: { beginAtZero: true, title: { display: true, text: "Count" } } }
    }
  });
}

// ---------------------------------------------------------------- 7. data table (chart/table toggle + CSV export)
function renderTable(table) {
  const t = $("data-table");
  clear(t);
  const head = el("thead");
  const headRow = el("tr");
  [["Period", false], ["Department", false], ["Service type", false], ["Reported cases", true],
   ["Students served", true], ["Pounds", true], ["Meals", true], ["Aid ($)", true]].forEach((h) => {
    headRow.appendChild(el("th", h[1] ? "num" : "", h[0]));
  });
  head.appendChild(headRow);
  t.appendChild(head);

  const body = el("tbody");
  const addRow = (r, isTotal) => {
    const tr = el("tr", isTotal ? "total" : "");
    [r.period, r.department, r.serviceType].forEach((v) => tr.appendChild(el("td", "", v)));
    [fmtInt(r.visits), fmtInt(r.studentsServed), fmtDec(r.pounds), fmtInt(r.meals), fmtMoney(r.aid)]
      .forEach((v) => tr.appendChild(el("td", "num", v)));
    body.appendChild(tr);
  };
  table.rows.forEach((r) => addRow(r, false));
  if (table.rows.length === 0) {
    const tr = el("tr");
    const td = el("td", "", state.site
      ? "No data for the site \"" + state.site + "\" in this date range. Choose All sites or another range."
      : "No data in this date range. Try All time or another department.");
    td.colSpan = 8;
    tr.appendChild(td);
    body.appendChild(tr);
  } else {
    addRow(table.totals, true);
  }
  t.appendChild(body);
}

/** Download the same rows as a CSV file. The server checks the export permission and logs the export. */
async function onDownloadCsv() {
  try {
    const response = await api("/api/metrics/table?" + queryString(rangeParams({ groupBy: state.groupBy, format: "csv", site: state.site })));
    if (!response.ok) { await readJson(response); return; }
    const blob = await response.blob();
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    link.download = "basic-needs-" + state.from + "-to-" + state.to + ".csv";
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(link.href);
  } catch (err) {
    showStatus(err.message, true);
  }
}

// ---------------------------------------------------------------- 8. attendee breakdown
function renderBreakdown(items) {
  const shown = items.filter((i) => !i.suppressed);
  const hidden = items.filter((i) => i.suppressed);
  drawChart("breakdown", "chart-breakdown", {
    type: "bar",
    data: {
      labels: shown.map((i) => i.group),
      datasets: [{ label: "Students served", data: shown.map((i) => i.studentsServed), backgroundColor: PALETTE.slice(0, Math.max(shown.length, 1)) }]
    },
    options: {
      indexAxis: "y",
      plugins: { title: titleOpt("Who is being served"), legend: { display: false } },
      scales: { x: { beginAtZero: true, title: { display: true, text: "Students served" } } }
    }
  });
  $("breakdown-note").textContent = hidden.length
    ? "Hidden to protect privacy (fewer than 5 students): " + hidden.map((i) => i.group).join(", ") + "."
    : (items.length === 0 ? "No attribute data was provided for this range." : "");
}

// ---------------------------------------------------------------- 9. student stories
function fillStoryDeptSelect() {
  const select = $("story-dept");
  clear(select);
  state.departments.forEach((d) => {
    const o = el("option", "", d.name);
    o.value = d.code;
    select.appendChild(o);
  });
}

function renderStories(items) {
  const list = $("story-list");
  clear(list);
  if (items.length === 0) list.appendChild(el("p", "muted", "No stories yet."));
  items.forEach((s) => {
    const card = el("div", "story");
    card.appendChild(el("blockquote", "", "“" + s.storyText + "”"));
    card.appendChild(el("div", "story-meta", s.department + " · " + s.submittedAt.slice(0, 10)));
    list.appendChild(card);
  });
}

async function onSubmitStory(event) {
  event.preventDefault();
  const errorBox = $("story-error");
  errorBox.classList.add("hidden");
  try {
    await apiPostJson("/api/stories", { departmentCode: $("story-dept").value, storyText: $("story-text").value });
    $("story-text").value = "";
    refresh();
  } catch (err) {
    errorBox.textContent = err.message;
    errorBox.classList.remove("hidden");
  }
}

// ---------------------------------------------------------------- 10. audit log (auditor only)
function renderAudit(items) {
  const t = $("audit-table");
  clear(t);
  const headRow = el("tr");
  // The IP address is still saved in the database (audit_log.ip_address) but is not shown on screen.
  ["Time", "User", "Action", "Compliance", "Details"].forEach((h) => headRow.appendChild(el("th", "", h)));
  const head = el("thead");
  head.appendChild(headRow);
  t.appendChild(head);
  const body = el("tbody");
  items.forEach((a) => {
    const tr = el("tr");
    [a.createdAt.replace("T", " ").slice(0, 19), a.user || "(unknown)", a.actionType, a.complianceStatus,
     a.details || ""].forEach((v) => tr.appendChild(el("td", "", v)));
    body.appendChild(tr);
  });
  if (items.length === 0) {
    const tr = el("tr");
    const td = el("td", "", "No entries in this date range.");
    td.colSpan = 5;
    tr.appendChild(td);
    body.appendChild(tr);
  }
  t.appendChild(body);
}

// ---------------------------------------------------------------- 11. CSV upload
function fillSourceSelect() {
  const select = $("upload-source");
  clear(select);
  const mine = state.user && state.user.departmentCode;   // department staff only see their own systems
  state.departments.filter((d) => !mine || d.code === mine).forEach((d) => (d.sourceSystems || []).forEach((s) => {
    const o = el("option", "", d.name + ": " + s.name);
    o.value = s.sourceSystemId;
    select.appendChild(o);
  }));
}

/** Checks the header in the browser so a file with ID-like columns never leaves the computer. */
const ID_WORDS = ["id", "name", "email", "phone", "address", "dob", "birth", "ssn", "umbc"];
async function prevalidateCsv(file) {
  const text = await file.slice(0, 4096).text();
  const firstLine = text.split(/\r?\n/)[0].replace(/^﻿/, "");
  const columns = firstLine.split(",").map((c) => c.replace(/^"|"$/g, "").trim());
  for (const col of columns) {
    const words = col.toLowerCase().split(/[^a-z0-9]+/);
    const squashed = col.toLowerCase().replace(/[^a-z0-9]/g, "");
    if (words.some((w) => ID_WORDS.indexOf(w) >= 0) || /studentid|campusid|emplid|studentnumber/.test(squashed)) {
      return 'The column "' + col + '" looks like it holds personal identifiers. Remove it from the export first.';
    }
  }
  return null;
}

function showUploadResult(message, kind) {
  const box = $("upload-result");
  box.textContent = message;
  box.className = "upload-result " + kind;
}

async function onUploadSubmit(event) {
  event.preventDefault();
  const file = $("upload-file").files[0];
  if (!file) { showUploadResult("Choose a CSV file first.", "error"); return; }
  const problem = await prevalidateCsv(file);
  if (problem) { showUploadResult(problem, "error"); return; }

  const submit = $("upload-submit");
  submit.disabled = true;
  showUploadResult("Uploading...", "ok");
  try {
    const form = new FormData();
    form.append("file", file);
    form.append("sourceSystemId", $("upload-source").value);
    const response = await api("/api/upload", { method: "POST", body: form });
    const result = await response.json();
    if (!response.ok) {
      showUploadResult(result.error || result.message || "Upload failed.", "error");
    } else {
      result.rowsReceived = result.rows_read; result.rowsAccepted = result.rows_imported; result.rowsRejected = result.rows_rejected;
      const reasons = Object.keys(result.rejectedByReason || {}).map((k) => k + ": " + result.rejectedByReason[k]).join(", ");
      showUploadResult("Received " + fmtInt(result.rowsReceived) + " rows, accepted " + fmtInt(result.rowsAccepted)
        + ", rejected " + fmtInt(result.rowsRejected) + (reasons ? " (" + reasons + ")" : "") + ". Status: " + result.status + ".",
        result.rowsAccepted > 0 ? "ok" : "error");
      if (result.rowsRejected > 0) {
        const btn = el("button", "btn btn-light-outline", "Download rejected rows");
        btn.type = "button";
        btn.addEventListener("click", () => downloadRejected(result.batchId));
        $("upload-result").appendChild(document.createElement("br"));
        $("upload-result").appendChild(btn);
      }
      if (result.rowsAccepted > 0) refresh();
    }
  } catch (err) {
    showUploadResult(err.message, "error");
  } finally {
    submit.disabled = false;
  }
}

/** Download the rows an upload rejected (row number, reason and column only; never the values). */
async function downloadRejected(batchId) {
  try {
    const response = await api("/api/upload/batches/" + batchId + "/rejected");
    if (!response.ok) { await readJson(response); return; }
    const blob = await response.blob();
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    link.download = "rejected-rows-upload-" + batchId + ".csv";
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(link.href);
  } catch (err) {
    showStatus(err.message, true);
  }
}

function setupDropZone() {
  const zone = $("drop-zone");
  ["dragenter", "dragover"].forEach((n) => zone.addEventListener(n, (e) => { e.preventDefault(); zone.classList.add("drag"); }));
  ["dragleave", "drop"].forEach((n) => zone.addEventListener(n, (e) => { e.preventDefault(); zone.classList.remove("drag"); }));
  zone.addEventListener("drop", (e) => {
    if (e.dataTransfer && e.dataTransfer.files.length) $("upload-file").files = e.dataTransfer.files;
  });
}

// ---------------------------------------------------------------- 12. executive briefing
async function onBriefing() {
  try {
    await apiPostJson("/api/audit/export", { from: state.from, to: state.to }); // logged for the audit trail
  } catch (err) { /* printing still works if logging fails; the server shows the error elsewhere */ }
  // Charts must be showing so they print.
  if (state.view !== "charts") switchView("charts");
  setTimeout(() => window.print(), 600);
}

// ---------------------------------------------------------------- 14. sign-up, invitations, profile
const ROLE_LABELS = { EXECUTIVE: "Viewer", OPERATIONS: "Contributor", AUDITOR: "Auditor", ADMIN: "Administrator" };
const ROLE_HELP = {
  EXECUTIVE: "Viewer: sees the dashboard",
  OPERATIONS: "Contributor: uploads data for a department",
  AUDITOR: "Auditor: audit log only",
  ADMIN: "Administrator: everything, plus managing users"
};
function roleLabel(role) { return ROLE_LABELS[role] || role; }

function showUserLine() {
  const u = state.user;
  $("user-line").textContent = u.displayName + " (" + roleLabel(u.role).toLowerCase()
    + (u.departmentCode ? ", " + u.departmentCode : "") + ")";
}

/** Same rule as the server: UMBC addresses only. */
function isUmbcEmail(value) { return /^[a-z0-9._%+\-]+@umbc\.edu$/i.test((value || "").trim()); }

function showMessage(id, text, kind) {
  const box = $(id);
  box.textContent = text;
  box.className = (box.className.split(" ")[0] || "upload-result") + " " + kind;
}

async function onRequestAccess(event) {
  event.preventDefault();
  const box = $("req-message");
  const email = $("req-email").value;
  if (!isUmbcEmail(email)) { box.textContent = "Use your UMBC email (it must end in @umbc.edu)."; box.className = "error-text"; return; }
  try {
    await apiSend("POST", "/api/auth/request-access", {
      email: email, displayName: $("req-name").value, jobTitle: $("req-title").value, password: $("req-password").value
    });
    $("request-form").reset();
    box.textContent = "Request sent. You can sign in after an administrator approves it.";
    box.className = "muted small";
  } catch (err) {
    box.textContent = err.message;
    box.className = "error-text";
  }
}

/** Opened from an invitation link like  http://localhost:8080/#invite=TOKEN */
let inviteToken = null;
async function openInviteFromHash() {
  const match = /^#invite=([A-Za-z0-9_\-]+)$/.exec(window.location.hash);
  if (!match) return false;
  inviteToken = match[1];
  showAuthPane("invite");
  $("login-view").classList.remove("hidden");
  try {
    const info = await readJson(await fetch("/api/auth/invite?token=" + encodeURIComponent(inviteToken)));
    $("inv-email").value = info.email;
    $("invite-intro").textContent = "You were invited as " + roleLabel(({administrator:"ADMIN",department_staff:"OPERATIONS",auditor:"AUDITOR",executive_viewer:"EXECUTIVE"})[info.role] || info.role).toLowerCase()
      + (info.departmentCode ? " for " + info.departmentCode : "") + ". Finish setting up your account.";
  } catch (err) {
    $("invite-intro").textContent = "";
    $("inv-message").textContent = err.message;
    $("inv-message").className = "error-text";
    $("invite-form").querySelector("button[type=submit]").disabled = true;
  }
  return true;
}

async function onAcceptInvite(event) {
  event.preventDefault();
  const box = $("inv-message");
  try {
    await apiSend("POST", "/api/auth/accept-invite", {
      token: inviteToken, displayName: $("inv-name").value, jobTitle: $("inv-title").value, password: $("inv-password").value
    });
    history.replaceState(null, "", window.location.pathname);
    inviteToken = null;
    showAuthPane("login");
    $("login-email").value = $("inv-email").value;
    $("login-error").textContent = "Account created. Sign in with your new password.";
    $("login-error").classList.remove("hidden");
  } catch (err) {
    box.textContent = err.message;
    box.className = "error-text";
  }
}

function openProfile() {
  $("prof-email").value = state.user.email || "";
  $("prof-role").value = roleLabel(state.user.role) + (state.user.departmentCode ? " (" + state.user.departmentCode + ")" : "");
  $("prof-name").value = state.user.displayName || "";
  $("prof-title").value = state.user.jobTitle || "";
  $("prof-message").className = "upload-result hidden";
  $("pw-message").className = "upload-result hidden";
  $("password-form").reset();
  $("profile-modal").showModal();
}

async function onSaveProfile(event) {
  event.preventDefault();
  try {
    const me = await apiSend("PATCH", "/api/me", { displayName: $("prof-name").value, jobTitle: $("prof-title").value });
    state.user.displayName = me.displayName;
    state.user.jobTitle = me.jobTitle;
    try { sessionStorage.setItem("bnd-session", JSON.stringify({ token: state.token, user: state.user })); } catch (e) { /* ignore */ }
    showUserLine();
    showMessage("prof-message", "Saved.", "ok");
  } catch (err) {
    showMessage("prof-message", err.message, "error");
  }
}

async function onChangePassword(event) {
  event.preventDefault();
  try {
    await apiSend("POST", "/api/me/password", { currentPassword: $("pw-current").value, newPassword: $("pw-new").value });
    $("password-form").reset();
    showMessage("pw-message", "Password changed.", "ok");
  } catch (err) {
    showMessage("pw-message", err.message, "error");
  }
}

// ---------------------------------------------------------------- 15. upload history
function tableHead(table, headings) {
  clear(table);
  const head = el("thead");
  const row = el("tr");
  headings.forEach((h) => row.appendChild(el("th", "", h)));
  head.appendChild(row);
  table.appendChild(head);
  return table.appendChild(el("tbody"));
}

function emptyRow(body, columns, text) {
  const tr = el("tr");
  const td = el("td", "", text);
  td.colSpan = columns;
  tr.appendChild(td);
  body.appendChild(tr);
}

function badge(text) { return el("span", "badge " + text, text); }

function renderUploads(batches) {
  const body = tableHead($("uploads-table"),
    ["When", "File", "Department / system", "Uploaded by", "Received", "Accepted", "Rejected", "Status", ""]);
  if (batches.length === 0) emptyRow(body, 9, "No uploads yet.");
  batches.forEach((b) => {
    const tr = el("tr");
    [b.uploadedAt.replace("T", " ").slice(0, 16), b.fileName, b.department + " / " + b.sourceSystem, b.uploadedBy,
     fmtInt(b.rowsReceived), fmtInt(b.rowsAccepted), fmtInt(b.rowsRejected)].forEach((v, i) => {
      tr.appendChild(el("td", i >= 4 ? "num" : "", v));
    });
    const status = el("td");
    status.appendChild(badge(b.status));
    tr.appendChild(status);
    const action = el("td");
    if (b.rowsRejected > 0 && b.status !== "DELETED") {
      const rej = el("button", "btn btn-light-outline", "Rejected rows");
      rej.type = "button";
      rej.addEventListener("click", () => downloadRejected(b.batchId));
      action.appendChild(rej);
    }
    if (b.canDelete) {
      const del = el("button", "btn btn-light-outline", "Delete upload");
      del.type = "button";
      del.addEventListener("click", () => onDeleteUpload(b));
      action.appendChild(del);
    }
    tr.appendChild(action);
    body.appendChild(tr);
  });
}

async function onDeleteUpload(batch) {
  if (!window.confirm("Delete the upload \"" + batch.fileName + "\"?\n\nThis removes the " + batch.rowsAccepted
      + " rows it added from the dashboard. You can upload a corrected file afterwards.")) return;
  try {
    const result = await apiSend("DELETE", "/api/upload/batches/" + batch.batchId);
    refresh();   // reloads the list (and clears the status line), so show the message afterwards
    showStatus("Deleted upload: " + fmtInt(result.rowsRemoved) + " rows removed.", false);
  } catch (err) {
    showStatus(err.message, true);
  }
}

// ---------------------------------------------------------------- 16. user management (administrators)
function fillRoleSelect(select, selected) {
  clear(select);
  Object.keys(ROLE_LABELS).forEach((r) => {
    const o = el("option", "", ROLE_HELP[r]);
    o.value = r;
    o.selected = r === selected;
    select.appendChild(o);
  });
}

function fillDeptSelect(select, selected) {
  clear(select);
  const any = el("option", "", "All departments");
  any.value = "";
  select.appendChild(any);
  state.departments.forEach((d) => {
    const o = el("option", "", d.name);
    o.value = d.code;
    o.selected = d.code === selected;
    select.appendChild(o);
  });
}

function usersMessage(text, isError) {
  const box = $("users-message");
  box.textContent = text;
  box.className = "status" + (isError ? " error" : "");
}

/** Sends a change for one person, then reloads the list. */
async function changeUser(person, change, doneText) {
  try {
    await apiSend("PATCH", "/api/admin/users/" + person.userId, change);
    usersMessage(doneText, false);
    refresh();
  } catch (err) {
    usersMessage(err.message, true);
  }
}

function renderUsers(people, invites) {
  $("users-message").className = "status hidden";
  fillRoleSelect($("new-invite-role"), "OPERATIONS");
  fillDeptSelect($("new-invite-dept"), "");

  // --- access requests ---
  const pending = people.filter((p) => p.status === "PENDING");
  $("pending-card").classList.toggle("hidden", pending.length === 0);
  const pBody = tableHead($("pending-table"), ["Name", "Email", "Job title", "Give them this role", "Department", ""]);
  pending.forEach((p) => {
    const tr = el("tr");
    [p.displayName, p.email, p.jobTitle || ""].forEach((v) => tr.appendChild(el("td", "", v)));
    const roleSel = el("select");
    fillRoleSelect(roleSel, "EXECUTIVE");
    const deptSel = el("select");
    fillDeptSelect(deptSel, "");
    const roleTd = el("td"); roleTd.appendChild(roleSel); tr.appendChild(roleTd);
    const deptTd = el("td"); deptTd.appendChild(deptSel); tr.appendChild(deptTd);
    const actions = el("td");
    const approve = el("button", "btn btn-gold", "Approve");
    approve.type = "button";
    approve.addEventListener("click", () => changeUser(p, { role: roleSel.value, departmentCode: deptSel.value, status: "ACTIVE" },
      "Approved " + p.email + "."));
    const reject = el("button", "btn btn-light-outline", "Reject");
    reject.type = "button";
    reject.addEventListener("click", () => changeUser(p, { status: "REJECTED" }, "Rejected " + p.email + "."));
    actions.appendChild(approve);
    actions.appendChild(reject);
    tr.appendChild(actions);
    pBody.appendChild(tr);
  });

  // --- open invitations ---
  const iBody = tableHead($("invites-table"), ["Email", "Role", "Department", "Invited by", "Expires", ""]);
  if (invites.length === 0) emptyRow(iBody, 6, "No open invitations.");
  invites.forEach((i) => {
    const tr = el("tr");
    [i.email, roleLabel(i.role), i.departmentCode || "All", i.invitedBy, i.expiresAt.replace("T", " ").slice(0, 16)]
      .forEach((v) => tr.appendChild(el("td", "", v)));
    const td = el("td");
    const revoke = el("button", "btn btn-light-outline", "Revoke");
    revoke.type = "button";
    revoke.addEventListener("click", async () => {
      try { await apiSend("DELETE", "/api/admin/invites/" + i.inviteId); usersMessage("Invitation revoked.", false); refresh(); }
      catch (err) { usersMessage(err.message, true); }
    });
    td.appendChild(revoke);
    tr.appendChild(td);
    iBody.appendChild(tr);
  });

  // --- everyone else ---
  const others = people.filter((p) => p.status !== "PENDING");
  const uBody = tableHead($("users-table"), ["Name", "Email", "Job title", "Role", "Department", "Status", "Last sign-in", ""]);
  others.forEach((p) => {
    const tr = el("tr");
    [p.displayName, p.email, p.jobTitle || ""].forEach((v) => tr.appendChild(el("td", "", v)));
    const roleSel = el("select");
    fillRoleSelect(roleSel, p.role);
    const deptSel = el("select");
    fillDeptSelect(deptSel, p.departmentCode || "");
    const roleTd = el("td"); roleTd.appendChild(roleSel); tr.appendChild(roleTd);
    const deptTd = el("td"); deptTd.appendChild(deptSel); tr.appendChild(deptTd);
    const st = el("td"); st.appendChild(badge(p.status)); tr.appendChild(st);
    tr.appendChild(el("td", "", p.lastLoginAt ? p.lastLoginAt.replace("T", " ").slice(0, 16) : "never"));
    const actions = el("td");
    if (p.status === "ACTIVE") {
      const save = el("button", "btn btn-dark", "Save");
      save.type = "button";
      save.addEventListener("click", () => changeUser(p, { role: roleSel.value, departmentCode: deptSel.value },
        "Saved changes for " + p.email + "."));
      const remove = el("button", "btn btn-light-outline", "Remove");
      remove.type = "button";
      remove.addEventListener("click", () => {
        if (window.confirm("Remove " + p.displayName + " (" + p.email + ")?\n\nThey will not be able to sign in. Their past activity stays in the audit log.")) {
          changeUser(p, { status: "REMOVED" }, "Removed " + p.email + ".");
        }
      });
      actions.appendChild(save);
      actions.appendChild(remove);
    } else {
      const back = el("button", "btn btn-dark", "Reactivate");
      back.type = "button";
      back.addEventListener("click", () => changeUser(p, { role: roleSel.value, departmentCode: deptSel.value, status: "ACTIVE" },
        "Reactivated " + p.email + "."));
      const erase = el("button", "btn btn-danger", "Delete permanently");
      erase.type = "button";
      erase.addEventListener("click", () => onDeleteUserForGood(p));
      actions.appendChild(back);
      actions.appendChild(erase);
    }
    tr.appendChild(actions);
    uBody.appendChild(tr);
  });
}

/** Erases a removed or rejected person completely (their uploads stay, shown as "Deleted user"). */
async function onDeleteUserForGood(p) {
  if (!window.confirm("Delete " + p.displayName + " (" + p.email + ") permanently?\n\n"
      + "Their name, email and password are erased and this cannot be undone. Data they uploaded stays, shown as \"Deleted user\".")) return;
  try {
    await apiSend("DELETE", "/api/admin/users/" + p.userId + "/permanent");
    refresh();
    usersMessage("Deleted " + p.email + " permanently.", false);
  } catch (err) {
    usersMessage(err.message, true);
  }
}

async function onCreateInvite(event) {
  event.preventDefault();
  const email = $("new-invite-email").value;
  if (!isUmbcEmail(email)) { usersMessage("Use a UMBC email address (it must end in @umbc.edu).", true); return; }
  try {
    const invite = await apiSend("POST", "/api/admin/invites", {
      email: email, role: $("new-invite-role").value, departmentCode: $("new-invite-dept").value
    });
    $("invite-result-email").textContent = invite.email;
    $("invite-result").classList.add("hidden");
    $("invite-result-link").value = "";
    $("new-invite-email").value = "";

    if (invite.emailStatus === "SENT") {
        usersMessage("Invitation emailed to " + invite.email + ".", false);
    } else {
        usersMessage("Invitation created. Email delivery not confirmed.", false);
    }

    keepLinkAndReload();
      } catch (err) {
        usersMessage(err.message, true);
      }
    }

/** Reload the lists but keep the new invitation link on screen so it can be copied. */
function keepLinkAndReload() {
  const link = $("invite-result-link").value;
  const email = $("invite-result-email").textContent;
  const note = $("invite-result-note").textContent;
  Promise.all([apiGet("/api/admin/users"), apiGet("/api/admin/invites")]).then((r) => {
    renderUsers(r[0], r[1]);
    $("invite-result-email").textContent = email;
    $("invite-result-link").value = link;
    $("invite-result-note").textContent = note;
    $("invite-result").classList.remove("hidden");
    usersMessage("Invitation emailed to " + email + ".", false);
  }).catch((err) => usersMessage(err.message, true));
}

async function onCopyInvite() {
  const field = $("invite-result-link");
  try { await navigator.clipboard.writeText(field.value); usersMessage("Link copied.", false); }
  catch (e) { field.select(); usersMessage("Press Ctrl+C to copy the selected link.", false); }
}

// ---------------------------------------------------------------- 13. start-up
function wire() {
  $("login-form").addEventListener("submit", onLogin);
  $("btn-logout").addEventListener("click", onLogout);
  $("btn-profile").addEventListener("click", openProfile);
  $("prof-close").addEventListener("click", () => $("profile-modal").close());
  $("profile-form").addEventListener("submit", onSaveProfile);
  $("password-form").addEventListener("submit", onChangePassword);
  $("request-form").addEventListener("submit", onRequestAccess);
  $("invite-form").addEventListener("submit", onAcceptInvite);
  $("invite-create-form").addEventListener("submit", onCreateInvite);
  $("invite-copy").addEventListener("click", onCopyInvite);
  $("link-request").addEventListener("click", (e) => { e.preventDefault(); showAuthPane("request"); });
  document.querySelectorAll(".link-back").forEach((a) => a.addEventListener("click", (e) => { e.preventDefault(); showAuthPane("login"); }));
  $("btn-upload").addEventListener("click", () => {
    $("upload-result").className = "upload-result hidden";
    $("upload-file").value = "";
    $("upload-modal").showModal();
  });
  $("upload-cancel").addEventListener("click", () => $("upload-modal").close());
  $("upload-form").addEventListener("submit", onUploadSubmit);
  $("btn-briefing").addEventListener("click", onBriefing);
  $("btn-csv").addEventListener("click", onDownloadCsv);
  $("story-form").addEventListener("submit", onSubmitStory);

  document.querySelectorAll("#presets button").forEach((b) => b.addEventListener("click", () => applyPreset(b.dataset.preset)));
  $("range-from").addEventListener("change", onCustomRange);
  $("range-to").addEventListener("change", onCustomRange);
  $("group-by").addEventListener("change", (e) => { state.groupBy = e.target.value; refresh(); });
  $("persona").addEventListener("change", (e) => { state.department = e.target.value; state.site = ""; refresh(); });
  $("site-filter").addEventListener("change", (e) => { state.site = e.target.value; refresh(); });
  $("breakdown-by").addEventListener("change", refresh);
  document.querySelectorAll("#tabs button").forEach((b) => b.addEventListener("click", () => switchView(b.dataset.view)));
  setupDropZone();

  // Print charts with light colors, then restore the dark theme.
  window.addEventListener("beforeprint", () => Object.values(state.charts).forEach((c) => { c.resize(); }));
}

async function start() {
  wire();
  setRange(state.from, state.to);
  if (await openInviteFromHash()) return;      // someone opened an invitation link
  let saved = null;
  try { saved = JSON.parse(sessionStorage.getItem("bnd-session") || "null"); } catch (e) { saved = null; }
  if (saved && saved.token && saved.user) {
    state.token = saved.token;
    state.user = saved.user;
    try { await enterApp(); return; } catch (e) { /* fall through to sign-in */ }
  }
  showLogin();
}

start();
