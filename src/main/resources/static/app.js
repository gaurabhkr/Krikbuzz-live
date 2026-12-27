/* Krikbuzz Live — vanilla SPA (functional, minimal; UI polish later). */
"use strict";

const API = "/api";
const MATCH = "demo";
const LS_TOKEN = "krikbuzz_token";
const LS_SEQ = "krikbuzz_lastSeq";

const $ = (id) => document.getElementById(id);
const state = {
  token: localStorage.getItem(LS_TOKEN),
  user: null,
  lastSeq: parseInt(localStorage.getItem(LS_SEQ) || "0", 10),
  ws: null,
  reconnectTimer: null,
  currentInnings: 1,
  charts: null,
  chartsReq: 0,
  teams: null,
  currentPlayers: null,
  scorecardReq: 0,
  overKey: null,
  lbPoints: {},
};

/* ---------- small helpers ---------- */
/* Cricket overs notation: completed overs + balls bowled in the current over.
   The backend's overNumber/ballInOver point at the NEXT ball (1-based), so the
   display subtracts one from each: 6 legal balls → overNumber 2, ballInOver 1 → "1.0". */
function oversText(overNumber, ballInOver) {
  return (overNumber - 1) + "." + (ballInOver - 1);
}
async function api(path, options = {}) {
  const headers = { "Content-Type": "application/json", ...(options.headers || {}) };
  if (state.token) headers.Authorization = "Bearer " + state.token;
  const res = await fetch(API + path, { ...options, headers });
  let body = null;
  try { body = await res.json(); } catch { /* no body */ }
  if (!res.ok) {
    const err = new Error((body && body.error) || "Request failed (" + res.status + ")");
    err.status = res.status;
    throw err;
  }
  return body;
}

function setMessage(el, text, kind) {
  el.textContent = text;
  el.hidden = !text;
  el.className = kind || "message";
}

/* setMessage + a one-shot CSS animation (pop for success, shake for errors). */
function flashMessage(el, text, kind) {
  setMessage(el, text, kind);
  void el.offsetWidth; // restart the animation on repeated messages
  el.classList.add(kind === "error" ? "is-error" : "is-saved");
}

/* ---------- auth ---------- */
function showAuthView() {
  $("appView").hidden = true;
  $("authView").hidden = false;
}
function showAppView() {
  $("authView").hidden = true;
  $("appView").hidden = false;
}
function clearSession() {
  state.token = null;
  state.user = null;
  localStorage.removeItem(LS_TOKEN);
  closeWs();
  renderAuthArea();
  showAuthView();
}
function renderAuthArea() {
  const el = $("authArea");
  if (!state.token) {
    el.textContent = "";
    return;
  }
  const btn = document.createElement("button");
  btn.type = "button";
  btn.className = "link-btn";
  btn.textContent = "Sign out" + (state.user ? " (" + state.user.email + ")" : "");
  btn.onclick = () => clearSession();
  el.replaceChildren(btn);
}

$("authSwitchBtn").addEventListener("click", () => {
  const signup = $("authNameLabel").hidden;
  $("authNameLabel").hidden = !signup;
  $("authName").hidden = !signup;
  $("authTitle").textContent = signup ? "Create account" : "Sign in";
  $("authSwitchBtn").textContent = signup ? "Have an account? Sign in" : "Create account instead";
});

$("authForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const isSignup = !$("authName").hidden;
  const payload = {
    email: $("authEmail").value.trim(),
    password: $("authPassword").value,
  };
  if (isSignup) payload.name = $("authName").value.trim();
  try {
    const data = await api("/auth/" + (isSignup ? "signup" : "login"), {
      method: "POST",
      body: JSON.stringify(payload),
    });
    state.token = data.token;
    state.user = data.user;
    localStorage.setItem(LS_TOKEN, state.token);
    renderAuthArea();
    initApp();
  } catch (err) {
    setMessage($("authError"), err.message, "error");
  }
});

/* ---------- app boot ---------- */
async function initApp() {
  showAppView();
  try {
    state.user = await api("/me");
    if (state.user.role === "ADMIN") $("adminSimulate").hidden = false;
  } catch (err) {
    if (err.status === 401) {
      clearSession();
      return;
    }
    /* keep cached */
  }
  renderAuthArea();
  // Catch-up first (REST), then connect WS for live frames only.
  await Promise.all([refreshScoreboard(), refreshLeaderboard(), refreshChat(), backfillFeed(), loadTeams()]);
  connectWs();
}

/**
 * Replay every ball since the last seen seq before WS connects (plan.md M3:
 * "reconnecting client sends last seq and gets every missed ball, in order,
 * before live ones"). Rendering is the same as WS delivery; we only skip the
 * per-ball scoreboard refresh, which the single refreshScoreboard() above covers.
 */
async function backfillFeed() {
  try {
    const data = await api("/matches/" + MATCH + "/balls?since=" + state.lastSeq);
    for (const ball of data.balls || []) {
      appendFeed(ball, { skipRefresh: true });
    }
  } catch { /* WS will still replay; never block boot */ }
}

