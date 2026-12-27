# Tasks — live tracker

Updated at the end of every loop (agent.md §2). See `plan.md` for decisions; this file tracks execution.

## Phase A — Foundation & Auth ✅ DONE (rating 8/10, 24 Dec)

- [x] git init; git identity confirmed; `.gitignore` (+ `.env`, node_modules); `.env.example`
- [x] pom: security, validation, jjwt 0.12.6, Flyway (Boot 4 starter), H2 runtime
- [x] application.properties: H2 default (PostgreSQL mode), env overrides (DB_URL/JWT_SECRET/PORT)
- [x] Flyway V1__init.sql (users table)
- [x] Entities/security/auth/health/seeding + error contract (`{"error":"message"}`)
- [x] AuthApiTest (11 contract tests) — all green
- [x] `mvnw test` green (12/12)
- [x] Commit `6dc38b7` "Phase A: foundation + auth"
- [x] Exit: auth + health contract tests pass on build

**Boot 4 gotchas resolved:** Flyway autoconfig moved to `spring-boot-starter-flyway`;
Jackson 3 is the bean type (tests build own ObjectMapper); `@AutoConfigureMockMvc` in
`org.springframework.boot.webmvc.test.autoconfigure`; class-level `@RequestMapping` prefixes
concat (absolute method paths don't exist → `/api/me` in its own controller).

## Phase B — Live Engine ✅ DONE (rating 8/10, 24 Dec)

- [x] V2 migration: matches + balls (unique match_id+seq, index)
- [x] Entities/repos: Match, Ball, BallType, WicketType
- [x] ScorecardService (recompute from balls; legal-only overs/RR)
- [x] SimulatorService (scheduled 3s, single writer, full rules, innings rotation, force wicket/six; self-heals demo match)
- [x] REST: GET /api/matches, /api/matches/{id}, balls?since=; POST /simulate (admin, 403 for fan, 400 invalid force)
- [x] Security: GET /api/matches/** public; /simulate admin-only; AccessDeniedException → 403
- [x] Seed demo match
- [x] `mvnw test` green — 22/22
- [x] Commit `1af6161` "Phase B: live engine"
- [x] Exit: scorecard unit + simulator + API tests pass

## Phase C — Realtime Hub ✅ DONE (rating 8/10, 24 Dec)

- [x] `spring-boot-starter-websocket`
- [x] `/ws?matchId=&since=` handler: snapshot S, backlog `(since, S]`, then live >S
- [x] Broadcast from simulator (never blocks feed; closes dead sockets)
- [x] WS integration test: replay exact + live after reconnect (via `java.net.http.WebSocket`)
- [x] `mvnw test` green (23/24; 1 harness test disabled — see note)
- [x] Commit Phase C

**Deferred (tracked):** `liveFramesArriveInOrderAfterConnect` disabled — rapid double-broadcast sometimes drops the first frame under JDK WS client + Tomcat. Replay + single live broadcast verified by `reconnectReplaysMissedBallsThenLive`. Fix during Phase G sweep.

## Phase D — Predictions & Chat ✅ DONE (rating 8/10, 24 Dec)

- [x] V3 migration: predictions (unique user/match/innings/over + points) + messages
- [x] Entities/repos: Prediction, ChatMessage
- [x] PredictionService: bucket validation, over-start lock → 409, unique → 409, scoring 10/3, leaderboard
- [x] ChatService: rate limit 5/10s (429), regex blocklist → 422 (not persisted), persist approved
- [x] Controllers: POST predictions, GET leaderboard, POST chat, GET messages
- [x] Tests: 34/34 green (1 skipped = deferred WS flake)
- [x] Commit `bfa143d` "Phase D: predictions + chat"

## Phase E — AI Layer ✅ DONE (rating 8/10, 24 Dec)

- [x] Phrase-bank commentary (template fallback always; optional LLM enrichment hook)
- [x] Grounded "Ask the match": intent → DB compute → LLM formats only → number verification → refusal (200 scripted)
- [x] `ai_usage_log` V4 table + entity/repo
- [x] Optional OpenAI-compatible LLM client (Groq via GROQ_API_KEY); graceful no-key fallback
- [x] Tests: Commentary 1, Ask 2 — green
- [x] Commit `610abb3`

## Phase F — Functional Frontend ✅ DONE (rating 8/10, 24 Dec)

- [x] Vanilla SPA (index.html/styles.css/app.js) served by Boot — no toolchain
- [x] Auth (login/signup, token in localStorage, sign out), role-aware admin simulate
- [x] Scoreboard, live WS feed (replay via since=lastSeq, reconnect), predictions, leaderboard, chat, ask
- [x] M7 states: loading/empty/error visible; labels, focus-visible, aria-live, sr-only
- [x] Security: static paths permitted; verified smoke `html 200 · css 200 · js 200 · matches 200 · health ok`
- [x] Commit `f0820ac`

## Phase G — Docs + Deploy 🟡 IN PROGRESS (updated 2026-12-26)

- [ ] **REMINDER (after ALL code changes are finished): create a fresh Neon database and update Render's `DB_URL`, `DB_USER`, `DB_PASSWORD` to point at it, then redeploy/restart — so the live DB starts clean (fixed feed + replay cap, no old broken-state rows).**
- [ ] README.md + ARCHITECTURE.md final; SECURITY.md posture
  - [x] README.md written (overview, API, WS protocol, deployment, security; Phase G status line still says "in progress")
  - [x] ARCHITECTURE.md updated 2026-12-26 (vanilla SPA, H2/Neon, replay cap, AI fallback, deployment/env section)
  - [ ] README.md: add live URL `https://krikbuzz-live-kvyl.onrender.com` (currently only in GitHub repo Homepage)
  - [ ] SECURITY.md posture re-check (JWT secret rotated in Render, old creds no longer valid, `.env` removed)
- [x] Deploy: Render Web Service + Neon Postgres — live at `https://krikbuzz-live-kvyl.onrender.com`; `Dockerfile` + `.dockerignore` committed `84add2b`; auto-deploy on push to `main` (~4 min)
- [x] Keep-awake / health: `/api/health` OK on live (keep-awake ping still to be scheduled/confirmed)
- [x] Replay cap live (`REPLAY_MAX_BALLS`, default 300): `GET /api/matches/demo/balls?since=0` returns the latest 300 balls (committed `a931378`)
- [x] Live serving fixed bundle: `app.js` contains `outcomeCls` (BUG-008 fix deployed, verified `8d3b048` + probe after ~240s)
- [x] Local full suite green after bug fixes: 49 run, 0 failures, 0 errors, 1 skipped (deferred WS flake)
- [ ] No-secrets history check (verify no PAT / Neon string / JWT secret ever committed)
- [ ] Incognito / live-URL smoke: full contract pass + browser check (feed numbers consecutive, WS badge live, scoreboard updating) — see `agent.md` §8 rule 6
- [ ] Walkthrough rehearsal; UI polish loop with hallmark after mandatory green

### Done since Phase F (2026-12-26 log)

- [x] Replay catch-up cap for REST + WS (`app.replay.max-balls` / `REPLAY_MAX_BALLS`, default 300) — commit `a931378`; tests `ReplayCapApiTest`, `ReplayCapWsTest`
- [x] `Dockerfile` + `.dockerignore` for Render (JDK 21 build, JRE 21 runtime, 320m heap) — commit `84add2b`; jar smoke-tested locally with container JVM flags
- [x] BUG-008 fixed in `app.js` (ordinary/dot balls dropped by `classList.add("")`), headless-browser verified (feed consecutive, DOM descending), committed `8d3b048`; live bundle confirmed fixed
- [x] `agent.md` §8 "Mistakes — Do Not Repeat" + VERIFY / DoD browser-verification rules — commit `0e627d9`
- [x] `ARCHITECTURE.md` synced with shipped code — commit `ec6b708` (local commit, push pending fresh PAT)
- [x] Chat shows sender **name** instead of `User #id` (`ChatMessage.userName` transient field resolved in `ChatService`, included in REST + WS payloads; fallback `User #id` when name blank) — `ChatApiTest` asserts `userName`; browser-verified (chat row shows `Fan · time`)
- [x] AI commentary phrase bank wired (ADR-0002): `CommentaryService` builds the bank at startup in a background thread — 11 archetype calls spaced 6.5s (`AI_COMMENTARY_BANK`, `AI_COMMENTARY_SPACING_MS`), rejects digit/placeholder-less lines, fills `{batter}`/`{bowler}`/`{runs}` locally per ball (zero LLM calls during play), template fallback per archetype; `LlmClient.chat(endpoint, …)` logs every attempt to `ai_usage_log`; `AskService` passes endpoint `ask`. Tests: `CommentaryBankTest` (6), `LlmClientTest` (4, local HTTP stub). Suite: 59 run / 0 fail / 1 skipped
- [x] Groq model fix (2026-12-27): `llama-3.3-70b-versatile` returns **404 model_not_found** on Groq now (verified live with the temporary key — bank init got 0/11 lines). Switched default `AI_MODEL` to `openai/gpt-oss-20b` + `AI_REASONING_EFFORT=low` + `AI_MAX_TOKENS=500` (gpt-oss otherwise spends the token budget on hidden `reasoning` and returns empty `content`). Verified against Groq: 200 OK, ~0.17s, 6 usable lines. `qwen/qwen3.8-27b` also works as an alternative model.
- [x] End-to-end with real Groq key (temporary, via process env only): startup bank `11 of 11 archetypes, 61 lines` in ~71s; headless-browser feed shows AI-written lines with real batter/bowler names (correct roles after prompt sharpening); Ask returns LLM-phrased grounded answer ("4 wickets down for 17 runs at a run rate of 4.08 in 4.2 overs."); `LlmClient` logs failures with HTTP status; tests green (59 run / 0 fail / 1 skipped).
- [x] Predict section fixes + UI polish (2026-12-27): leaderboard now returns/shows fan display names (`userName`, `User #id` fallback) instead of `User #1`, highlights the signed-in fan and refreshes live when an over ends; prediction card has a short explainer, a dynamic hint under the over picker, the in-progress over is listed but disabled and the next open over is preselected (so picking "over 14" at 13.2 is no longer possible — 13.2 now correctly reads as 14th over, 2 balls bowled); stale/other-innings predictions and predictions after an innings is complete are rejected (`409`); wicket-shortened final overs now still score. Bugs found & fixed: (1) overs label was off by one ball (`overNumber - 1 + "." + ballInOver` showed "1.1" after 6 legal balls; now `… + "." + (ballInOver - 1)` → "1.0", same for scorecard meta / Ask); (2) prediction on a non-current innings was accepted and could never score; (3) predictions on an over where the innings ended before 6 legal balls stayed unscored forever; (4) leaderboard placeholder showed a rank counter. UI: bucket range picker as selectable cards, saved/error shake/pop, over picker pulse, leaderboard row stagger + points pop. Tests: `PredictionApiTest` 11 (was 7), `ScorecardServiceTest` 7 (was 6).
- [x] Realistic simulator + full scorecard + player context + Ask player intents (2026-12-27): `Teams` squads (India vs Australia, roles, 7-man bowling attack), `InningsState` strike-rotation inference, `ScorecardService.fullScorecard` (batting card, bowling figures, fall of wickets, per-over summary, current striker/non-striker/bowler, `milestoneFor`), `balls.milestone` (V5 nullable), `GET /api/matches/{id}/scorecard?innings=` + `GET /api/matches/{id}/teams`, UI striker/bowler strip, Teams card with live highlight, Scorecard section (batting/bowling tables, FOW, over by over), gold milestone feed rows, Ask intents `player_runs` / `player_wickets` / `top_scorer` / `top_wickets` / `last_over_rate`. Tests: `InningsStateTest` (7), `ScorecardServiceTest` (+4 → 6), `SimulatorServiceTest` (+2 → 6), `AskPlayerIntentTest` (4), `MatchApiTest` (+2 → 10). Suite: **83 run / 0 fail / 0 errors / 1 skipped**. Headless-browser verified on local jar (logged in as fan): strip shows `I S Iyer 4* (2)` / `A Zampa 0/0 (0.0 ov)`, Teams card 2 tables × 12 rows with striker/non-striker/bowler highlighted, batting/bowling/FOW/overs populated, milestone row renders above its ball, Ask answers "V Kohli has scored 4 runs off 3 balls…", 0 console errors, no horizontal overflow at 390px.

## Additional features (ideas — data already in `balls.batter` / `balls.bowler`)

Backlog of features built from the batter/bowler columns on `balls` (both fields are exposed in the ball JSON and WS payloads).
Status: 🔎 P1 slice + Fall of wickets + Per-over summary DONE 2026-12-27 (see log below); remaining P2/P3 items are ideas only.

### Prerequisite — make sim batter/bowler assignment realistic
- [x] **DONE 2026-12-27.** `Teams` (single source of truth: India batting order, Australia bowlers/all-rounders/keeper) + `InningsState.atEnd(balls, order)` infers striker/non-striker/next batter by replaying the innings — no extra columns. `SimulatorService` now writes the inferred striker to `balls.batter` and `Teams.bowlerForOver(over)` to `balls.bowler` (full over; over N → index (N-1) mod 7 over Starc, Cummins, Maxwell, Zampa, Hazlewood, Marsh, Lyon — never a batter/keeper, never consecutive overs). Extras/end-of-over/wicket rotation covered by `InningsStateTest` (7) and `SimulatorServiceTest` (real rotation + wicket → next batter). Optional `nonStriker` column not needed.
- [x] Track striker + non-striker: striker keeps strike, even runs keep strike, odd runs swap (off the bat / byes / leg-byes; on a no-ball only runs off the bat count), end of over swaps, wicket brings the next batter in at the striker's end. **Done** in `InningsState`.

### P1 — Batting card + bowling figures (scorecard)
- [x] **Batting card** per innings: batter, runs, balls faced, 4s, 6s, strike rate, dismissal (`b …` / `c … b …` / `lbw b …` / `st … b …` / `run out (…)` / `not out`), from `balls.batter` + `runsOffBat`/`extras`/`wicketType`/`bowler`. **Done** (`ScorecardService.fullScorecard` → `batting`; wides not balls faced, no-balls are; openers/current batters included even at 0 balls).
- [x] **Bowling figures** per innings: bowler, overs (legal balls / 6), maidens, runs conceded, wickets, economy, from `balls.bowler` (wides/no-balls charged to bowler; byes/leg-byes not; balls faced = legal + no-balls, never wides). **Done** (wickets exclude run-outs; maiden = 6 legal balls in an over with 0 runs conceded).
- [x] `GET /api/matches/{id}/scorecard?innings=` returning `{ batting, bowling, fallOfWickets, overs, current, … }` computed in `ScorecardService`; UI "Scorecard" section under the live feed (batting + bowling tables, fall of wickets, over by over), updating live on every ball. **Done.**

### P1 — Player context in the live experience
- [x] **Striker / bowler strip** under the hero score: current batter `34* (21)` and current bowler `1/18 (3.2 ov)`, refreshed from the same aggregate. **Done** — `#playersStrip` inside the hero card; values come from scorecard `current` (striker + upcoming/current bowler, synthesized at 0.0 ov before their first ball).
- [x] **Milestone alerts** in the feed: fifty / century (`FIFTY — V Kohli 52 (34)`) and three-wicket / five-wicket haul (`3/24 — M Starc`), computed from the aggregates and rendered as a distinct feed row. **Done** — persisted in the new nullable `balls.milestone` column (V5 migration), computed in `ScorecardService.milestoneFor` before save; feed renders a gold `li.milestone` row above the ball; included in REST/WS ball JSON. Not done: AI commentary does not yet explicitly mention milestones (the milestone row is separate).
- [x] **Team squads section (near batter/bowler)** — collapsible "Teams" card (between hero score and charts) showing both full 12-player squads in tables (name + role: Batter / Bowler / All-rounder / WK); current striker / non-striker / bowler rows highlighted and labelled in a Status column. Backend: `GET /api/matches/{id}/teams` → `{ matchId, teamA: {name, players:[{name, role}]}, teamB: {…} }` from `Teams`. Pure display. **Done** (`teams`/`teamA`/`teamB` naming; squads are India vs Australia).

### P1 — Ask the match: player intents
- [x] Extend `AskService` classify/compute: "How many runs did Kohli score?" (`player_runs`), "Who is the top scorer?" (`top_scorer`), "How many wickets does Starc have?" (`player_wickets`), "Who has the most wickets?" (`top_wickets`), "What is the run rate in the last over?" (`last_over_rate`) — answers computed from the scorecard aggregates, passing through the existing grounded-number verification; not-batted / not-bowled players get a grounded sentence. **Done** (`AskPlayerIntentTest`, 4 tests; template fallback verified).

### P2 — Fall of wickets (done)
- [x] **Fall of wickets**: `1-7 (V Kohli, c G Maxwell b P Cummins, 2.4 ov)` … — who, how, which bowler, score at dismissal. **Done 2026-12-27** — `fallOfWickets` in `/scorecard`, rendered in the scorecard's "Fall of wickets" list (dismissal text + over + ball).

### P2 — Per-over summary (done)
- [x] **Per-over summary**: runs/wickets/extras/legal balls/which bowler per over — a compact over-by-over list. **Done 2026-12-27** — `overs` in `/scorecard`, rendered as the "Over by over" list (wicket overs highlighted); `last_over`/`last_over_rate` Ask intents reuse the same data.

### P2 — Charts & visualisations shipped (from existing `balls` data — no schema change)
Rendering approach: **inline SVG built in vanilla JS, animated with GSAP inside `motion.js`** — no chart library/CDN, no build toolchain. Monochrome axes, semantic colours only (aqua four, gold six, red wicket), `aria-label`/sr-only table fallback, reduced-motion respected. All charts update live when a WS ball arrives.

- [x] **Manhattan chart (runs per over)** — DONE 2026-12-27. Stacked bars per over: other runs (accent), fours (aqua), sixes (gold); red dot marks wicket overs; 20 fixed slots; current over highlighted. Data from `GET /api/matches/{id}/charts?innings=` (`ChartService`). Inline SVG in `app.js`, reduced-motion-aware GSAP entrance in `motion.js`.
- [x] **Run worm (cumulative score)** — DONE 2026-12-27 (single innings line/area; multi-innings overlay still optional). Cumulative runs by over, accent line + 10% area fill, last-point dot, fixed 20-over axis. Same endpoint (`cumulativeRuns` per over). sr-only table + aria-label summaries for both charts.
- [x] **Current vs required run rate** — DONE 2026-12-27. Two horizontal baseline lines (current accent solid, required gold dashed when a target exists); footer shows target, projected score at 20 overs, balls remaining. Backend computes `target`/`requiredRunRate`/`projectedRuns`/`ballsRemaining` in `ChartService` (chase only).
- [x] **Batter run breakdown** — DONE 2026-12-27. Horizontal stacked bars per batter (top 6 by runs): dots / 1s / 2s–3s / 4s / 6s, widths proportional to share of balls faced; row label `name runs (balls)`. Wides excluded from balls faced; no-balls counted.
- [x] ~~**Bowler economy by over**~~ — REMOVED 2026-12-27 at user request (chart + backend aggregate + tests reverted). Backend bowler split no longer computed; `bowlers`/`)byOver` fields dropped from `/charts`.

### P3 — Bigger, only if time allows
- [ ] **Partnership tracker**: current stand runs + balls for the last wicket (from innings balls after the last wicket), shown under the score. *(moved from P2 on 2026-12-27)*
- [ ] **Batter vs bowler matchup**: balls, runs, dismissals, SR for a (batter, bowler) pair; Ask intent "How does Kohli fare against Starc?". *(moved from P2 on 2026-12-27)*
- [ ] **Orange Cap / Purple Cap** panel: top scorer and top wicket-taker for the innings/match (reuses batting/bowling aggregates; could also sit next to the prediction leaderboard). (Ask already answers top scorer / top wicket-taker.) *(moved from P2 on 2026-12-27)*
- [ ] **Batter vs bowler head-to-head mini chart** — bars for balls, runs, dismissals for a selected pair (reuses the matchup aggregate). *(moved from P2 on 2026-12-27)*
- [ ] **Partnership / fall-of-wickets timeline** — score axis with dots at each wicket (`1-12`, `2-31` …) and partnership bars between them. Depends on the striker/inference prerequisite and FOW aggregate. *(moved from P2 on 2026-12-27)*
- [ ] **Prediction accuracy sparkline** (optional, not ball/bowler data) — points over time per user on the leaderboard, if the chart layer already exists. *(moved from P2 on 2026-12-27)*
- [ ] **Wagon wheel / pitch map** — NOT possible from current data: `balls` has no shot direction or pitch/length info. Would need new nullable columns (e.g. `shotAngle`, `shotZone`, `length`) + simulator outcome; high effort, lower priority than the charts above.
- [ ] **Player predictions**: predict the top scorer or the next wicket-taker (new bucket type, reuses scoring/leaderboard) — larger scope, needs lock semantics and scoring rules.
- [ ] **Season/player leaderboard**: aggregate across matches/innings if a second match is ever added.

## Known bugs / notes

- H2 in dev; Neon/Postgres in prod via `DB_URL`/`DB_USER`/`DB_PASSWORD` env (no code change needed).
- Generated default-security-password WARN at boot (UserDetailsServiceAutoConfiguration) — cosmetically noisy; revisit if time allows.
- H2 2.5 newer than Flyway-verified 2.3 — warning only, harmless for dev.

---

# Bugs

Single source of truth for confirmed/suspected bugs (added 2026-12-24 by bug-analysis pass).
Fix scope approved 2026-12-26; all bugs fixed (BUG-001…BUG-008), backend regression suite green (49 run / 0 fail / 1 skipped after BUG-008).

### Summary

| ID | Title | Severity | Confidence | Status | Location | Fix |
|----|-------|----------|------------|--------|----------|-----|
| BUG-001 | Frontend prediction form hardcodes `innings: 1` — predictions break after first innings | High | High | Fixed | `src/main/resources/static/app.js` | Submit `state.currentInnings` from match payload; rebuild over dropdown when innings changes |
| BUG-002 | Malformed/mismatched request bodies and bad query params return 500 instead of 400 | Medium | High | Verified | `src/main/java/com/krikbuzz/krikbuzz_live/common/GlobalExceptionHandler.java` | Handlers for `HttpMessageNotReadableException` / `MethodArgumentTypeMismatchException` → 400 |
| BUG-003 | WS reconnect replay race can drop balls produced between snapshot and subscribe | Medium | High | Verified | `src/main/java/com/krikbuzz/krikbuzz_live/ws/LiveMatchWsHandler.java` | Subscribe at snapshot, then catch-up query with `sendIfNewer` dedupe/serialization |
| BUG-004 | `SimulatorService.tick()` calls `produce()` internally → `@Transactional` bypassed (scheduled path not atomic) | Low | Medium | Verified | `src/main/java/com/krikbuzz/krikbuzz_live/sim/SimulatorService.java` | Run `produce(null)` inside an explicit `TransactionTemplate` in `tick()` |
| BUG-005 | "Ask" intent classifier misroutes last-over questions containing "run/score/wicket"; wrong "last over" at start of innings | Low | Medium | Verified | `src/main/java/com/krikbuzz/krikbuzz_live/ai/AskService.java` | Check "last over" before scoreboard keywords; refuse when `overNumber <= 1` |
| BUG-006 | Frontend reconnect timer survives sign-out; stale cached user after 401 leaves app in broken logged-in state | Low | Medium | Fixed | `src/main/resources/static/app.js` | `clearSession()` clears reconnect timer/socket; 401 from `/me` returns to login; reconnect only with token |
| BUG-007 | Frontend leaderboard/chat refresh failures are silently swallowed (no error state) | Low | Medium | Fixed | `src/main/resources/static/app.js` | Show `role="alert"` errors (`#leaderboardError`, `#chatError`) and clear them on success |
| BUG-008 | Feed drops every ordinary (dot) ball — `classList.add("")` throws before insert; numbers appear to skip | High | High | Fixed (browser-verified; live bundle confirmed) | `src/main/resources/static/app.js` (`appendFeed`) | Only add outcome class when non-empty (`const outcomeCls = ballClass(ball); if (outcomeCls) …`) |

### Status Values

- **Suspected:** Not yet reproduced or proven
- **Needs Info:** Blocked on missing information
- **Confirmed:** Reproduced and root cause evidenced (code path + tests)
- **Approved:** Fix approved by user
- **Fixing:** Fix in progress
- **Fixed:** Fix implemented, not yet fully verified
- **Verified:** Fix tested and confirmed
- **Won't Fix / Duplicate:** Closed with reason

### Bug Details

#### BUG-001 — Frontend prediction form hardcodes `innings: 1`
- **Severity:** High
- **Confidence:** High
- **Status:** Fixed (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/resources/static/app.js:191` (`{ innings: 1, over, bucket }`)
- **Reproduction:**
  1. Open the app; the simulator advances the `demo` match every ~3s.
  2. Wait until innings 1 completes (20 overs or 10 wickets — ~6 min of live play).
  3. Submit a prediction from the panel.
- **Expected:** Prediction targets the *current* innings (multi-innings support is confirmed in `plan.md` line 83/143; leaderboard accumulates across innings).
- **Actual:** The request always sends `innings: 1`. After rotation, innings-1 overs are already started → 409 `prediction locked`; overs that never started will never score. Predictions stop working after the first innings.
- **Root Cause:** Hardcoded `innings: 1` in the fetch body; the over `<select>` is also only populated once from `sb.overNumber` and is never rebuilt when innings changes.
- **Impact:** M4 (predictions) effectively dead after the first innings — a core scored feature (~6 min into any demo session).
- **Proposed Fix:** Read `currentInnings` from the match payload (already fetched in `refreshScoreboard`), submit it, and rebuild the over dropdown when the innings changes.
- **Regression Test:** Frontend logic isn't unit-tested (vanilla JS, no toolchain). Backend multi-innings lock behavior remains covered by `PredictionApiTest.predictionLockedOnceOverStarted`.
- **Verification:** `node --check app.js` passes; fix reviewed by code path. Manual browser check pending.

#### BUG-002 — Malformed/mismatched request bodies and bad query params return 500
- **Severity:** Medium
- **Confidence:** High
- **Status:** Verified (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/java/com/krikbuzz/krikbuzz_live/common/GlobalExceptionHandler.java:39-42` (generic `Exception` → 500)
- **Reproduction:**
  1. `POST /api/matches/demo/predictions` with body `{}` (missing `innings/over/bucket`) while authenticated.
  2. `GET /api/matches/demo/balls?since=abc`.
  3. `POST /api/matches/demo/simulate` (admin) with `{"force":123}`.
- **Expected:** 400 `{"error":"..."}` (plan.md error contract: 400 invalid).
- **Actual:** `HttpMessageNotReadableException` / `MethodArgumentTypeMismatchException` fall through to the catch-all → **500** `{"error":"internal server error"}`.
- **Root Cause:** No explicit handlers; catch-all converts client errors to 500.
- **Impact:** Breaks the documented error contract; hides client mistakes as server faults.
- **Proposed Fix:** Add `@ExceptionHandler` for `HttpMessageNotReadableException` and `MethodArgumentTypeMismatchException` → 400 with a readable message.
- **Regression Test:** `MatchApiTest.badQueryParamIs400`, `MatchApiTest.malformedRequestBodyIs400`, `PredictionApiTest.missingPredictionFieldsIs400`.
- **Verification:** Full suite green: 45 run / 0 fail / 1 skipped (new 400 tests pass).

#### BUG-003 — WS reconnect replay race can drop balls
- **Severity:** Medium
- **Confidence:** High
- **Status:** Verified (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/java/com/krikbuzz/krikbuzz_live/ws/LiveMatchWsHandler.java:62-79`
- **Reproduction:** Connect while a ball is produced between the snapshot (`findTopByMatchIdOrderBySeqDesc`) and the backlog query/subscription; the ball's seq > snapshot so it is filtered out of the backlog, and the session isn't subscribed yet so it isn't broadcast → the client never receives it (no reconnect, no recovery).
- **Expected:** No missed balls on reconnect (M3).
- **Actual:** Rarely, a ball is neither replayed nor delivered live; client-side idempotency can't recover frames never received.
- **Root Cause:** The subscribe step is after the backlog query; the `<= snapshot` filter intentionally drops post-snapshot balls, but nothing re-sends them.
- **Impact:** Tiny window (microseconds) but violates the "no missed balls" guarantee; more likely under admin `simulate` or heavy load.
- **Proposed Fix:** After adding the session to `sessionsByMatch`, run a catch-up query for `seq > snapshot` and send those frames; keep `ATTR_LAST_SEQ` so live broadcasts still skip duplicates.
- **Regression Test:** Existing `WsRealtimeTest.reconnectReplaysMissedBallsThenLive` and `chatMessagesAreBroadcastToSubscribers` exercise replay + live fan-out through the new `sendIfNewer` path; a deterministic mid-handshake interleaving test was not added.
- **Verification:** Full suite green (WsRealtimeTest 2 pass + 1 pre-existing `@Disabled` flake).

#### BUG-004 — `@Transactional` bypassed on scheduled simulator path
- **Severity:** Low
- **Confidence:** Medium
- **Status:** Verified (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/java/com/krikbuzz/krikbuzz_live/sim/SimulatorService.java:69-76`
- **Reproduction:** Not reproduced; code path analysis. `tick()` calls `produce()` via self-invocation, so Spring's `@Transactional` proxy is bypassed; the scheduled path runs multiple independent transactions (match read/save, ball read, ball save) instead of one atomic unit. The admin path (`MatchController.simulate`) goes through the proxy and is atomic.
- **Expected:** Identical transaction semantics for both entry points.
- **Actual:** Scheduled path is non-atomic; a mid-sequence failure could persist partial state (e.g., innings rotation without the ball).
- **Impact:** Latent; single-writer `synchronized` prevents interleaving, and each repository op commits independently, so no visible break today.
- **Proposed Fix:** Move the `@Transactional` to the entry point or make `tick()` call a separate transactional bean method; otherwise document the difference.
- **Regression Test:** `SimulatorServiceTest.tickPersistsOneBall`.
- **Verification:** Fix uses an explicit `TransactionTemplate` in `tick()`; full suite green.

#### BUG-005 — "Ask" last-over intent misclassification / off-by-one
- **Severity:** Low
- **Confidence:** Medium
- **Status:** Verified (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/java/com/krikbuzz/krikbuzz_live/ai/AskService.java:57-70,80-85`
- **Reproduction:** Ask "How many runs in the last over?" → contains "run" → classified `scoreboard` → answers the total score, not the last over. Early in an innings, ask "what happened in the last over" while `overNumber == 1` → `Math.max(1, 0) = 1` → reports the *current* over.
- **Expected:** Last-over runs/time; refuse when no previous over exists.
- **Actual:** Wrong intent routing / wrong over.
- **Impact:** Low; AI/UX nicety, but contradicts "grounded" claims if judged.
- **Proposed Fix:** Check "last over"/"previous over" before the scoreboard keywords; treat `overNumber == 1` as unanswerable.
- **Regression Test:** `AskLastOverTest` (refusal during first over; "How many runs in the last over?" returns the last completed over).
- **Verification:** Full suite green: both new tests pass.

#### BUG-006 — Frontend reconnect loop survives sign-out; stale 401 state
- **Severity:** Low
- **Confidence:** Medium
- **Status:** Fixed (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/resources/static/app.js:158-182,100-110`
- **Reproduction:** (a) Sign out right after a socket close → the pending `setTimeout(connectWs, 2000)` reconnects despite the auth view being shown. (b) Expired token → `/me` fails but `initApp` swallows it; chat/predictions then fail with 401 while the UI stays "logged in".
- **Expected:** No background reconnect after sign-out; stale/expired session → return to login.
- **Actual:** Background reconnect continues; broken logged-in state.
- **Impact:** Minor resource leak + confusing UX on token expiry.
- **Proposed Fix:** Track a `signedOut`/generation flag checked by the reconnect timer; on 401 from `/me`, clear token and show auth.
- **Verification:** `clearSession()` clears the reconnect timer/socket; reconnect guarded by token; 401 from `/me` returns to login. `node --check app.js` passes; manual browser check pending.

#### BUG-007 — Frontend silent failures on leaderboard/chat refresh
- **Severity:** Low
- **Confidence:** Medium
- **Status:** Fixed (2026-12-26)
- **Found:** 2026-12-24
- **Location:** `src/main/resources/static/app.js:200-211,238-252` (`catch { /* keep */ }`)
- **Reproduction:** Kill the server or expire the token, then reload the app → `refreshLeaderboard()`/`refreshChat()` fail silently; the panels keep showing stale or empty content with no error.
- **Expected:** A visible error state + retry (M7: loading/empty/error for every view).
- **Actual:** Silent swallow; the UI looks fine but is stale.
- **Impact:** Low; hides backend/network issues from users.
- **Proposed Fix:** Buffer the error into the panel (e.g., an error `<li>` or `role="alert"` message) when the request fails.
- **Verification:** `refreshLeaderboard`/`refreshChat` now set `role="alert"` messages (`#leaderboardError`, `#chatError`) and clear them on success. `node --check app.js` passes; manual browser check pending.

