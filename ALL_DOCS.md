# All Docs — Krikbuzz Live (aggregated)

> Single-file bundle of every Markdown doc in the repo **except** `plan.md` (authoritative store) and `agent.md` (build-agent operating instructions). Kept in sync with the source files. Each section below mirrors one source file.

## Contents

1. [spec.md](#spec-md) — requirements, goals, acceptance criteria
2. [ARCHITECTURE.md](#architectureitcture-md) — technical design, data model, AI pipeline
3. [tasks.md](#tasks-md) — active/completed work, bugs, next steps
4. [DESIGN.md](#design-md) — UI handoff
5. [SECURITY.md](#security-md) — vulnerability reporting + security posture
6. [adr/README.md](#adr-readme-md) — ADR index + template
7. [adr/0001-neon-postgres.md](#adr-0001-neon-postgres-md)
8. [adr/0002-llm-phrase-bank.md](#adr-0002-llm-phrase-bank-md)

---

<a id="spec-md"></a>
# Spec — Krikbuzz Live

Status: **Approved** (validated against India AI Open 2026 Round‑2 brief, 23 Dec 2026). Authoritative detail lives in `plan.md`; this file is the short, testable contract.

## 1. What we are building

A live match centre cricket fans never close — ball-by-ball updates, commentary, predictions, leaderboard, and chat, powered by a forever-running simulated match. There is **no real match data**: a ball simulator (one ball / 3s, forever) drives an always-live `demo` match. The whole system exists to make one virtual match feel like a real live product.

## 2. Goals

- Deliver all mandatory features M1–M7 **working on the live link** (scored).
- Realtime fan-out **< 1s per ball** for 50 concurrent clients.
- Reconnect replay with no missed/duplicated/out-of-order balls.
- AI that is **best-effort and grounded** — never blocks the feed, never invents numbers.
- A clean, documented, security-sane repo that survives judge review.
- Live link remains up **until 31 Jan 2026** (free-tier DB must not expire).

## 3. Acceptance criteria (functional)

### M1 — Auth & roles
- Signup/login `{email, password, name}` → `{token, user}`.
- Roles `fan` and `admin` enforced server-side (`@PreAuthorize`); admin-only `/simulate`.

### M2 — Live feed
- Every delivery stored with increasing `seq`.
- Scoreboard = runs, wickets, overs (**legal balls only**), run rate — correct to the ball.

### M3 — Realtime
- WebSocket fan-out to every fan within 1s.
- Reconnecting client sends last `seq`, receives every missed ball in order before live ones.

### M4 — Predictions
- Pre-over bucket prediction (`0-5 / 6-10 / 11+`); locked at first legal ball.
- One prediction per fan per over; unique `(user_id, match_id, innings, over)`.
- Locked/duplicate → **409**. Scoring: 10 exact / 3 adjacent. Live leaderboard.

### M5 — Fan chat
- Realtime per match; rate limit 5 msgs / 10s.
- AI moderation blocks abuse with **HTTP 422** (not persisted).

### M6 — AI
- (a) One line of commentary per ball, generated from ball data only, **never blocking the live feed**.
- (b) "Ask the match" grounded in stored data — never invents numbers; refuses what data can't answer.

### M7 — Product quality
- Responsive mobile UI; loading, empty, error states; keyboard + screen-reader basics.

## 4. Non-functional acceptance

| Criterion | Acceptance |
|---|---|
| Realtime | 50-client local test < 1s per ball |
| Replay | `(since, S]` in order; idempotent client |
| AI safety | Never blocks feed; rate-limited; γ to `ai_usage_log` |
| Security | No secrets in repo/history; BCrypt; JWT via env; fixed error contract |
| Free tier | Cold-start handled; LLM rate limits handled |

## 5. Good-to-have & bonus
- G1: Redis pub/sub hub abstraction (scale story). G2: AI innings summary.
- Bonus: PWA offline scorecard, voice "Ask", push notifications (only if mandatory is green).

## 6. Out of scope
- Real match data feeds, multi-match management, payments/profiles, production multi-instance.

---

<a id="architectureitcture-md"></a>
# Architecture — Krikbuzz Live

> Concise technical design. The full decision log, assumptions, and cost research live in `plan.md`; this file is the reference diagram + rationale for the walkthrough.

## 1. Stack

- **Backend:** Java 21, Spring Boot 4.2.x, Maven.
- **Data:** PostgreSQL — Docker Compose locally, **Neon** (no-expiry, free) in prod.
- **Security:** Spring Security + JWT (`jjwt`), BCrypt.
- **Realtime:** native WebSockets (`TextWebSocketHandler`) — one hub, `broadcast(ball)` abstraction.
- **Rate/scale hook:** Redis (optional at runtime; in-process now, pub/sub for 2+ instances).
- **LLM:** Groq primary (verified 10 RPM / 100 RPD) → phrase-bank commentary + quota guard + template fallback.
- **Frontend:** React (Vite) + Tailwind, mobile-first, served as a static build from Spring Boot (single artifact).

## 2. System design (4 layers)

```
┌───────────────────────────────┐
│ Web client (mobile-first)      │  scoreboard, feed, predictions,
│ React + WS client + PWA        │  leaderboard, chat, ask
└──────────────┬────────────────┘
               │ REST + WS (/ws?matchId=&since=)
┌──────────────▼────────────────┐
│ Spring Boot server             │
│ ├─ REST controllers            │  auth, matches, balls, preds, chat, ask, simulate
│ ├─ WebSocket Hub               │  broadcast(ball) — in-process now, Redis later
│ │   (sessions, replay, ping/pong, cleanup)
│ ├─ Ball Simulator (single writer, @Scheduled, ~1 ball/3s)
│ ├─ ScorecardService            │  recomputes from balls (no drift)
│ ├─ PredictionService           │  lock + score
│ ├─ ChatService                 │  rate limit + moderation (422)
│ └─ AI Service                  │  async commentary, grounded ask, usage log
└──────────────┬────────────────┘
               │
┌──────────────▼────────────────┐
│ PostgreSQL (source of truth + replay) │  users, matches, balls,
│                                         predictions, messages, ai_usage_log
└───────────────────────────────┘
```

**Pipeline:** Simulator → persist (assign seq) → broadcast via Hub → fans. Reconnect: client sends `since` → Hub replays `(since, S]` → live.

## 3. Data model (summary; exact columns in `plan.md` §5)

- `users(id, email uniq, password_hash, name, role, created_at)`
- `matches(id, status, current_innings, created_at)`
- `balls(id, match_id, seq uniq per match, innings, over, ball_in_over, type, runs_off_bat, extras, total_runs, wicket, wicket_type, batter, bowler, created_at)` — index `(match_id, seq)`.
- `predictions(id, user_id, match_id, innings, over, bucket, created_at)` — unique `(user_id, match_id, innings, over)`.
- `messages(id, user_id, match_id, text, status, created_at)`
- `ai_usage_log(id, endpoint, model, prompt_tokens, completion_tokens, latency_ms, created_at)`

## 4. Ball grammar (pinned)

| Ball type | Counts as ball? | Runs | Wicket? |
|---|---|---|---|
| Dot / Runs 1–6 | ✅ | value | — |
| Wide | ❌ | +1 | no |
| No-ball | ❌ | +1 (+ runs hit) | no |
| Bye / Leg-bye | ✅ | runs | no |
| Wicket (legal) | ✅ | 0 | bowled/caught/LBW/stumped/run-out |

Over = 6 legal balls. Innings = 20 overs or 10 wickets. Auto-next innings in same `demo` match; leaderboard accumulates.

## 5. Reconnect replay algorithm (exact)

1. Client connects with `since = lastSeq`.
2. Server snapshots current max `S`.
3. Server sends all balls with `since < seq <= S` (backlog), in order.
4. Server subscribes; live pushes only for `seq > S`.
5. Client drops any `seq <= lastSeen` (idempotent).

## 6. AI design (within verified free-tier limits)

- **Commentary:** **phrase-bank** — LLM generates a library at startup; balls assembled locally from the bank (~zero calls/ball, still AI-authored). Bounded live flavor calls when quota allows; template fallback; never waits.
- **Ask (grounded pipeline):** classify intent → compute from DB → LLM formats only → verify numbers → log. Refuse what data can't answer.
- **Moderation:** regex blocklist fast-path → 422; LLM classify second stage.
- **Quota guard:** auto-falls back at ~80% usage; everything logged to `ai_usage_log`.

## 7. Key decisions (why)

| Decision | Why |
|---|---|
| Neon Postgres over Render Postgres | Render free Postgres expires after 30 days (live link needed until 31 Jan); Neon has no expiry |
| Phrase-bank commentary over per-ball LLM | Verified free limits (10 RPM/100 RPD) make per-ball calls impossible |
| Single-writer simulator + `seq` spine | Guarantees no gaps/order inversion; replay keys off seq |
| DB unique constraint for predictions | No doubles even under race |
| Recompute scorecard from balls | No drift; correct overs/RR |
| Hub behind `broadcast(ball)` | Honest scale story: Redis pub/sub for 2+ instances |

## 8. Scale / "what breaks at 100k fans"

Order: single-instance hub (socket memory) → DB write throughput → LLM limits. Path: Redis pub/sub fan-out, read replicas, horizontal instances behind a load balancer.

---

<a id="tasks-md"></a>
# Tasks — Krikbuzz Live

> Working tracker: active, completed, bugs, next steps. Source of truth for decisions is `plan.md`; phases in `plan.md` §7 and `agent.md` §5.

**Deadline:** 26 Dec 2026, 23:59 IST. **Live link uptime:** until 31 Jan 2026.
**Current state:** Phase 6/7 boundary — brief approved, **Phase A pending start** (per `plan.md`).

## Active work

- [ ] **Phase A — Foundation & Auth** (latest; next to start)
  - [ ] Fresh Git repo (post-21 Dec, public), `.gitignore`, `.env.example`
  - [ ] Spring Boot skeleton (Java 21, Boot 4.2.x, Maven)
  - [ ] Flyway schema: `users`, `matches`
  - [ ] Auth: signup/login, JWT + roles, BCrypt; `GET /api/health`
  - [ ] Deploy skeleton to Render + Neon; verify auth/health on live link

## Completed

- [x] Discovery & requirements (imm 1–3)
- [x] Solution design + architecture review gate (Phase 5/6)
- [x] Decision log finalized (stack, rules, DB, LLM strategy, hosting) — see `plan.md` §2
- [x] Platform limits verified (Dec 2026): Groq 10 RPM/100 RPD; Neon no-expiry; Render 5 GB bandwidth, 512 MB RAM

## Known bugs / risks

| Item | Status | Owner |
|---|---|---|
| Render cold start (sleeps @15 min, ~1 min wake) | Keep-awake ping every 14 min — **mandatory** | — |
| LLM free-tier rate limits | Phrase-bank + quota guard @80% + template fallback | — |
| Replay race (ball between backlog & subscribe) | Snapshot `S` algorithm + idempotent client | — |
| Secrets in history | `.gitignore`, `.env.example`, review before push | — |
| 50-client test flakiness | Committed load script; warm instance | — |

## Next steps (ordered)

1. Start Phase A → get auth + health green on the live link.
2. Phase B (simulator + scorecard), Phase C (realtime hub + replay).
3. Phase D (predictions + chat), Phase E (AI layer).
4. Phase F (frontend/UX), Phase G (docs, deploy, verify, walkthrough rehearsal).
5. UI polish loop last (per `agent.md` §5).

---

<a id="design-md"></a>
# Design — Krikbuzz Live (UI handoff)

> Bridges UI handoffs with tokens, accessibility targets, and layout guardrails. This is a living baseline; it grows as the frontend (Phase F) and UI polish loop land. Design floor per the `hallmark`/`taste-skill` skills.

## 1. Product surface

One mobile-first screen: **scoreboard** (top), **ball feed**, **predictions**, **leaderboard**, **chat**, **Ask narrowing match**, and **auth**. All states below must exist for every view.

## 2. States (mandatory, M7)

| State | Requirement |
|---|---|
| Loading | skeleton/spinner on fetch; never blank |
| Empty | e.g. no balls yet — clear empty state, not a dead screen |
| Error | friendly message + retry; never raw stack traces |

## 3. Layout & behaviour

- Mobile-first; single column; scoreboard pinned/fixed at top.
- Live feed appends with smooth insert; nothing jars/reflows the scoreboard.
- Predictions locked once the over starts — visual lock state, disabled controls.
- Chat: input + send; rate-limit feedback (disable + countdown).
- Keyboard: all actions reachable via Tab; focus order logical; visible focus ring.
- Screen-reader: semantic landmarks, `aria-live` for ball/commentary updates.

## 4. Token baseline (to grow)

- **Palette:** live/referee feel — deep ink background, high-contrast score text, accent for runs/wickets (exact hex finalized in the UI loop).
- **Type:** strong display numerals for scores; readable body size ≥ 15px; adequate line-height; scale with container.
- **Spacing/radius:** consistent 4px grid; small radius on live chips.
- **Motion:** calm, eased; respect `prefers-reduced-motion`.

## 5. Guardrails

- Never block the live feed with UI work; feed is the product.
- Every good-looking state must also be the *accessible* state — check with keyboard + screen-reader before calling it done.
- Keep WS payloads compact (Render free bandwidth 5 GB/mo) — no redundant fields in the UI contract.

---

<a id="security-md"></a>
# Security — Krikbuzz Live

## 1. Reporting vulnerabilities

- Found a security issue? **Do not** open a public issue. Email the maintainer or open a private issue with:
  - Affected endpoint/area, steps to reproduce (incl. payloads), impact, suggested fix.
- We acknowledge within 3 business days and aim to patch before public disclosure.
- Scope: this repository and the deployed live service.

## 2. Security posture

### Authentication & identity
- Passwords hashed with **BCrypt** (never plaintext, never reversible).
- **JWT** signed with `JWT_SECRET` from env (never committed). Role claims inside the token.

### Authorization
- Roles `fan` / `admin` enforced **server-side** (`@PreAuthorize`). Admin-only `/simulate` is never protected by UI alone.

### Input validation
- Email format, password length, request body size caps (chat/question length).
- Uniform error contract `{"error":"message"}`; 400/401/403/404/409/422.

### Secrets
- `.env.example` committed; real `.env` never committed; `.gitignore` covers `.env`, `target/`, `node_modules/`.
- No secrets in git history — scrub before any push.

### Transport & config
- HTTPS via Render default; CORS restricted to the deployed origin.
- Rate limits on auth/chat; quotas on LLM calls.

### Data
- Only the `demo` match; no PII beyond name/email for auth; chat moderation blocks abuse (422, not persisted).

## 3. Threat notes

- Rate-limit abuse → per-user windows (auth, chat 5/10s).
- LLM prompt abuse → grounding + verification; AI never on critical path.
- Free-tier abuse → quota guard auto-falls back at ~80% usage.

---

<a id="adr-readme-md"></a>
# Architecture Decision Records — Krikbuzz Live

ADRs capture **why** a decision was made so trade-offs stay auditable (a scored rubric in Round 2). The full Decision Log with dates/status lives in `plan.md` §2; these ADRs are the "why" narratives for the load-bearing calls.

## Index

| ADR | Decision | Status |
|---|---|---|
| [0001](adr/0001-neon-postgres.md) | Neon Postgres over Render Postgres | Accepted |
| [0002](adr/0002-llm-phrase-bank.md) | Phrase-bank commentary over per-ball LLM | Accepted |

## Template

Use this shape for new ADRs:

```markdown
# ADR-00XX: <title>

Status: Draft | Proposed | Accepted | Superseded by ADR-00YY
Date: YYYY-MM-DD

## Context
What forces/constraints led here (facts, verified limits, requirements).

## Decision
What we chose, and how it shows up in the code.

## Consequences
Positive: ...   Negative / costs: ...   Risks & mitigations: ...

## Alternatives considered
- X — why rejected.
- Y — why rejected.
```

Rules: one concern per ADR; keep to ~40–60 lines; mark superseded, never delete.

---

<a id="adr-0001-neon-postgres-md"></a>
# ADR-0001: Neon Postgres over Render Postgres

Status: **Accepted**
Date: 2026-12-23

## Context

The Round-2 rules require the live link to stay up **until 31 Jan 2026** (companies open it). Render's free managed Postgres **expires after 30 days** (~22 Jan) — mid-window. The DB is the source of truth and replay backbone, so it cannot go away. Free-tier hosting was a hard constraint.

## Decision

Use **Neon free Postgres** (1 GB/project, 100 CU-hrs/mo, scale-to-zero after 5 min, **no expiry**, direct connection string) for production, with Docker Compose Postgres locally. Deploy on Render free Web Service as before.

## Consequences

- Positive: no expiry — satisfies the 31 Jan uptime requirement; free; direct `DATABASE_URL`.
- Negative / costs: scale-to-zero means ~1–2s cold DB wake (mitigated by the existing 14-min keep-awake ping); 1 GB storage cap (fits ~10 MB/day data).
- Risks: Neon free-tier limits (CU-hours) — fine for low-traffic evaluation window.

## Alternatives considered

- **Render Postgres** — rejected: expires after 30 days, fails the uptime requirement.
- **Supabase** — rejected: 500 MB DB + pause after 1 week inactivity (less, risk).

---

<a id="adr-0002-llm-phrase-bank-md"></a>
# ADR-0002: Phrase-bank commentary over per-ball LLM

Status: **Accepted**
Date: 2026-12-23

## Context

M6 requires one line of commentary per ball, generated from ball data only, never blocking the live feed. Per-ball LLM calls at ~20 balls/min would need ~200 calls/10 min. Verified free-tier limits (Dec 2026): **Groq 10 RPM / 100 RPD**; Gemini Flash 5 RPM / 20 RPD; OpenRouter 20 RPM / 50 RPD. Per-ball live calls are impossible within the budget (and would exhaust the day's quota before the evaluation window ends).

## Decision

Use a **phrase-bank strategy**:

1. At startup, the LLM generates a rich library of commentary lines per ball type (one-time ~30–50 calls).
2. Each ball's commentary is **assembled locally from the bank** — ~zero API calls per ball, still AI-authored, per-ball lines, immune to rate limits.
3. Bounded live "flavor" per-over calls (≤ ~30/day) when quota allows.
4. Template lines ( any gap; a quota guard auto-falls back at ~80% usage.
5. Broadcast never waits on the LLM.

## Consequences

- Positive: per-ball commentary without exceeding free quota; AI never on the critical path; satisfies the "AI judgment / checked use" rubric via `ai_usage_log`.
- Negative / costs: commentary is bank-assembled (not fully unique per ball) — acceptable; a one-time startup cost.
- Risks: startup LLM call failure → fall back to the template bank.

## Alternatives considered

- **Per-ball live LLM calls** — rejected: ~200 calls/10min ≫ 10 RPM / 100 RPD.
- **Per-over batching alone** — rejected: still exceeds 100 RPD when running all day.