async function refreshScoreboard() {
  // Only the newest refresh may render: overlapping calls (boot + WS + a 409 retry)
  // can resolve out of order, which would flash stale overs/score and rebuild the
  // over picker from an older state.
  const req = (state.scoreReq = (state.scoreReq || 0) + 1);
  try {
    const match = await api("/matches/" + MATCH);
    if (req !== state.scoreReq) return;
    const sb = match.scoreboard;
    $("scoreRuns").textContent = sb.runs;
    $("scoreWickets").textContent = sb.wickets;
    // Overs label computed from parts (record methods aren't serialized).
    $("scoreOvers").textContent = oversText(sb.overNumber, sb.ballInOver);
    $("scoreRR").textContent = Number(sb.runRate).toFixed(2);
    // Predictions are for the current innings' upcoming overs.
    state.currentInnings = match.currentInnings || 1;
    syncPredictionOvers(sb);
    // A new over (or innings) just began, so the previous over is final: rescore.
    const overKey = state.currentInnings + ":" + sb.overNumber;
    if (state.overKey && state.overKey !== overKey) refreshLeaderboard();
    state.overKey = overKey;
    refreshCharts();
    refreshScorecard();
  } catch (err) {
    if (req !== state.scoreReq) return;
    $("scoreRuns").textContent = "–";
    setMessage($("predictionMessage"), "Scoreboard unavailable: " + err.message, "error");
  }
}

/* ---------- charts (Manhattan + run worm) ----------
   Data comes from GET /api/matches/{id}/charts?innings= (aggregated from the DB,
   not from the capped replay list). Inline SVG only — no chart library. */
const SVG_NS = "http://www.w3.org/2000/svg";

function svgNode(tag, attrs, text) {
  const el = document.createElementNS(SVG_NS, tag);
  if (attrs) for (const k in attrs) el.setAttribute(k, attrs[k]);
  if (text !== undefined) el.textContent = text;
  return el;
}

function niceCeiling(value, step) {
  return Math.max(step, Math.ceil(value / step) * step);
}

async function refreshCharts() {
  const innings = state.currentInnings;
  const req = (state.chartsReq = (state.chartsReq || 0) + 1);
  try {
    const data = await api("/matches/" + MATCH + "/charts?innings=" + innings);
    // Ignore stale responses (innings rotated or a newer request superseded this one).
    if (req !== state.chartsReq || data.innings !== state.currentInnings) return;
    setMessage($("chartsError"), "", "");
    renderCharts(data);
  } catch (err) {
    if (req !== state.chartsReq) return;
    setMessage($("chartsError"), "Charts unavailable: " + err.message, "error");
  }
}

function renderCharts(data) {
  const prev = state.charts;
  let mode = "all";
  if (prev && prev.innings === data.innings) {
    mode = data.overs.length > prev.overs.length ? "new" : "none";
  }
  state.charts = data;
  const oversCount = data.overs.length;
  $("chartsMeta").textContent = "Innings " + data.innings + " · " + data.totalRuns + "/" + data.totalWickets
    + (oversCount ? " · " + oversCount + (oversCount === 1 ? " over" : " overs") : "");
  renderManhattan(data);
  renderWorm(data);
  renderRR(data);
  renderBatters(data);
  renderChartsTable(data);
  renderBattersTable(data);
  if (window.KrikMotion && typeof window.KrikMotion.charts === "function") {
    window.KrikMotion.charts($("chartsCard"), mode);
  }
}

function renderManhattan(data) {
  const host = $("manhattanChart");
  const overs = data.overs || [];
  const W = Math.max(260, Math.round(host.clientWidth || 520));
  const H = 180;
  host.replaceChildren();
  if (!overs.length) {
    host.setAttribute("aria-label", "Runs per over chart — waiting for the first over.");
    const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, "text-anchor": "middle", class: "c-empty" }, "Waiting for the first ball…"));
    host.appendChild(svg);
    return;
  }
  const best = overs.reduce((a, b) => (b.runs > a.runs ? b : a));
  host.setAttribute("aria-label", "Runs per over bar chart. Best over: over " + best.over + " with " + best.runs + " runs.");
  const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
  host.appendChild(svg);

  const pad = { l: 26, r: 8, t: 20, b: 22 };
  const plotW = W - pad.l - pad.r;
  const plotH = H - pad.t - pad.b;
  const baseY = pad.t + plotH;
  const slots = Math.max(20, overs.length);
  const slotW = plotW / slots;
  const maxRuns = Math.max(...overs.map((o) => o.runs), 1);
  const step = maxRuns <= 24 ? 6 : 10;
  const yMax = niceCeiling(maxRuns, step);
  const yOf = (v) => baseY - (v / yMax) * plotH;

  [0, yMax / 2, yMax].forEach((v) => {
    const y = yOf(v);
    svg.appendChild(svgNode("line", { x1: pad.l, x2: W - pad.r, y1: y, y2: y, class: v === 0 ? "c-axis" : "c-grid" }));
    svg.appendChild(svgNode("text", { x: pad.l - 6, y: y + 3.5, "text-anchor": "end", class: "c-text" }, String(v)));
  });

  overs.forEach((o, i) => {
    const cx = pad.l + (o.over - 1) * slotW + slotW / 2;
    const bw = Math.max(4, Math.min(30, slotW * 0.62));
    const x = cx - bw / 2;
    const g = svgNode("g", { class: "m-bar" + (i === overs.length - 1 ? " m-bar-new is-current" : "") });
    const sixH = ((o.sixes * 6) / yMax) * plotH;
    const fourH = ((o.fours * 4) / yMax) * plotH;
    const totalH = (o.runs / yMax) * plotH;
    const otherH = Math.max(0, totalH - sixH - fourH);
    let y = baseY;
    const seg = (h, cls) => {
      if (h <= 0.01) return;
      y -= h;
      g.appendChild(svgNode("rect", { x, y, width: bw, height: h, rx: 1.5, class: cls }));
    };
    seg(otherH, "seg-other");
    seg(fourH, "seg-four");
    seg(sixH, "seg-six");
    if (o.wickets > 0) {
      g.appendChild(svgNode("circle", { cx, cy: Math.max(pad.t - 6, y - 8), r: 3.4, class: "seg-wicket" }));
    }
    svg.appendChild(g);
  });

  const labelStep = slotW < 25 ? 5 : slotW < 34 ? 2 : 1;
  for (let idx = 0; idx < slots; idx++) {
    const overNo = idx + 1;
    if ((overNo - 1) % labelStep !== 0 && overNo !== 20) continue;
    const cx = pad.l + idx * slotW + slotW / 2;
    svg.appendChild(svgNode("text", { x: cx, y: H - 6, "text-anchor": "middle", class: "c-text" }, String(overNo)));
  }
}

