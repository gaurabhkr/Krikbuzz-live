# Project Plan: Krikbuzz Live

---

## Documentation map (starting points)

| File | Purpose |
|---|---|
| `spec.md` | Requirements, goals, acceptance criteria (M1–M7) |
| `plan.md` | **Authoritative store** — decisions, assumptions, costs, timeline. This file. |
| `ARCHITECTURE.md` | Technical design, data model, AI pipeline, scale story |
| `tasks.md` | Active/completed work, bugs, next steps |
| `DESIGN.md` | UI handoff: tokens, accessibility, layout guardrails |
| `SECURITY.md` | Vulnerability reporting + security posture |
| `adr/` | ADRs (why) for load-bearing decisions; full log in §2 below |

---

## 0. Hackathon Context (India AI Open 2026 — AccioJob × OpenAI)

- **Competition:** India AI Open 2026 (AccioJob), Round 2 "Build" — solo, AI-first working solution.
- **Hard deadline:** **26 Dec 2026, 11:59 PM IST** — repo + live link + 3-line summary. Late = not scored.
- **Read:** official rules (acciojob.com/aiopen/rules) — verified 23 Dec 2026.
- **What's scored (Round 2):** ① Problem understanding ② Build quality (works on their tests + the live link) ③ **AI judgment** (where AI helped, where you checked it, where you didn't use it) ④ Explanation (can you walk through your choices).
- **AI walkthrough:** 15–20 min, one attempt, camera+mic on, after submission. Asks: code structure, what broke and how you fixed it, where AI helped.
- **Submission requirements:** fresh repo created after brief unlock (21 Dec), **commit history is read**; live link must remain up **until 31 Jan** (companies open it); 3 lines on what you built.
- **Fair play:** solo only, own code, no copied/shared code.
- **Implications for our plan:**
  - Live link uptime extends past the 30-day Postgres expiry → use **Neon** (no-expiry free Postgres) instead of Render Postgres. *(DB decision now firm.)*
  - "AI judgment" is an explicit scored criterion → our `ai_usage_log` + grounded pipeline + template fallback is a direct answer to "where you checked it, and where you didn't use AI."
  - Commit history matters → meaningful commits, no secrets, everything built in the 21–26 Dec window.
  - Walkthrough = 1 attempt → rehearse the narrative (architecture → replay → grounding → locking → scale → AI judgment).

---

## 0.1 Working Agreement

Full operating protocol lives in **`prompt/analyze.md`** (role, principles, question protocol, workflow phases, `plan.md` maintenance rules, definition of done). Key points:
- **Role:** technical co-founder + architect + shipper — sharp critique, no buzzwords, no blind code.
- **Principles:** understand before solving; labeled assumptions over stalls; 2–3 options with a recommendation; honesty; simplicity; architecture before code; ship and verify.
- **Workflow:** Phase 1 Discovery → 2 Requirements → 3 Solution Design → 4 Deep Dive → 5 MVP Refinement → 6 Architecture Review Gate → 7 Build/Test/Verify. Current state: **Phase 6/7 boundary — brief approved, Phase A pending start.**
- **Doc rules:** only confirmed decisions enter the Decision Log; assumptions stay in Assumptions & Constraints; superseded decisions are marked, never deleted; `plan.md` is the single source of truth.

---

## 1. Overview

