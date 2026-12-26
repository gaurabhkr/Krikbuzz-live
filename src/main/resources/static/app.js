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
};

/* ---------- small helpers ---------- */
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
  loadOverSelect();
  // Catch-up first (REST), then connect WS for live frames only.
  await Promise.all([refreshScoreboard(), refreshLeaderboard(), refreshChat(), backfillFeed()]);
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
  try {
    const match = await api("/matches/" + MATCH);
    const sb = match.scoreboard;
    $("scoreRuns").textContent = sb.runs;
    $("scoreWickets").textContent = sb.wickets;
    // Overs label computed from parts (record methods aren't serialized).
    $("scoreOvers").textContent = (sb.overNumber - 1) + "." + sb.ballInOver;
    $("scoreRR").textContent = Number(sb.runRate).toFixed(2);
    // Predictions are for the current innings' upcoming overs.
    state.currentInnings = match.currentInnings || 1;
    const overSelect = $("predOver");
    if (overSelect.dataset.innings !== String(state.currentInnings)) {
      overSelect.dataset.innings = String(state.currentInnings);
      overSelect.replaceChildren();
    }
    if (overSelect.options.length === 0) {
      for (let o = sb.overNumber; o <= 20; o++) {
        const opt = document.createElement("option");
        opt.value = o;
        opt.textContent = "Over " + o;
        overSelect.appendChild(opt);
      }
      overSelect.value = String(sb.overNumber);
    }
  } catch (err) {
    $("scoreRuns").textContent = "–";
    setMessage($("predictionMessage"), "Scoreboard unavailable: " + err.message, "error");
  }
}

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

/* ---------- predictions ---------- */
$("predictionForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  const bucket = document.querySelector('input[name="bucket"]:checked').value;
  try {
    await api("/matches/" + MATCH + "/predictions", {
      method: "POST",
      body: JSON.stringify({ innings: state.currentInnings, over: parseInt($("predOver").value, 10), bucket: parseInt(bucket, 10) }),
    });
    setMessage($("predictionMessage"), "Prediction saved!", "message");
    refreshLeaderboard();
  } catch (err) {
    setMessage($("predictionMessage"), err.message, "error");
  }
});

async function refreshLeaderboard() {
  try {
    const rows = await api("/matches/" + MATCH + "/leaderboard");
    const ol = $("leaderboard");
    setMessage($("leaderboardError"), "", "");
    if (!rows.length) { ol.replaceChildren(emptyItem("No predictions yet.")); return; }
    ol.replaceChildren(...rows.slice(0, 10).map((r) => {
      const li = document.createElement("li");
      li.textContent = "User #" + r.userId + " — " + r.points + " pts";
      return li;
    }));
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
async function loadOverSelect() { /* populated by refreshScoreboard */ }

/* ---------- boot ---------- */
if (state.token) {
  renderAuthArea();
  initApp();
} else {
  renderAuthArea();
  showAuthView();
}