function renderWorm(data) {
  const host = $("wormChart");
  const overs = data.overs || [];
  const W = Math.max(260, Math.round(host.clientWidth || 520));
  const H = 180;
  host.replaceChildren();
  if (!overs.length) {
    host.setAttribute("aria-label", "Cumulative runs by over chart — waiting for the first over.");
    const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, "text-anchor": "middle", class: "c-empty" }, "Waiting for the first ball…"));
    host.appendChild(svg);
    return;
  }
  host.setAttribute("aria-label", "Cumulative runs by over line chart: " + data.totalRuns + " runs after "
    + overs.length + (overs.length === 1 ? " over." : " overs."));
  const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
  host.appendChild(svg);

  const pad = { l: 26, r: 10, t: 16, b: 22 };
  const plotW = W - pad.l - pad.r;
  const plotH = H - pad.t - pad.b;
  const baseY = pad.t + plotH;
  const maxOver = Math.max(20, overs[overs.length - 1].over);
  const yMax = niceCeiling(Math.max(data.totalRuns, 6), 6);
  const xOf = (over) => pad.l + (over / maxOver) * plotW;
  const yOf = (runs) => baseY - (runs / yMax) * plotH;

  [0, yMax / 2, yMax].forEach((v) => {
    const y = yOf(v);
    svg.appendChild(svgNode("line", { x1: pad.l, x2: W - pad.r, y1: y, y2: y, class: v === 0 ? "c-axis" : "c-grid" }));
    svg.appendChild(svgNode("text", { x: pad.l - 6, y: y + 3.5, "text-anchor": "end", class: "c-text" }, String(v)));
  });
  const xticks = maxOver <= 20 ? [0, 5, 10, 15, 20] : [0, 10, 20, 30, 40, 50];
  xticks.forEach((t) => {
    if (t > maxOver) return;
    svg.appendChild(svgNode("text", { x: xOf(t), y: H - 6, "text-anchor": "middle", class: "c-text" }, String(t)));
  });

  const pts = [[0, 0]].concat(overs.map((o) => [o.over, o.cumulativeRuns]));
  const lineD = pts.map(([o, r], i) => (i === 0 ? "M" : "L") + xOf(o).toFixed(1) + " " + yOf(r).toFixed(1)).join(" ");
  const last = pts[pts.length - 1];
  const areaD = lineD + " L" + xOf(last[0]).toFixed(1) + " " + baseY.toFixed(1)
    + " L" + xOf(0).toFixed(1) + " " + baseY.toFixed(1) + " Z";
  svg.appendChild(svgNode("path", { d: areaD, class: "c-worm-area" }));
  svg.appendChild(svgNode("path", { d: lineD, class: "c-worm-line" }));
  pts.slice(1).forEach(([o, r], i) => {
    const isLast = i === pts.length - 2;
    svg.appendChild(svgNode("circle", {
      cx: xOf(o), cy: yOf(r), r: isLast ? 4 : 2.4,
      class: "c-worm-dot" + (isLast ? " c-worm-dot-last" : ""),
    }));
  });
}

function renderRR(data) {
  const host = $("rrChart");
  host.replaceChildren();
  if (!host) return;
  const W = Math.max(260, Math.round(host.clientWidth || 520));
  const H = 150;
  const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
  host.appendChild(svg);
  const pad = { l: 30, r: 12, t: 22, b: 22 };
  const plotW = W - pad.l - pad.r;
  const plotH = H - pad.t - pad.b;
  const baseY = pad.t + plotH;

  const rates = [data.currentRunRate, data.requiredRunRate].filter((v) => v != null && v >= 0);
  const has = (v) => v != null && v >= 0;
  const yMax = niceCeiling(Math.max(...rates, 3), 2);
  const yOf = (v) => baseY - (v / yMax) * plotH;
  const labelAt = (v) => (has(v) ? "+" + v.toFixed(2) : "–");

  host.setAttribute("aria-label", data.target != null && has(data.requiredRunRate)
    ? "Current run rate " + data.currentRunRate.toFixed(2) + ", required " + data.requiredRunRate.toFixed(2)
      + " to reach " + data.target + " from " + data.totalRuns + " with " + data.ballsRemaining + " balls left."
    : "Current run rate " + data.currentRunRate.toFixed(2) + ".");

  [0, yMax / 2, yMax].forEach((v) => {
    const y = yOf(v);
    svg.appendChild(svgNode("line", { x1: pad.l, x2: W - pad.r, y1: y, y2: y, class: v === 0 ? "c-rr-axis" : "c-grid" }));
    svg.appendChild(svgNode("text", { x: pad.l - 6, y: y + 3.5, "text-anchor": "end", class: "c-rr-label" }, String(v)));
  });

  const rightX = W - pad.r;
  if (has(data.currentRunRate)) {
    const y = yOf(data.currentRunRate);
    svg.appendChild(svgNode("line", { x1: pad.l, x2: rightX, y1: y, y2: y, class: "c-rr-line c-rr-current" }));
    svg.appendChild(svgNode("text", { x: rightX, y: y - 5, "text-anchor": "end", class: "c-rr-label" }, "current " + labelAt(data.currentRunRate)));
  }
  if (has(data.requiredRunRate)) {
    const y = yOf(data.requiredRunRate);
    svg.appendChild(svgNode("line", { x1: pad.l, x2: rightX, y1: y, y2: y, class: "c-rr-line c-rr-required" }));
    svg.appendChild(svgNode("text", { x: rightX, y: y + 13, "text-anchor": "end", class: "c-rr-label" }, "required " + labelAt(data.requiredRunRate)));
  }

  const notes = [];
  if (data.target != null) notes.push("target " + data.target);
  notes.push("projected " + (data.projectedRuns != null ? data.projectedRuns : "–"));
  notes.push(data.ballsRemaining + " balls left");
  svg.appendChild(svgNode("text", { x: pad.l, y: H - 8, class: "c-rr-label" }, notes.join("  ·  ")));
}