- **One-line pitch:** The live match screen cricket fans never close — ball-by-ball updates, commentary, predictions, leaderboard, and chat, powered by a forever-running simulated match.
- **Problem:** When a match is on, millions of fans open the same screen at the same second. The app must deliver score updates in under 1 second to everyone, let fans who lose network catch up without missing a ball, and feel alive with commentary, predictions, and chat.
- **Key reality:** There is **no real match data**. A **ball simulator** (we build it) drives an always-live demo match (`id = demo`), at least one ball every 3 seconds, looping forever. The whole system exists to make one virtual match feel like a real live product.
- **Target users:** Cricket fans on mobile (the evaluator's test harness is the "fan" that must see every ball within 1s).
- **Success metrics (mapped to official Round-2 rubric):**
  - **Problem understanding** — the app solves the stated "live match centre" problem with a real, working product.
  - **Build quality** — all mandatory items (M1–M7) work on the **live link**; 50-client realtime test < 1s per ball; reconnect replay correct; clean, documented code.
  - **AI judgment** — `ai_usage_log` + grounded pipeline + phrase-bank/template fallback show where AI helped, where it was checked, and where it wasn't used.
  - **Explanation** — walkthrough narrative rehearsed (architecture → replay → grounding → locking → scale → AI judgment).
  - Public repo, fresh (post-21 Dec), meaningful commit history, no secrets, live link works in incognito.

### Key Observations & Insights (from discovery discussion)

1. **The app is real-feeling but fully virtual.** No real match data exists — the simulator is the source of truth and a core requirement, not a demo gimmick.
2. **Mandatory features count only if they work on the live link.** Deployment reliability is a first-class deliverable: deploy early (Day 1–2), verify every feature against the deployed URL daily, and neutralize Render cold starts.
3. **The walkthrough is 50% of the grade.** Clean code, README, ARCHITECTURE.md, and a rehearsed 20-minute narrative are as valuable as working features.
4. **The points live in "boring correctness," not flash:** sequencing, replay ordering, prediction locking, scorecard accuracy, and AI grounding make up most of the score.
5. **Free-tier constraints shape the architecture:** Render sleep/cold start, LLM request quotas, and Postgres expiry must be designed around, not assumed away.
6. **LLM quota math (revised Dec 23):** per-ball live LLM commentary is impossible on verified free tiers (Groq 10 RPM/100 RPD). Solution: **phrase-bank commentary** (LLM-generated library at startup, assembled locally per ball, ~zero calls/ball) + quota guard + template fallback. Fits the 5–10 min evaluation window *and* runs all day.
7. **Sequence numbers are the spine of the app.** Replay, ordering, and idempotency all key off the monotonic ball `seq`.
8. **AI is best-effort only** — it must never sit on the critical path of ball delivery.
9. **Grounded AI is a pipeline, not a prompt:** compute from the database → LLM formats only → verify numbers → refuse what data can't answer.
10. **The simulator must be a single writer** to guarantee no seq gaps or order inversion.
11. **"What breaks first at 100,000 fans?"** answer: the single-instance hub (socket count/memory, DB write throughput, then LLM limits) — with Redis pub/sub as the documented scale path.

---

## 2. Final Decisions (Decision Log)

| Date | Decision | Rationale | Alternatives Rejected | Status |
|------|----------|-----------|----------------------|--------|
| 2026-12-21 | Stack: Java 21 + Spring Boot 3, Maven, PostgreSQL, Spring Security + JWT, native WebSockets, Redis (for scaling/rate limits) | User-confirmed Java/Spring Boot; team strength; maturity; matches evaluation targets | Next.js/Node, FastAPI/Python, raw sockets without hub | ✅ Confirmed |
| 2026-12-21 | Cricket rules: **full fidelity** — wides, no-balls, byes, leg-byes, wicket types | "Overs (legal balls only)" implies extras; scorecard is a 12-point line; cheap to model | Legal deliveries only | ✅ Confirmed |
| 2026-12-21 | Hosting: **Render free tier** (Web Service + managed Postgres) + keep-awake ping every 14 min | User chose free tier; cold-start must be neutralized | Railway, VPS, Always-On paid | ⚠️ Superseded 2026-12-23 (→ Neon) |
| 2026-12-21 | LLM: free-tier provider (Gemini/Groq/OpenRouter free) with **template fallback**; rate-limit-aware | Free tier rate limits (~15–30 RPM) cannot sustain ~20 commentary calls/min | Paid LLM | ⚠️ Revised 2026-12-23 |
| 2026-12-21 | Innings: **T20-style, 20 overs** (or 10 wickets); auto-start next innings in same `demo` match; leaderboard accumulates across innings | Contract's predictions payload includes `innings` → multi-innings support required; brief is silent on end behavior | Reset each innings | ✅ Confirmed (assumption) |
| 2026-12-21 | Simulator = **single writer**; fixed 3s cadence; `seq` assigned in the scheduler thread; publish to hub only after DB commit | Prevents gaps/order inversion; replay depends on monotonic seq | Concurrent writers | ✅ Confirmed |
| 2026-12-21 | Prediction locking: over starts at **first legal ball persisted**; unique constraint `(user_id, match_id, innings, over)`; locked/duplicate → **409**; scoring 10 exact / 3 adjacent | Guarantees no doubles even under race; exact semantics for walkthrough | Soft locking only | ✅ Confirmed |
| 2026-12-21 | `/simulate` semantics (admin-only): body `{"force":"wicket"|"six"|null}` injects a ball immediately | Meaningful, testable, demo-useful | No-op endpoint | ✅ Confirmed |
| 2026-12-21 | Error contract: uniform `{"error":"message"}`; 400/401/403/404/409/422; "Ask" refusal = 200 with refusal answer | Test-friendly; consistent | Mixed error shapes | ✅ Confirmed |
| 2026-12-21 | "Ask the match" = **grounded pipeline**: intent classify → compute from DB → LLM formats only → number verification → log | "Never invent numbers" is an 18-point line; verification blocks hallucination | Free-form LLM answers | ✅ Confirmed |
| 2026-12-21 | Chat moderation: two-stage (instant regex blocklist → LLM classify); blocked → **422**, not persisted; rate limit 5/10s per user | Exact 422 required; LLM latency hidden behind fast path | Single-stage LLM only | ✅ Confirmed |
| 2026-12-21 | Reconnect replay algorithm: snapshot `S` → backlog `(since, S]` in order → subscribe; client idempotent by seq | No lost/duplicated/out-of-order balls (20-point line) | Naive subscribe-then-backfill | ✅ Confirmed |
| 2026-12-23 | LLM strategy revised: Groq free reduced to **10 RPM / 100 RPD** (verified Dec 14 2026) → per-ball live LLM commentary impossible; switch to **phrase-bank commentary** (LLM-generated library, assembled locally, ~zero calls/ball) + bounded live flavor calls + template fallback + quota guard | Multiple 2026-12 sources + live `x-ratelimit` header check confirm 10 RPM/100 RPD; per-ball would need ~200 calls/10min > 100 RPD and 20/min > 10 RPM | Per-ball live calls, per-over batching alone (still exceeds 100 RPD if running all day) | ✅ Revised |
| 2026-12-21 | Deploy early (after Phase A); every feature verified against the **live link** as phases complete | Mandatory items count only if they work live | Deploy at the end | ✅ Confirmed |
| 2026-12-23 | Hosting confirmed: **Render free Web Service + Neon free Postgres** (no-expiry; 1 GB/project, 100 CU-hrs, scale-to-zero). Render's own Postgres expires after 30 days (~Jan 22) — before the required live-link uptime **until 31 Jan** — so Neon is the DB. | Hackathon rules: live link must stay up until 31 Jan; Render Postgres (30-day expiry) would die mid-window; Neon is free, no expiry, direct connection string | Render Postgres, Supabase (500 MB pause risk) | ✅ Revised (hackathon-driven) |
| 2026-12-23 | Bandwidth: Render free included bandwidth cut to **5 GB/month** (from 100 GB, April 2026) → WS payloads must stay small (compressed JSON, no redundant fields); 50-client load test is bursty (minutes) so fits easily | Verified Render docs/pricing Dec 2026 | — | ✅ Confirmed |
| 2026-12-21 | Scale story: hub written against a `broadcast(ball)` abstraction; single instance now, Redis pub/sub for 2+ instances (G1) | Honest walkthrough answer for "what breaks at 100k fans" | Premature multi-instance | ✅ Confirmed |

---

## 3. Requirements

### Functional (from problem statement)

- **M1 Auth & roles:** signup/login (`{email, password, name}` → `{token, user}`); roles `fan` and `admin` enforced on the server (admin-only `/simulate`).
- **M2 Live feed:** every delivery stored with an increasing `seq`; scoreboard = runs, wickets, overs (**legal balls only**), run rate — correct to the ball.
- **M3 Realtime:** WebSocket fan-out to every fan within **1s**; reconnecting client sends last `seq` and gets every missed ball, in order, before live ones.
- **M4 Predictions:** before each over, fans predict the runs bucket for the next over (`0-5 / 6-10 / 11+`); **locked when the over starts**; one prediction per fan per over; scored after the over (10 correct bucket, 3 adjacent bucket); live leaderboard.
- **M5 Fan chat:** realtime per match; rate limit **5 messages / 10s**; AI moderation blocks abuse with **HTTP 422**.
- **M6 AI:** (a) one line of commentary per ball, generated from ball data only, **never blocking the live feed**; (b) "Ask the match" answers grounded in stored data — **never invents numbers**, refuses what data can't answer.
- **M7 Product quality:** responsive mobile UI; loading, empty, and error states; keyboard and screen-reader basics.

### Good to Have

- **G1:** Scale the WebSocket hub across 2 instances with Redis pub/sub.
- **G2:** AI innings summary with 3 highlights when an innings ends.

### Bonus

- Push notifications for wickets.
- PWA that works offline for the scorecard.
- Voice "Ask the match".

### Non-Functional

- Realtime fan-out < 1s per ball for 50 concurrent clients.
- Reconnect replay: no missed balls, no duplicates, always ordered.
- AI must never block the live feed (async + template fallback).
- No secrets in repo or history; secure auth (BCrypt, JWT via env).
- Consistent error contract (see Decisions).
- Runs on free tier: cold-start sleep handled, LLM rate limits handled.

### Out of Scope

- Real match data feeds / real-world integration (no feed provider).
- Multi-match management (only the `demo` match exists).
- Payments, billing, profiles beyond basic auth.
- Push notifications (heavy; only if time remains after all mandatory + cheap bonus).
- Production-grade multi-instance deployment (design only, G1 abstraction).

---

## 4. Assumptions & Constraints

- **Assumption:** Innings are T20-style (20 overs), auto-loop, leaderboard accumulates across innings (brief silent; contract implies multiple innings).
- **Assumption:** Seeded accounts `admin@krikbuzz.dev` / `fan@krikbuzz.dev` with documented passwords in README (required test logins).
- **Assumption:** Free-tier LLM with phrase-bank commentary + template fallback is acceptable (Groq verified 10 RPM / 100 RPD).
- **Constraint:** Hackathon window — Round 2 submission due **26 Dec 2026, 11:59 PM IST**; solo build (~2 full days remain as of 23 Dec).
- **Constraint:** Live link must remain up **until 31 Jan 2026** (companies open it) → **Neon Postgres** (no expiry) instead of Render-managed Postgres.
- **Constraint:** Fresh repo created after brief unlock (21 Dec); **commit history is read**; no secrets in history.
- **Constraint:** Render free tier sleeps after 15 min idle → keep-awake ping mandatory (every 14 min, free cron).
- **Constraint:** Render free bandwidth now 5 GB/month → keep WS payloads compact.
- **Constraint:** LLM free-tier rate limits (Groq 10 RPM / 100 RPD; Gemini 5/20; OpenRouter 20/50) — AI service must degrade gracefully.

---

## 5. Solution & Architecture

### Stack

- Java 21, Spring Boot 3.x, Maven
- PostgreSQL (local: Docker Compose; **prod: Neon serverless Postgres** — no expiry, free)
- Spring Security + JWT (`jjwt`), BCrypt
- Native WebSockets (`TextWebSocketHandler`) — matches `ws` contract
- Redis (available hook for rate limits + G1 pub/sub; optional at runtime — Render free Key Value exists but is in-memory/volatile)
- LLM: **Groq primary** (verified 10 RPM/100 RPD) with phrase-bank commentary + quota guard; template fallback
- Frontend: React (Vite) + Tailwind, mobile-first — served as static build from Spring Boot (single deployable artifact)

### System Design (4 layers)

```
┌───────────────────────────────┐
│  Web client (mobile-first)     │  scoreboard, feed, predictions,
│  React + WS client + PWA       │  leaderboard, chat, ask
└──────────────┬────────────────┘
               │ REST + WS (/ws?matchId=&since=)
┌──────────────▼────────────────┐
│  Spring Boot server            │
│  ├─ REST controllers (auth,    │
│  │   matches, balls, preds,    │
│  │   chat, ask, simulate)       │
│  ├─ WebSocket Hub              │  broadcast(ball) abstraction
│  │   (session registry, replay,│  → in-process now, Redis pub/sub later
│  │   ping/pong, cleanup)        │
│  ├─ Ball Simulator (single     │  ~one ball / 3s, forever
│  │   writer, @Scheduled)        │
│  ├─ ScorecardService            │  recomputes from balls (no drift)
│  ├─ PredictionService           │  lock + score
│  ├─ ChatService                 │  rate limit + moderation (422)
│  └─ AI Service                  │  async commentary, grounded ask,
│                                 │  usage log
└──────────────┬────────────────┘
               │
┌──────────────▼────────────────┐
│  PostgreSQL                    │  users, matches, balls, predictions,
│  (source of truth + replay)   │  messages, ai_usage_log
└───────────────────────────────┘
```

**Pipeline:** Simulator → persist (assign seq) → broadcast via Hub → fans. Reconnect: client sends `since` → Hub replays `(since, S]` then live.

### Data Model

**`users`**
- `id` BIGSERIAL PK · `email` VARCHAR UNIQUE NOT NULL · `password_hash` VARCHAR NOT NULL (BCrypt) · `name` VARCHAR · `role` VARCHAR NOT NULL (`fan`/`admin`) · `created_at` TIMESTAMP

**`matches`**
- `id` VARCHAR PK (only `demo` today) · `status` VARCHAR (`live`) · `current_innings` INT · `created_at` TIMESTAMP

**`balls`**
- `id` BIGSERIAL PK · `match_id` VARCHAR NOT NULL · `seq` INT NOT NULL (per match, monotonic) · `innings` INT · `over` INT · `ball_in_over` INT (legal count) · `type` VARCHAR (`LEGAL`,`WIDE`,`NO_BALL`,`BYE`,`LEG_BYE`) · `runs_off_bat` INT · `extras` INT · `total_runs` INT · `wicket` BOOLEAN · `wicket_type` VARCHAR NULL (`bowled`,`caught`,`lbw`,`stumped`,`run_out`) · `batter` VARCHAR · `bowler` VARCHAR · `created_at` TIMESTAMP
- **Index:** `(match_id, seq)` unique — the replay query backbone.

**`predictions`**
- `id` BIGSERIAL PK · `user_id` FK · `match_id` VARCHAR · `innings` INT · `over` INT · `bucket` INT (`0`,`1`,`2`) · `created_at` TIMESTAMP
- **UNIQUE `(user_id, match_id, innings, over)`** — guarantee against doubles.

**`messages`**
- `id` BIGSERIAL PK · `user_id` FK · `match_id` VARCHAR · `text` VARCHAR NOT NULL · `status` VARCHAR (`approved`/`blocked`) · `created_at` TIMESTAMP

**`ai_usage_log`**
- `id` BIGSERIAL PK · `endpoint` VARCHAR (`commentary`/`ask`/`moderation`/`summary`) · `model` VARCHAR · `prompt_tokens` INT · `completion_tokens` INT · `latency_ms` INT · `created_at` TIMESTAMP

### Ball Grammar (full rules — pinned)

| Ball type | Counts as ball? | Runs | Wicket? |
|---|---|---|---|
| Dot | ✅ | 0 | — |
| Run 1/2/3/4/6 | ✅ | that value | — |
| Wide | ❌ | +1 (no extra wide runs) | no |
| No-ball | ❌ | +1 (+ any runs hit) | no |
| Bye / Leg-bye | ✅ | runs (not to batter) | no |
| Wicket (legal only) | ✅ | 0 | bowled/caught/LBW/stumped/run-out |

- Over = 6 legal balls. Innings = 20 overs or 10 wickets. Auto-next innings, same `demo` match, leaderboard accumulates.
- Batter/bowler names from a stable generated pool per innings.

### API Contract (exact — tests use these)

| Endpoint | Contract |
|---|---|
| `GET /api/health` | `{ "status": "ok" }` |
| `POST /api/auth/signup` | `{email, password, name}` → `{ "token": "...", "user": {...} }` |
| `POST /api/auth/login` | `{email, password}` → `{ "token": "...", "user": {...} }`, Bearer auth |
| `GET /api/matches` | match list |
| `GET /api/matches/:id/balls?since=<seq>` | `{ "balls": [...] }` — every ball after `seq` |
| `WS /ws?matchId=<id>&since=<seq>` | each ball = JSON `{"type":"ball","seq":N,...}` — increasing integer `seq` |
| `POST /api/matches/:id/predictions` | `{innings, over, bucket}` (0-5/6-10/11+) |
| `GET /api/matches/:id/leaderboard` | live standings |
| `POST /api/matches/:id/chat` | `{text}` |
| `POST /api/matches/:id/ask` | `{question}` → `{ "answer": "..." }` |
| `POST /api/matches/:id/simulate` | admin only; body `{"force":"wicket"|"six"|null}` |

Error contract: `400` invalid · `401` bad/missing token · `403` wrong role · `404` unknown match · `409` prediction locked/duplicate · `422` chat blocked. Body: `{"error":"message"}`. Ask refusal = `200` + `{"answer":"I can only answer questions about this match's data."}`.

### Reconnect Replay Algorithm (exact)

1. Client connects with `since = lastSeq` (stored in client).
2. Server snapshots current max seq `S`.
3. Server sends all balls with `since < seq <= S` (backlog), in order.
4. Server subscribes socket; live pushes only for `seq > S`.
5. Client tracks seq, drops any `seq <= lastSeen` (idempotent).

### AI Design (updated for verified Dec-2026 LLM limits)

- **Verified free-tier limits (Dec 2026):** Groq free = **10 RPM / 100 RPD / 8,000 TPM / 200,000 TPD** (reduced from 30 RPM / 1,000 RPD — confirmed Dec 14, 2026). Gemini Flash = 5 RPM / 20 RPD. OpenRouter free models = 20 RPM / 50 RPD (1,000 RPD only after buying $10 credits once). → **Per-ball live LLM calls are IMPOSSIBLE on free tiers** (20 balls/min > 10 RPM and 100 RPD).
- **Commentary (async, non-blocking):** **phrase-bank strategy**: at startup, the LLM generates a rich library of commentary lines per ball type (one-time ~30–50 calls). Balls then get commentary **assembled locally from that bank** — zero API calls per ball, still AI-authored, per-ball lines, immune to rate limits. Optionally, a bounded number of live "flavor" per-over LLM calls (≤ ~30/day) when quota allows. Template lines fill any gap. Ball broadcast never waits.
- **Ask the match (grounded):** ① classify intent (score / top scorer / last over / leaderboard / other → refuse) → ② compute answer from DB with real queries → ③ LLM formats only, instruction "use only the numbers provided below" → ④ verification: extract numbers from reply, diff vs source; mismatch → templated answer → ⑤ log to `ai_usage_log`. Budget: max ~40 calls/day.
- **Moderation:** Stage 1 regex/keyword blocklist → 422 immediately; Stage 2 LLM classification → blocked → 422, not persisted. Budget: max ~20 calls/day.
- All AI calls logged to `ai_usage_log` (required by brief). Total AI budget ≈ 100 calls/day, tracked via a quota guard that auto-falls back at 80% usage.

### Security & Privacy

- BCrypt password hashing; JWT via env secret (`JWT_SECRET`), role claims.
- Server-side role enforcement (`@PreAuthorize`) on admin endpoints — never UI-only.
- Input validation: email format, password length, body size limits (chat/question length caps).
- `.env.example` committed; real `.env` never committed; `.gitignore` covers `.env`, `target/`, `node_modules/`.
- CORS configured for the deployed origin; HTTPS via Render default.

---

## 6. MVP Scope

All **M1–M7** are MVP (they carry the full 100 points). Prioritization:
1. Mandatory M1–M7 (100 pts) — **must all work live.**
2. G1 Redis abstraction (design-in, cheap, walkthrough value).
3. Bonus: PWA offline scorecard (cheap, visible). Voice ask via Web Speech API (cheap). Push notifications (only if time remains).
4. G2 innings summary (nice, moderate cost — after mandatory is green).

---

## 7. Costs & Timeline

### Costs (free tier — verified Dec 2026)
- Render Web Service: free (750 hrs/mo; **512 MB RAM, 0.1 vCPU**; sleeps after 15 min idle, ~1 min to wake → keep-awake ping every 14 min). Included **bandwidth now 5 GB/month** (cut from 100 GB Apr 2026).
- **Postgres: Neon free** (1 GB/project, 100 CU-hrs/mo, scale-to-zero after 5 min, **no expiry**, direct connection string). Render's own free Postgres (1 GB, expires 30 days) rejected — live link must stay up until 31 Jan.
- LLM (verified Dec 2026): **Groq free = 10 RPM / 100 RPD / 8,000 TPM / 200,000 TPD** · Gemini Flash = 5 RPM / 20 RPD · OpenRouter free = 20 RPM / 50 RPD (1,000/day only after one-time $10 credit purchase). → phrase-bank commentary (near-zero calls/ball) + quota guard.
- Keep-awake: free cron (UptimeRobot or Render cron).

### Timeline (phases — compresses into the hackathon window)

**Hard deadline: 26 Dec 2026, 11:59 PM IST** (Round 2 submission). Today is 23 Dec — the build phase is a **~3-day sprint (≤2 full build days)**. Phases are deliverable-based and run in order; frontend overlaps with D–F. Priority rule: **mandatory M1–M7 work live before anything else**; any phase that risks the deadline gets the minimal viable version.

| Phase | Focus | Deliverables | Exit criteria |
|---|---|---|---|
| **A. Foundation & Auth** | Repo (fresh, post-21 Dec), Spring Boot skeleton, schema via Flyway, Auth (JWT + roles), health endpoint, **deploy skeleton to Render** | Repo + `.gitignore` + `.env.example`; `users`/`matches` tables; signup/login; `/api/health` | Contract tests pass for auth + health **on the live link** |
| **B. Live Engine** | Simulator (full rules, 3s cadence, seq single-writer), ScorecardService, REST: matches + balls?since | `balls` table; simulator producing valid sequenced balls; scorecard correct | Unit tests on scorecard (extras/overs/RR); live-link check |
| **C. Realtime Hub** | WebSocket hub: connect, broadcast, ping/pong, cleanup; reconnect replay; 50-client script | `/ws` endpoint; replay algorithm; load script committed | 50-client local test <1s; replay order verified; live-link check |
| **D. Predictions & Chat** | Predictions (lock, unique constraint, scoring, leaderboard); chat (rate limit 5/10s, two-stage moderation → 422) | `predictions`/`messages` tables + endpoints | Edge-case tests (boundary lock, doubles → 409, abuse → 422); live-link check |
| **E. AI Layer** | Phrase-bank commentary (LLM-generated library, local assembly) + quota guard; grounded "Ask the match" + number verification; `ai_usage_log` | Commentary/ask endpoints; usage log populated | Fallback works when quota exhausted; ask refuses untruthful answers; live-link check |
| **F. Frontend & UX** | Mobile-first single-page UI: scoreboard, ball feed, predictions, leaderboard, chat, ask, auth; loading/empty/error states; keyboard + screen-reader basics | UI wired to REST + WS | Manual mobile demo passes; states visible; live-link check |
| **G. Docs, Wrap & Verify** | README.md (setup, `.env.example`, test logins, feature status, AI usage log); ARCHITECTURE.md; 3-line summary; full contract suite vs live URL from incognito; walkthrough rehearsal | Final docs; deployment with keep-awake ping | All mandatory green on live link; no secrets in git history; **submitted by 26 Dec 23:59 IST** |

---

## 8. Risks & Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Render cold start (free tier sleeps) | Live-link tests fail on timeout | Keep-awake ping every 14 min; verify immediately after wake |
| LLM free-tier rate limits (verified: Groq 10 RPM/100 RPD, Gemini 5/20, OR 20/50) | Commentary/ask/moderation fail | Phrase-bank commentary (near-zero calls/ball) + quota guard @80% + template fallback; never blocks feed |
| Replay race (ball between backlog & subscribe) | Lost/duplicated balls | Snapshot S algorithm + idempotent client |
| Scorecard drift with extras | Wrong overs/RR (12 pts) | Single ScorecardService recomputes from balls; heavy unit tests |
| Prediction boundary races / doubles | 15-pt line | DB unique constraint + over-start check on insert |
| AI hallucination | 18-pt line | Grounded pipeline + number verification + refusal |
| Secrets in repo history | Disqualification | `.gitignore`, `.env.example`, never commit env; review history pre-push |
| Scope creep on bonus | Mandatory slip | Mandatory first; timebox bonus |
| 50-client test flakiness | 20-pt line | Committed load script; run vs local + deployed; warm instance |

---

## 9. Platform Limits Research (verified Dec 2026)

### 9.1 Verified limits found for our chosen stack

| Constraint | Planned assumption | Verified reality (Dec 2026) | Impact |
|---|---|---|---|
| Groq free LLM | 30 RPM / 1,000 RPD | **10 RPM / 100 RPD** (cut Dec 14 2026; confirmed via live `x-ratelimit` header + multiple sources) | Per-ball live LLM commentary impossible → **phrase-bank strategy** (see §5 AI Design) |
| Gemini free | ~15 RPM | **5 RPM / 20 RPD** (Flash) | Worse than Groq; not viable for commentary |
| OpenRouter free models | ~20-50 RPM | **20 RPM / 50 RPD** (1,000/day only after $10 one-time credit) | Not viable without a $10 purchase |
| Render bandwidth | 100 GB/mo | **5 GB/mo** (cut Apr 2026) | Keep WS payloads small; 50-client test is bursty so fits |
| Render free Postgres | 1 GB, expires 30 days | Confirmed: 1 GB, expires 30 days (+14-day grace), no backups, no pooling; 100 connections | Acceptable for eval window; **Neon/Supabase** are no-expiry alternatives |
| Render cold start | ~10-60 s | Sleeps after 15 min idle; wake **~12-60 s** (measured 12-22 s in Dec 2026 probe) | Keep-awake ping every 14 min still required |
| Render free service RAM | 512 MB | Confirmed 512 MB, 0.1 vCPU | JVM must be tuned (`-Xmx` ~256-384m), single instance |
| Supabase free | n/a | 500 MB DB, pauses after 1 week inactivity, 200 concurrent realtime connections | Fine as DB alternative; 500 MB fits our data (~10 MB/day) |
| Neon free | n/a | 1 GB/project, 100 CU-hrs/mo, scale-to-zero after 5 min, **no expiry** | Best no-expiry Postgres alternative |
| Koyeb free | n/a | 512 MB / 0.1 vCPU / 2 GB SSD, but **Dec 2026 reports show new accounts cannot deploy** (platform joining Mistral) | ⚠️ Not usable — skip |
| Fly.io free | n/a | $5/mo free usage with card ($1 one-time without); cheapest always-on machine ~$2.19/mo; machines stop after 5 min without card | Good fallback host; needs card; budget fits ~2 small machines |
| Oracle Cloud Always Free | n/a | 2 Arm OCPUs + 12 GB RAM total (reduced from 4/24), 200 GB storage, always-on, no sleep | Most powerful but hardest setup (VCN/security lists); risky signup; last resort |

### 9.2 Alternative platforms comparison

| Criterion | A: Render (current) | B: Fly.io + Neon | C: Oracle Always Free |
|---|---|---|---|
| Cost | $0 | ~$0 (within $5/mo credit) | $0 (needs card + signup risk) |
| Cold start / sleep | ⚠️ Sleeps @15 min, ~1 min wake | ✅ Machines run continuously (within credits) | ✅ Always on |
| Postgres | ⚠️ Expires 30 days | ✅ Neon: no expiry, 1 GB | ✅ Self-hosted on VM |
| Setup effort | ✅ Low (Git push) | Medium (flyctl, Dockerfile) | High (VCN, security lists, OS) |
| Spring Boot fit | ✅ Docker/native build | ✅ Docker | ✅ Docker (ARM64 ok) |
| Risk (Dec 2026) | Low | Low | Medium (account reclaims, complexity) |
| Recommendation | **Primary** | Strong fallback | Only if time permits; not for 2-day build |

**Recommendation:** stay on Render free Web Service (simplest, verified) + **Neon Postgres (chosen — no expiry, required for live link until 31 Jan)**. Keep-awake ping every 14 min, JVM memory tuned, compact WS payloads. LLM on Groq with phrase-bank commentary + quota guard.

---

## 10. Open Questions

**Confirmed by user (Dec 21):** bonus order (1) = allowed → PWA → voice → push; (2) T20 innings = allowed. Seeded accounts (3) assumed OK unless overridden.

1. ~~Bonus priority order~~ → Confirmed: PWA offline → voice ask → push notifications. In a 2-day sprint all are likely cut unless mandatory is green.
2. ~~Innings length T20 (20 overs)~~ → Confirmed (assumption).
3. ~~Seeded accounts~~ → Assumed OK: `admin@krikbuzz.dev` / `fan@krikbuzz.dev`.
4. ~~LLM provider~~ → Resolved: Groq primary (verified 10 RPM/100 RPD) + phrase-bank commentary + quota guard.
5. ~~DB choice~~ → Resolved: Neon Postgres (no expiry; live link must stay up until 31 Jan).
6. **Hackathon logistics (need from user):** GitHub repo URL (fresh, post-21 Dec), Groq API key, Render account, Neon account/database URL — who creates these, and when?

---

## 11. Roadmap & Next Steps

1. Answer the open questions above (or accept defaults).
2. Create Git repo (public), `.gitignore`, `.env.example`, initial Spring Boot skeleton.
3. Execute the phases (Section 7), with live-link verification at each phase exit.
4. Write README.md (setup, .env.example, test logins, feature status, AI usage log) and ARCHITECTURE.md (diagram, data model, trade-offs) — in Phase G.
5. Rehearse the 20-minute walkthrough narrative (architecture → replay → grounding → locking → scale → trade-offs).
6. Final: full contract suite against live URL from incognito; verify no secrets in history.
