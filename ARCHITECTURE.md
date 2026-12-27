# Architecture — Krikbuzz Live

> Concise technical design. The full decision log, assumptions, and cost research live in `plan.md`; this file is the reference diagram + rationale for the walkthrough. Updated 2026-12-27 to match the shipped code.

## 1. Stack

- **Backend:** Java 21, Spring Boot 4.2.x, Maven. One deployable jar that serves both the REST/WS API and the static frontend.
- **Data:** PostgreSQL on **Neon** (no-expiry free tier) in prod; **H2 in-memory** (PostgreSQL compatibility mode) by default for zero-setup local dev. Flyway migrations (`V1`–`V5`) run at startup. Switched by env only: `DB_URL` / `DB_USER` / `DB_PASSWORD`.
- **Security:** Spring Security + JWT (`jjwt`), BCrypt. Roles `FAN` / `ADMIN` enforced server-side.
- **Realtime:** native WebSockets (`TextWebSocketHandler`) — one hub, `broadcast(ball)` abstraction; replay cap `app.replay.max-balls` (`REPLAY_MAX_BALLS`, default 300).
- **Rate/scale hook:** in-process today (chat rate limit, prediction locks, hub); Redis pub/sub is the documented path for 2+ instances.
- **LLM (optional):** OpenAI-compatible client (`LlmClient`, e.g. Groq via `GROQ_API_KEY`). Commentary and Ask are fully functional without a key; deterministic templates are the always-on path.
- **Frontend:** vanilla JS SPA (`index.html`, `styles.css`, `app.js`, `motion.js` + GSAP via CDN) — no build toolchain, no PWA/service worker; served as static files by Spring Boot from the same jar.
- **Deploy:** Docker (`Dockerfile`) on Render Web Service; a push to `main` auto-deploys (~4 min).

## 2. System design (4 layers)

```
┌───────────────────────────────┐
│ Web client (mobile-first)     │  scoreboard + striker/bowler strip, teams,
│ vanilla JS SPA + WS client    │  charts, feed, full scorecard, predictions,
│                               │  leaderboard, chat, ask
└──────────────┬────────────────┘
               │ REST + WS (/ws?matchId=&since=)
┌──────────────▼────────────────┐
│ Spring Boot server            │
│ ├─ REST controllers           │  auth, matches, balls, preds, chat, ask, simulate
│ ├─ WebSocket Hub              │  broadcast(ball) — in-process now, Redis later
│ │   (sessions, replay, catch-up, cleanup)
│ ├─ Ball Simulator (single writer, @Scheduled, 1 ball / 3s)
│ ├─ ScorecardService           │  recomputes from balls: scoreboard, batting/bowling
│ │                             │  card, FOW, overs, current players, milestones
│ ├─ Teams / InningsState       │  static squads; strike-rotation inference for sim
│ ├─ PredictionService          │  lock (current innings only) + score + names
│ ├─ ChatService                │  rate limit + moderation (422)
│ └─ AI Service                 │  phrase-bank commentary, grounded ask, usage log
└──────────────┬────────────────┘
               │
┌──────────────▼────────────────┐
│ PostgreSQL (source of truth + replay) │  users, matches, balls,
│                                         predictions, messages, ai_usage_log
└───────────────────────────────┘
```

**Pipeline:** Simulator → persist (assign per-match `seq`) → broadcast via Hub → fans. Reconnect: client sends `since` → Hub replays `(since, S]` (capped to the latest 300 balls) → live.

## 3. Data model (summary; exact columns in `plan.md` §5)

- `users(id, email uniq, password_hash, name, role, created_at)`
- `matches(id, status, current_innings, created_at)`
- `balls(id, match_id, seq uniq per match, innings, over, ball_in_over, type, runs_off_bat, extras, total_runs, wicket, wicket_type, batter, bowler, milestone, created_at)` — index `(match_id, seq)`.
  - `seq` is monotonic per match **across innings** (1, 2, 3, …) — it is the replay cursor and is never reset. `id` is the DB key. Cricket numbering (`innings`, `over`, `ball_in_over`) resets each innings.
  - `batter` is the striker at the time of the ball, `bowler` the bowler of that over; `milestone` (nullable, V5) carries a fifty / century / 3-wicket / 5-wicket alert raised by that ball. Squads and roles live in `Teams` (India bats, Australia bowls a 7-man attack); `InningsState` reconstructs striker/non-striker/next batter by replaying the innings, so no extra columns are needed.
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

- **Overs notation:** stored `over`/`over_number` and the scoreboard's `overNumber`/`ballInOver` are 1-based and point at the *next* ball; every display label uses cricket notation `(overNumber - 1) + "." + (ballInOver - 1)` — 6 legal balls → `1.0`, 8 → `1.2` (the same formula as the per-bowler `overs` field). The UI's prediction picker treats the current over as locked once `ballInOver > 1` (first legal ball bowled) and only offers open overs.
- **Predictions:** accepted only for the current, unfinished innings; lock at the over's first legal ball; an over scores once it has 6 legal balls **or** the innings has ended (all out mid-over still scores that over). Leaderboard rows are `{userId, userName, points}` (name resolved from `users`, `User #id` fallback).

## 5. Reconnect replay algorithm (exact)