function renderBatters(data) {
  const host = $("battersChart");
  host.replaceChildren();
  if (!host) return;
  const batters = data.batters || [];
  const W = Math.max(260, Math.round(host.clientWidth || 520));
  const H = 190;
  const svg = svgNode("svg", { viewBox: "0 0 " + W + " " + H, "aria-hidden": "true", focusable: "false" });
  host.appendChild(svg);
  const pad = { l: 74, r: 16, t: 16, b: 20 };
  const plotW = W - pad.l - pad.r;
  const plotH = H - pad.t - pad.b;
  const baseY = pad.t + plotH;

  if (!batters.length) {
    host.setAttribute("aria-label", "No batting data yet.");
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, "text-anchor": "middle", class: "c-empty" }, "No batting data yet."));
    return;
  }
  host.setAttribute("aria-label", "Batter runs by delivery: " + batters.join("; "));
  const rowH = Math.min(30, Math.floor(plotH / batters.length));
  const maxRuns = Math.max(...batters.map((b) => b.runs), 1);
  const xOf = (runs) => pad.l + (runs / maxRuns) * plotW;

  batters.forEach((b, i) => {
    const y = pad.t + i * rowH + rowH / 2;
    svg.appendChild(svgNode("text", { x: pad.l - 8, y: y + 3.5, "text-anchor": "end", class: "b-batter-label" },
      b.batter + "  " + b.runs + " (" + b.balls + ")"));
    const segs = [
      { cls: "b-seg-dot", v: b.dots },
      { cls: "b-seg-one", v: b.ones },
      { cls: "b-seg-two", v: b.twos },
      { cls: "b-seg-four", v: b.fours },
      { cls: "b-seg-six", v: b.sixes },
    ];
    let x = pad.l;
    const totalBalls = Math.max(1, b.balls);
    segs.forEach((seg) => {
      const wpx = (seg.v / totalBalls) * plotW;
      if (wpx < 0.5) return;
      svg.appendChild(svgNode("rect", {
        x, y: y - rowH / 2, width: wpx, height: Math.max(4, rowH - 6), rx: 2, class: seg.cls,
      }));
      x += wpx;
    });
  });
}

function renderChartsTable(data) {
  const tbody = $("chartsTable").querySelector("tbody");
  tbody.replaceChildren(...(data.overs || []).map((o) => {
    const tr = document.createElement("tr");
    [o.over, o.runs, o.wickets, o.cumulativeRuns].forEach((v) => {
      const td = document.createElement("td");
      td.textContent = String(v);
      tr.appendChild(td);
    });
    return tr;
  }));
}

function renderBattersTable(data) {
  const tbody = $("battersTable").querySelector("tbody");
  tbody.replaceChildren(...(data.batters || []).map((b) => {
    const tr = document.createElement("tr");
    [b.batter, b.runs, b.balls, b.dots, b.ones, b.twos, b.fours, b.sixes, b.strikeRate.toFixed(1)].forEach((v) => {
      const td = document.createElement("td");
      td.textContent = String(v);
      tr.appendChild(td);
    });
    return tr;
  }));
}

/* ---------- teams (static squads, both teams in tables) ----------
   GET /api/matches/{id}/teams returns the two fixed 12-player squads; the rows
   for the current striker / non-striker / bowler are highlighted from the
   scorecard's `current` block. */
async function loadTeams() {
  try {
    const data = await api("/matches/" + MATCH + "/teams");
    state.teams = data;
    setMessage($("teamsError"), "", "");
    renderTeams();
  } catch (err) {
    setMessage($("teamsError"), "Teams unavailable: " + err.message, "error");
  }
}