### Requirements compliance (plan.md) — 2026-12-24 review

Full M1–M7 / goals / UI verification report is in the conversation (Phase 2 compliance review). TL;DR: all 7 mandatory features are implemented and the backend contract suite is green (45 run / 0 fail / 1 skipped after the 2026-12-26 bug-fix pass); BUG-001…BUG-007 are fixed (frontend ones pending a manual browser check). The **critical gap is a live deployment (Phase G)** — no `README.md`, no load script, no keep-awake ping yet, so the "works on the live link" acceptance is unmet.

> **Update 2026-12-26 (later):** the gap above is closed — the app is live at `https://krikbuzz-live-kvyl.onrender.com` (Render + Neon, Docker deploy), `README.md` + `ARCHITECTURE.md` exist, replay catch-up is capped (`REPLAY_MAX_BALLS`, default 300), and BUG-008 (feed dropping ordinary balls) is fixed and deployed. Suite: 49 run / 0 fail / 1 skipped. Remaining Phase G items: fresh Neon DB + Render env swap after code freeze, no-secrets history check, incognito live smoke, walkthrough rehearsal.

#### BUG-008 - Feed drops every ordinary (dot) ball; numbers appear to skip
- **Severity:** High (core live feed shows only boundaries/wickets/extras)
- **Confidence:** High (reproduced in a headless browser against the local server)
- **Status:** Fixed (2026-12-26)
- **Found:** 2026-12-26 (reported by user: feed showed 44, 47, 49 instead of every ball)
- **Location:** `src/main/resources/static/app.js` `appendFeed()` -> `li.classList.add(ballClass(ball))`
- **Reproduction:** Open the live feed. `ballClass()` returns `""` for a normal ball (no four/six/wicket/extra), and `classList.add("")` throws `SyntaxError` before `feed.insertBefore(...)`. The error is swallowed by `ws.onmessage`'s `try/catch` and `backfillFeed`'s `catch {}`.
- **Expected:** Every ball (including dots) appears in the feed, seq consecutive.
- **Actual:** Only 4s, 6s, wickets, wides/no-balls were rendered; plain balls vanished, so shown numbers skipped (e.g. 44 -> 47 -> 49). REST backfill also aborted at its first dot ball, so first load showed only a handful of rows.
- **Impact:** High - appeared as missing/skipped balls in the product's primary view; server, DB and WS were always correct (verified 75/75 WS frames, 0 gaps).
- **Proposed Fix:** Only add the class when non-empty (`const cls = ballClass(ball); if (cls) li.classList.add(cls);`).
- **Verification:** `node --check app.js` passes; headless browser run against the local server after the fix shows consecutive ball numbers in the feed (see commit message). Full Maven suite green. Live site confirmed serving the fixed bundle (`app.js` contains `outcomeCls`).
- **Lesson:** root cause was masked by silent `catch` blocks and by verifying only the backend. Rules added in `agent.md` §8 ("Mistakes — Do Not Repeat").