1. Client connects to `/ws?matchId=demo&since=lastSeq`.
2. Server snapshots current max `S`.
3. Backlog = balls with `since < seq <= S`, oldest first, **capped to the most recent `app.replay.max-balls`** (default 300, env `REPLAY_MAX_BALLS`): `effectiveSince = max(since, S - cap)`. A first-time visitor (`since=0`) therefore gets the latest 300 balls, not the whole history. `GET /api/matches/demo/balls?since=` applies the same cap.
4. Server subscribes the socket, sets `lastSeq = S`; live pushes go only to `seq > S`.
5. Catch-up loop closes the snapshot→subscribe gap: any ball with `seq > S` not yet sent is sent under the same lock as live broadcasts (`sendIfNewer` dedupes). No gaps, no duplicates.
6. Client drops any `seq <= lastSeen` (idempotent) and caps the rendered feed at 50 rows.

## 6. AI design (best-effort, grounded, never blocks the feed)

- **Commentary (LLM phrase bank, ADR-0002):** at startup a background thread asks the LLM for lines per ball archetype — one call each for 11 archetypes, spaced `AI_COMMENTARY_SPACING_MS` (default 6.5s) → ~11 calls, ~70s, under the 10 RPM free tier. `parseLines` keeps only placeholder-bearing, digit-free lines (≤6 per archetype). Each ball's line is then picked and filled **locally** from that bank with the real batter/bowler/runs → **zero LLM calls during play, broadcast never waits**. Missing key, quota failure, or unusable output → deterministic template lines for that archetype (always-on fallback).
- **Ask (grounded pipeline):** classify intent → compute facts from DB → if an LLM key is configured, the LLM only formats those facts (number check against facts; mismatch → template) → template fallback. Unanswerable questions get a scripted refusal (200) rather than an invented number. Intents: scoreboard, last-over runs, last-over run rate, player runs (`player_runs`), player bowling figures (`player_wickets`), top scorer, top wicket-taker, prediction leaderboard — player intents resolve squads via `Teams.mentionedIn` and read `ScorecardService.fullScorecard`.
- **Moderation:** regex blocklist fast-path → HTTP 422, blocked messages are not persisted. LLM second-stage classification is not wired yet (stage 1 only).
- **Usage / failure handling:** every LLM attempt (commentary bank, Ask) is logged to `ai_usage_log` (endpoint, model, prompt/completion tokens, latency); failed attempts log zero tokens. `LlmClient` returns `null` on error/quota/network so callers fall back to templates. There is no explicit %-of-quota guard yet.

## 7. Key decisions (why)

| Decision | Why |
|---|---|
| Neon Postgres over Render Postgres | Render free Postgres expires after 30 days (live link needed until 31 Jan); Neon has no expiry |
| Vanilla JS SPA over a React/Vite build | No toolchain, single jar, faster iteration before submission; React is a post-hackathon option (`decision.md` P1) |
| H2 (PostgreSQL mode) default + Neon via env | Zero-setup local dev/tests; prod uses the same Flyway migrations and JPA code unchanged |
| Phrase-bank commentary over per-ball LLM | Verified free limits (10 RPM/100 RPD) make per-ball calls impossible; a key-less deployment still works |
| Single-writer simulator + `seq` spine | Guarantees no gaps/order inversion; replay keys off seq; monotonic across innings so `since=` never goes backwards |
| Replay cap (`REPLAY_MAX_BALLS`, default 300) | Bounded replay payload + memory for a match that runs forever; old balls stay in DB for scorecard/Ask |
| DB unique constraint for predictions | No doubles even under race |
| Recompute scorecard from balls | No drift; correct overs/RR; batting card, bowling figures, FOW, per-over summary and current players all derive from the same rows |
| Infer strike rotation from ball rows (`InningsState`) | Realistic per-player stats without a new `nonStriker` column; one replay = one pass over the innings |
| Milestone persisted on the ball (`balls.milestone`, V5) | Feed replay/reconnect re-renders the alert at the right place with no recompute; nullable, no backfill |
| Hub behind `broadcast(ball)` | Honest scale story: Redis pub/sub for 2+ instances |

## 8. Scale / "what breaks at 100k fans"

Order: single-instance hub (socket memory) → DB write throughput → LLM limits. Path: Redis pub/sub fan-out, read replicas, horizontal instances behind a load balancer.

## 9. Deployment & configuration

- **Render Web Service** built from the repo `Dockerfile`; health check `/api/health`; push to `main` auto-deploys.
- **Env vars:** `DB_URL`, `DB_USER`, `DB_PASSWORD` (Neon), `JWT_SECRET` (≥ 32 bytes, prod-only), optional `REPLAY_MAX_BALLS` (default 300), optional `GROQ_API_KEY` (AI; absent → templates), optional `AI_MODEL` (default `openai/gpt-oss-20b`), `AI_REASONING_EFFORT` (default `low`), `AI_MAX_TOKENS` (default `500`), `AI_COMMENTARY_BANK` (default `true`) and `AI_COMMENTARY_SPACING_MS` (default `6500`).
- Simulator runs in-process (`@Scheduled`, 3s); with multiple instances it would need leader election / Redis — single instance by design.