function renderTeams() {
  const host = $("teamsBody");
  if (!state.teams || !host) return;
  const teams = [state.teams.teamA, state.teams.teamB];
  $("teamsMeta").textContent = teams.map((t) => t.name).join(" vs ");
  host.replaceChildren(...teams.map((team) => {
    const block = document.createElement("div");
    block.className = "team-block";
    const h3 = document.createElement("h3");
    h3.textContent = team.name;
    const wrap = document.createElement("div");
    wrap.className = "table-wrap";
    const table = document.createElement("table");
    table.className = "data-table team-table";
    const thead = document.createElement("thead");
    const headRow = document.createElement("tr");
    [["Player", ""], ["Role", ""], ["Status", "num"]].forEach(([label, cls]) => {
      const th = document.createElement("th");
      th.scope = "col";
      th.textContent = label;
      if (cls) th.className = cls;
      headRow.appendChild(th);
    });
    thead.appendChild(headRow);
    const tbody = document.createElement("tbody");
    (team.players || []).forEach((p) => {
      const tr = document.createElement("tr");
      tr.dataset.player = p.name;
      const name = document.createElement("th");
      name.scope = "row";
      name.textContent = p.name;
      const role = document.createElement("td");
      role.textContent = p.role;
      const status = document.createElement("td");
      status.className = "team-status num";
      tr.append(name, role, status);
      tbody.appendChild(tr);
    });
    table.append(thead, tbody);
    wrap.appendChild(table);
    block.append(h3, wrap);
    return block;
  }));
  applyTeamHighlights(state.currentPlayers);
}

function applyTeamHighlights(current) {
  const host = $("teamsBody");
  if (!host || !state.teams) return;
  const striker = current && current.striker ? current.striker.batter : null;
  const nonStriker = current && current.nonStriker ? current.nonStriker.batter : null;
  const bowler = current && current.bowler ? current.bowler.bowler : null;
  host.querySelectorAll("tr[data-player]").forEach((tr) => {
    const name = tr.dataset.player;
    let label = "";
    let cls = "";
    if (name === striker) { label = "striker"; cls = "is-striker"; }
    else if (name === nonStriker) { label = "non-striker"; cls = "is-nonstriker"; }
    else if (name === bowler) { label = "bowler"; cls = "is-bowler"; }
    tr.classList.toggle("is-striker", cls === "is-striker");
    tr.classList.toggle("is-nonstriker", cls === "is-nonstriker");
    tr.classList.toggle("is-bowler", cls === "is-bowler");
    const status = tr.querySelector(".team-status");
    if (status) status.textContent = label || "–";
  });
}

/* ---------- scorecard (batting card, bowling figures, FOW, over by over) ----------
   GET /api/matches/{id}/scorecard?innings= is recomputed from the DB (not the
   capped replay list) and refreshed on every ball. */
async function refreshScorecard() {
  const innings = state.currentInnings;
  const req = (state.scorecardReq = (state.scorecardReq || 0) + 1);
  try {
    const data = await api("/matches/" + MATCH + "/scorecard?innings=" + innings);
    if (req !== state.scorecardReq || data.innings !== state.currentInnings) return;
    setMessage($("scorecardError"), "", "");
    renderScorecard(data);
  } catch (err) {
    if (req !== state.scorecardReq) return;
    setMessage($("scorecardError"), "Scorecard unavailable: " + err.message, "error");
  }
}

function scoreCell(tag, text, cls) {
  const el = document.createElement(tag);
  if (cls) el.className = cls;
  el.textContent = text;
  return el;
}

function rowHeader(text) {
  const th = scoreCell("th", text);
  th.scope = "row";
  return th;
}

function emptyTableRow(tbody, colspan, text) {
  const tr = document.createElement("tr");
  const td = scoreCell("td", text, "empty");
  td.colSpan = colspan;
  tr.appendChild(td);
  tbody.replaceChildren(tr);
}

function renderScorecard(data) {
  state.currentPlayers = data.current || null;
  renderPlayerStrip(data.current);
  applyTeamHighlights(data.current);
  $("scorecardMeta").textContent = "Innings " + data.innings + " · " + data.runs + "/" + data.wickets
    + " after " + oversText(data.overNumber, data.ballInOver) + " overs";
  renderBattingCard(data.batting || []);
  renderBowlingCard(data.bowling || []);
  renderFallOfWickets(data.fallOfWickets || []);
  renderOverSummary(data.overs || []);
}

function renderPlayerStrip(current) {
  const striker = current && current.striker;
  const bowler = current && current.bowler;
  $("stripStriker").textContent = striker
    ? striker.batter + " " + striker.runs + (striker.notOut ? "*" : "") + " (" + striker.balls + ")"
    : "–";
  $("stripBowler").textContent = bowler
    ? bowler.bowler + " " + bowler.wickets + "/" + bowler.runsConceded + " (" + bowler.overs + " ov)"
    : "–";
}

function renderBattingCard(rows) {
  const tbody = $("battingTable").querySelector("tbody");
  if (!rows.length) { emptyTableRow(tbody, 7, "Waiting for the first ball…"); return; }
  const current = state.currentPlayers;
  const striker = current && current.striker ? current.striker.batter : null;
  const nonStriker = current && current.nonStriker ? current.nonStriker.batter : null;
  tbody.replaceChildren(...rows.map((b) => {
    const tr = document.createElement("tr");
    if (b.batter === striker) tr.classList.add("is-striker");
    else if (b.batter === nonStriker) tr.classList.add("is-nonstriker");
    tr.append(
      rowHeader(b.batter),
      scoreCell("td", b.dismissal, "dismissal"),
      scoreCell("td", String(b.runs), "num"),
      scoreCell("td", String(b.balls), "num"),
      scoreCell("td", String(b.fours), "num"),
      scoreCell("td", String(b.sixes), "num"),
      scoreCell("td", b.strikeRate.toFixed(1), "num"),
    );
    return tr;
  }));
}