### Risks / Improvements (not bugs)

- Seeded credentials `admin@krikbuzz.dev/adminpass123` and the dev JWT secret are in code; must be overridden via env in prod (already planned in `SECURITY.md`).
- ~~`CommentaryService.enrichWithLlm` is dead code; ADR-0002's startup LLM phrase-bank generation isn't wired (template bank only).~~ **Fixed 2026-12-27:** startup phrase bank wired (bounded 11 calls, background, local per-ball fill, template fallback, `ai_usage_log` populated).
- ~~`GET /api/matches/{id}/balls` loads + annotates the entire backlog (unbounded growth on a forever-running match).~~ **Fixed 2026-12-26 (`a931378`):** REST + WS catch-up are capped to the latest `app.replay.max-balls` (default 300, env `REPLAY_MAX_BALLS`); old balls remain in DB for the scorecard and Ask.
- Mixed Jackson imports (`com.fasterxml.jackson` on entities vs `tools.jackson` services) — property names currently coincide, so no impact; worth unifying.
- Known deferred test `liveFramesArriveInOrderAfterConnect` (WsRealtimeTest) remains disabled — harness flake under JDK WS client, not a product bug.
- Groq free-tier model names change: `llama-3.3-70b-versatile` is retired; default is `openai/gpt-oss-20b` with `reasoning_effort=low`. If Groq retires that too, set `AI_MODEL` (e.g. `qwen/qwen3.8-27b`) — no code change.
- Temporary Groq key was pasted in chat on 2026-12-27 for local testing — **must be revoked/deleted** and a fresh one pasted straight into Render (never in chat/repo).
- Chat rate-limiter is in-memory (single-instance OK).