function renderBowlingCard(rows) {
  const tbody = $("bowlingTable").querySelector("tbody");
  if (!rows.length) { emptyTableRow(tbody, 6, "Waiting for the first ball…"); return; }
  tbody.replaceChildren(...rows.map((b) => {
    const tr = document.createElement("tr");
    tr.append(
      rowHeader(b.bowler),
      scoreCell("td", b.overs, "num"),
      scoreCell("td", String(b.maidens), "num"),
      scoreCell("td", String(b.runsConceded), "num"),
      scoreCell("td", String(b.wickets), "num"),
      scoreCell("td", b.economy.toFixed(2), "num"),
    );
    return tr;
  }));
}

function renderFallOfWickets(rows) {
  const ol = $("fowList");
  if (!rows.length) { ol.replaceChildren(emptyItem("No wickets yet.")); return; }
  ol.replaceChildren(...rows.map((f) => {
    const li = document.createElement("li");
    li.className = "is-wicket";
    li.append(
      scoreCell("span", f.wicket + "-" + f.score, "rail-lead"),
      scoreCell("span", "(" + f.batter + ", " + f.dismissal + ", " + f.over + " ov)", "rail-sub"),
    );
    return li;
  }));
}

function renderOverSummary(rows) {
  const ol = $("oversList");
  if (!rows.length) { ol.replaceChildren(emptyItem("No overs yet.")); return; }
  ol.replaceChildren(...rows.map((o) => {
    const li = document.createElement("li");
    if (o.wickets > 0) li.classList.add("is-wicket");
    li.append(
      scoreCell("span", "Ov " + o.over, "rail-lead"),
      scoreCell("span", o.runs + (o.runs === 1 ? " run" : " runs")
        + (o.extras > 0 ? " (" + o.extras + " ex)" : ""), "rail-sub"),
    );
    if (o.wickets > 0) li.appendChild(scoreCell("span", o.wickets + (o.wickets === 1 ? " wkt" : " wkts"), "rail-wkt"));
    li.appendChild(scoreCell("span", o.bowler || "–", "rail-sub"));
    return li;
  }));
}

// Re-render charts at the new width when the viewport changes (no animation).
let chartsResizeTimer = null;
window.addEventListener("resize", () => {
  clearTimeout(chartsResizeTimer);
  chartsResizeTimer = setTimeout(() => {
    if (!state.charts || $("appView").hidden) return;
    renderManhattan(state.charts);
    renderWorm(state.charts);
    renderRR(state.charts);
    renderBatters(state.charts);
  }, 150);
});

function ballClass(ball) {
  if (ball.wicket) return "wicket";
  if (ball.totalRuns === 6) return "six";
  if (ball.totalRuns === 4) return "four";
  if (ball.type === "WIDE" || ball.type === "NO_BALL") return "extra";
  return "";
}

function appendFeed(ball, opts = {}) {
  const feed = $("feed");
  if (feed.querySelector(".empty")) feed.replaceChildren();
  const li = document.createElement("li");
  const seq = document.createElement("span");
  seq.className = "ball-seq";
  seq.textContent = ball.seq + ".";
  const text = document.createElement("span");
  const wicket = ball.wicket ? " · WICKET" : "";
  text.textContent = (ball.commentary || "") + wicket;
  // classList.add("") throws, which used to drop every ordinary (dot) ball from
  // the feed before it was inserted. Only add the class when there is one.
  const outcomeCls = ballClass(ball);
  if (outcomeCls) li.classList.add(outcomeCls);
  li.append(seq, text);
  feed.insertBefore(li, feed.firstChild);
  // Milestone alerts (fifty / century / three-wicket haul) get their own row above the ball.
  if (ball.milestone) {
    const alert = document.createElement("li");
    alert.className = "milestone";
    alert.textContent = ball.milestone;
    feed.insertBefore(alert, feed.firstChild);
  }
  while (feed.children.length > 50) feed.lastChild.remove();
  if (ball.seq > state.lastSeq) {
    state.lastSeq = ball.seq;
    localStorage.setItem(LS_SEQ, String(state.lastSeq));
  }
  if (!opts.skipRefresh) refreshScoreboard();
}

/* ---------- WebSocket ---------- */
function connectWs() {
  if (!state.token) return;
  closeWs();
  const proto = location.protocol === "https:" ? "wss:" : "ws:";
  const ws = new WebSocket(proto + "//" + location.host + "/ws?matchId=" + MATCH + "&since=" + state.lastSeq);
  state.ws = ws;
  const badge = $("connectionBadge");
  badge.textContent = "connecting…";
  badge.className = "connection";
  ws.onopen = () => { badge.textContent = "live"; badge.className = "connection online"; };
  ws.onmessage = (ev) => {
    try {
      const msg = JSON.parse(ev.data);
      if (msg.type === "chat") {
        appendChat(msg.message);
      } else {
        appendFeed(msg);
      }
    } catch { /* ignore malformed */ }
  };
  ws.onclose = () => {
    if (state.ws !== ws) return;
    badge.textContent = "reconnecting…";
    badge.className = "connection offline";
    if (state.token) {
      clearTimeout(state.reconnectTimer);
      state.reconnectTimer = setTimeout(connectWs, 2000);
    }
  };
  ws.onerror = () => ws.close();
}
function closeWs() {
  clearTimeout(state.reconnectTimer);
  state.reconnectTimer = null;
  if (state.ws) { state.ws.onclose = null; state.ws.close(); state.ws = null; }
}

/* ---------- predictions ----------
   Overs are 1-based integers in the API. The scoreboard's overNumber/ballInOver
   point at the NEXT ball, so the current over has started once ballInOver > 1
   (at least one legal ball bowled in it). The dropdown only offers open overs;
   the in-progress over stays listed but disabled so it is obvious why it can't
   be picked (rather than letting the user pick it and hit a 409). */
const PRED_MAX_OVER = 20;
let predBusy = false;

/* Info popover: expands on hover (or keyboard focus) of the (i) and stays open
   while the pointer is over the box; leaves / outside tap / Escape close it.
   Touch has no hover, so a tap opens it and tapping elsewhere closes it. */
(function initPredInfo() {
  const btn = $("predInfoBtn");
  const box = $("predInfoBox");
  if (!btn || !box) return;
  const wrap = btn.closest(".pred-head") || btn.parentElement;
  let escSuppressed = false;
  const isOpen = () => !box.hidden;
  const setOpen = (open) => {
    box.hidden = !open;
    btn.setAttribute("aria-expanded", String(open));
  };
  const open = () => {
    escSuppressed = false;
    if (!isOpen()) setOpen(true);
  };
  const close = () => {
    if (isOpen()) setOpen(false);
  };

  // Hover opens ONLY on the (i) glyph itself (not the whole header/title), and
  // stays open while the pointer travels down into the box. A short grace delay
  // covers the gap between the button and the box.
  let closeTimer = null;
  const cancelClose = () => {
    if (closeTimer) {
      clearTimeout(closeTimer);
      closeTimer = null;
    }
  };
  const scheduleClose = () => {
    cancelClose();
    closeTimer = setTimeout(close, 140);
  };
  btn.addEventListener("pointerenter", (e) => {
    if (e.pointerType !== "touch") {
      cancelClose();
      open();
    }
  });
  btn.addEventListener("pointerleave", (e) => {
    if (e.pointerType !== "touch") scheduleClose();
  });
  box.addEventListener("pointerenter", (e) => {
    if (e.pointerType !== "touch") cancelClose();
  });
  box.addEventListener("pointerleave", (e) => {
    if (e.pointerType !== "touch") scheduleClose();
  });
  btn.addEventListener("focus", () => {
    if (!escSuppressed) open();
  });
  wrap.addEventListener("focusout", (e) => {
    // Keyboard Tab away closes; focus loss to the page body from clicking the
    // box itself (relatedTarget null) must not.
    if (e.relatedTarget && !wrap.contains(e.relatedTarget)) {
      cancelClose();
      close();
    }
  });
  btn.addEventListener("click", (e) => {
    e.stopPropagation();
    open();
  });
  document.addEventListener("pointerdown", (e) => {
    // Only the glyph and the box itself keep it open; clicking the header title
    // or anywhere else counts as outside.
    if (isOpen() && !btn.contains(e.target) && !box.contains(e.target)) {
      cancelClose();
      close();
    }
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && isOpen()) {
      escSuppressed = true;
      close();
      btn.focus();
    }
  });
})();

function updatePredSubmit() {
  const hasOpen = Array.from($("predOver").options).some((o) => !o.disabled);
  $("predSubmit").disabled = predBusy || !hasOpen;
}

function syncPredictionOvers(sb) {
  const sel = $("predOver");
  const innings = String(state.currentInnings);
  const overNumber = sb.overNumber;
  const started = sb.ballInOver > 1;
  const complete = sb.inningsComplete === true || overNumber > PRED_MAX_OVER;
  const key = innings + ":" + overNumber + ":" + (started ? 1 : 0) + ":" + (complete ? 1 : 0);
  if (sel.dataset.key === key) return;
  const sameInnings = sel.dataset.innings === innings;
  const prev = sameInnings ? sel.value : "";
  sel.dataset.key = key;
  sel.dataset.innings = innings;

  sel.replaceChildren();
  let firstOpen = null;
  if (!complete) {
    for (let o = Math.max(1, overNumber); o <= PRED_MAX_OVER; o++) {
      const opt = document.createElement("option");
      opt.value = String(o);
      if (o === overNumber && started) {
        opt.disabled = true;
        opt.textContent = "Over " + o + " · in progress (locked)";
      } else if (o === overNumber) {
        opt.textContent = "Over " + o + " · open now";
      } else {
        opt.textContent = "Over " + o + " · open";
      }
      if (!opt.disabled && firstOpen === null) firstOpen = o;
      sel.appendChild(opt);
    }
  }

  const hint = $("predOverHint");
  if (firstOpen === null) {
    const opt = document.createElement("option");
    opt.disabled = true;
    opt.textContent = "No overs left this innings";
    sel.appendChild(opt);
    hint.textContent = complete
      ? "Innings complete — wait for the next innings to predict again."
      : "No overs left to predict in this innings.";
    hint.classList.add("is-locked");
  } else {
    if (started) {
      hint.textContent = "Over " + overNumber + " has started and is locked. Next open over: Over " + firstOpen + ".";
      hint.classList.add("is-locked");
    } else {
      hint.textContent = "Over " + overNumber + " is open now — it locks at its first legal ball.";
      hint.classList.remove("is-locked");
    }
    if (prev && Number(prev) >= firstOpen && Number(prev) <= PRED_MAX_OVER) sel.value = prev;
    else sel.value = String(firstOpen);
  }
  updatePredSubmit();
  // Subtle pulse whenever the open-over window moves (new over / new innings).
  sel.classList.remove("is-fresh");
  void sel.offsetWidth;
  sel.classList.add("is-fresh");
}

$("predictionForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const sel = $("predOver");
  const over = parseInt(sel.value, 10);
  if (!over) return;
  const bucket = document.querySelector('input[name="bucket"]:checked').value;
  const msg = $("predictionMessage");
  predBusy = true;
  updatePredSubmit();
  try {
    await api("/matches/" + MATCH + "/predictions", {
      method: "POST",
      body: JSON.stringify({ innings: state.currentInnings, over, bucket: parseInt(bucket, 10) }),
    });
    flashMessage(msg, "Prediction saved for Over " + over + "!", "message");
    const card = $("predictionCard");
    card.classList.remove("is-saved");
    void card.offsetWidth;
    card.classList.add("is-saved");
    // One shot per over: move the picker on to the next open over.
    const next = Array.from(sel.options).find((o) => !o.disabled && Number(o.value) > over);
    if (next) sel.value = next.value;
    refreshLeaderboard();
  } catch (err) {
    flashMessage(msg, err.message, "error");
    // The over may have started between the last scoreboard refresh and this submit.
    if (err.status === 409) refreshScoreboard();
  } finally {
    predBusy = false;
    updatePredSubmit();
  }
});

async function refreshLeaderboard() {
  try {
    const rows = await api("/matches/" + MATCH + "/leaderboard");
    const ol = $("leaderboard");
    setMessage($("leaderboardError"), "", "");
    if (!rows.length) { ol.replaceChildren(emptyItem("No predictions yet.")); return; }
    const myId = state.user && state.user.id != null ? Number(state.user.id) : null;
    const prevPoints = state.lbPoints || {};
    const nextPoints = {};
    ol.replaceChildren(...rows.slice(0, 10).map((r, i) => {
      const li = document.createElement("li");
      li.className = "lb-row";
      li.style.setProperty("--i", i);
      const mine = myId !== null && Number(r.userId) === myId;
      if (mine) li.classList.add("is-me");
      const name = document.createElement("span");
      name.className = "lb-name";
      name.textContent = r.userName || ("User #" + r.userId);
      if (mine) {
        const tag = document.createElement("span");
        tag.className = "lb-you";
        tag.textContent = "you";
        name.appendChild(tag);
      }
      const pts = document.createElement("span");
      pts.className = "lb-pts";
      const total = Number(r.points) || 0;
      pts.textContent = total + (total === 1 ? " pt" : " pts");
      if (prevPoints[r.userId] !== undefined && prevPoints[r.userId] !== total) {
        pts.classList.add("just-scored");
      }
      nextPoints[r.userId] = total;
      li.append(name, pts);
      return li;
    }));
    state.lbPoints = nextPoints;
  } catch (err) {
    setMessage($("leaderboardError"), "Leaderboard unavailable: " + err.message, "error");
  }
}

/* ---------- ask ---------- */
$("askForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const q = $("askInput").value.trim();
  try {
    const data = await api("/matches/" + MATCH + "/ask", { method: "POST", body: JSON.stringify({ question: q }) });
    setMessage($("askAnswer"), data.answer, "answer");
  } catch (err) {
    setMessage($("askAnswer"), err.message, "error");
  }
});

/* ---------- chat ---------- */
function chatAuthor(message) {
  return message.userName || ("User #" + message.userId);
}

function appendChat(message) {
  const ul = $("chat");
  if (ul.querySelector(".empty")) ul.replaceChildren();
  const li = document.createElement("li");
  const meta = document.createElement("span");
  meta.className = "chat-meta";
  meta.textContent = chatAuthor(message) + " · " + new Date(message.createdAt).toLocaleTimeString();
  li.append(meta, message.text);
  ul.prepend(li);
  while (ul.children.length > 50) ul.lastChild.remove();
}

async function refreshChat() {
  try {
    const messages = await api("/matches/" + MATCH + "/messages");
    const ul = $("chat");
    setMessage($("chatError"), "", "");
    if (!messages.length) { ul.replaceChildren(emptyItem("No messages yet.")); return; }
    ul.replaceChildren(...messages.map((m) => {
      const li = document.createElement("li");
      const meta = document.createElement("span");
      meta.className = "chat-meta";
      meta.textContent = chatAuthor(m) + " · " + new Date(m.createdAt).toLocaleTimeString();
      li.append(meta, m.text);
      return li;
    }));
  } catch (err) {
    setMessage($("chatError"), "Chat unavailable: " + err.message, "error");
  }
}

$("chatForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const text = $("chatInput").value.trim();
  try {
    await api("/matches/" + MATCH + "/chat", { method: "POST", body: JSON.stringify({ text }) });
    $("chatInput").value = "";
    setMessage($("chatError"), "", "");
    refreshChat();
  } catch (err) {
    setMessage($("chatError"), err.message, "error");
  }
});

/* ---------- admin ---------- */
$("adminSimulate").addEventListener("click", async () => {
  try {
    await api("/matches/" + MATCH + "/simulate", { method: "POST", body: JSON.stringify({ force: "six" }) });
  } catch (err) {
    setMessage($("predictionMessage"), "Simulate failed: " + err.message, "error");
  }
});

/* ---------- misc ---------- */
function emptyItem(text) {
  const li = document.createElement("li");
  li.className = "empty";
  li.textContent = text;
  return li;
}

/* ---------- boot ---------- */
if (state.token) {
  renderAuthArea();
  initApp();
} else {
  renderAuthArea();
  showAuthView();
}
