# Krikbuzz Live ⚡

A full live-cricket platform: ball-by-ball simulator, realtime WebSocket scoreboard, fan predictions with a live leaderboard, realtime moderated chat, and grounded AI commentary + "Ask the match" — all in one Spring Boot jar.

> **Status:** Phases A–F complete (auth, live engine, realtime hub, predictions/chat, AI, frontend) + UI polish + realtime chat broadcast. **Phase G** (docs, deploy, live verification) in progress.
>
> **Live link:** <https://krikbuzz-live-kvyl.onrender.com> (Render free Web Service + Neon Postgres; auto-deploys from `main`).
>
> **Reviewer access:** seeded demo accounts are scoped to the deployed environment (not published in this README). Ask the maintainer for credentials, or sign up with any new email on the live site.

---

## Table of contents

- [Screenshot](#screenshot)
- [Overview](#overview)
- [Features](#features)
- [System architecture](#system-architecture)
- [Realtime data flow](#realtime-data-flow)
- [Reconnect replay](#reconnect-replay)
- [Data model](#data-model)
- [Tech stack](#tech-stack)
- [Quickstart (local dev)](#quickstart-local-dev)
- [Configuration](#configuration)
- [API reference](#api-reference)
- [WebSocket protocol](#websocket-protocol)
- [How features work](#how-features-work)
- [Deployment (Render + Neon)](#deployment-render--neon)
- [Security](#security)
- [Documentation](#documentation)

---

## Screenshot

![Krikbuzz Live match centre — live scoreboard, match charts, live feed, predictions, fan chat and full scorecard](docs/screenshot.png)

*Live match centre: hero scoreboard, team squads, inline-SVG match charts, live feed, predictions, fan chat and the full scorecard.*

---

## Overview

The app simulates a live T20-style match (`demo`) that produces a ball every ~3 seconds, fans the delivery out over WebSockets, and lets fans:

- watch the live scorecard + ball-by-ball feed (with one AI commentary line per ball), a striker/bowler strip, both team squads, and a full scorecard (batting card, bowling figures, fall of wickets, over by over) with milestone alerts in the feed,
- predict the runs bucket for each over and climb a live leaderboard,
- chat in realtime (rate-limited + moderated),
- ask questions about the match in natural language — answered only from grounded data.

The demo match self-heals: if it's missing on boot it's re-seeded, innings rotate at 20 overs / 10 wickets, and the scorecard is always recomputed from stored balls (never drifted).

---

## Features

### Main features (required by the problem statement)

The mandatory M1–M7 requirements from the statement, all implemented:

| # | Feature | How it works |
|---|---------|--------------|
| M1 | Auth & roles | Signup/login with `{email, password, name}` → JWT; roles `fan` / `admin` enforced server-side (`@PreAuthorize`); admin-only `POST /api/matches/{id}/simulate`. Passwords hashed with BCrypt, uniform `{"error":"…"}` contract. |
| M2 | Live scorecard | A ball simulator produces one delivery every ~3s forever for the `demo` match; every delivery is stored with a monotonic `seq`. Runs, wickets, **legal-ball** overs and run rate are recomputed from balls (never drift). |
| M3 | Realtime feed (WebSocket) | Native WebSocket hub fans every ball out to all connected clients within <1s. On reconnect the client sends its last `seq` and receives every missed ball in order before live ones — no gaps, no duplicates, no reordering. |
| M4 | Predictions | Before each over, pick the runs bucket (`0–5 / 6–10 / 11+`). Locked at the over's first legal ball; one prediction per fan per over (DB unique); locked / duplicate → **409**; scoring 10 pts exact / 3 pts adjacent; live leaderboard with fan names, auto-refreshing as overs finish. |
| M5 | Fan chat | Realtime per-match chat over the same socket (instant broadcast to all fans). Rate limit 5 messages / 10s → **429**; abuse moderation blocks the message with **HTTP 422** and does not persist it. |
| M6 | AI | (a) One commentary line per ball generated from the ball data only (LLM-written phrase bank + deterministic template fallback), with **zero LLM calls on the hot path**, so the feed is never blocked. (b) Grounded "Ask the match": intent → compute from DB → LLM formats only → number verification → template fallback; refuses questions the data can't answer and never invents numbers. |
| M7 | Product quality | Responsive mobile UI (verified at 390px with no horizontal overflow); visible loading / empty / error states; keyboard focus styles, labels, `aria-live` regions and screen-reader tables. |

### Additional features we added

Beyond the statement — added for realism, product feel and the AI-judgement rubric:

- **Realistic T20 simulator** — full cricket rules (wides, no-balls, byes, leg-byes, wickets), India vs Australia squads with roles, a 7-man bowling attack, striker/non-striker rotation inferred from the ball history (`InningsState`), 20 overs or 10 wickets per innings, and automatic roll-over to the next innings.
- **Full cricket scorecard** — batting card (runs, balls, 4s, 6s, SR, dismissal), bowling figures (O, M, R, W, economy), fall of wickets, over-by-over summary, and current batters/bowler.
- **Player context strip** — live striker and bowler chips on the hero scoreboard, with the active batters and bowler highlighted in the squads card.
- **Team squads card** — both line-ups (India, Australia) with roles, open all the time and lit up in real time.
- **Match charts (inline SVG, no chart library)** — runs per over (Manhattan), cumulative run worm, current vs required run rate, and batter run breakdown, with accessible screen-reader data tables.
- **Milestone alerts** — fifty / century / 3-wicket haul rows highlighted in gold in the live feed.
- **Ask the match: extra intents** — "How many runs did Kohli score?", "How many wickets does Starc have?", top scorer, top wicket-taker, runs and run rate in the last over, and the prediction leaderboard — all grounded in stored data.
- **Prediction section UX** — an info `(i)` popover explaining the rules, a dynamic hint, in-progress over shown as locked with the next open over preselected, range-picker cards, save/error animations, leaderboard highlight for the signed-in fan, and automatic leaderboard refresh when an over ends.
- **Replay cap for free-tier limits** — REST and WebSocket catch-up return at most the latest 300 balls (`REPLAY_MAX_BALLS`) so first-time visitors and Render's bandwidth stay bounded while the scorecard remains exact.
- **Chat sender names** — messages show the fan's display name instead of `User #id`, in both history and live broadcasts.
- **AI judgement / observability** — every LLM attempt (success or failure) is logged to `ai_usage_log`; the phrase bank rejects lines with invented digits or missing placeholders; no key or quota error falls back to templates cleanly.
- **Design system & motion** — dark, accessible design tokens (`DESIGN.md`), CSS animations + optional GSAP layer, all disabled under `prefers-reduced-motion`.

**Not yet implemented from the "good-to-have / bonus" list:** Redis pub/sub hub for multi-instance scaling (design documented in `ARCHITECTURE.md`; single-instance hub with a `broadcast(ball)` abstraction today), AI innings summary, PWA offline mode, push notifications, voice Ask, and LLM second-stage chat moderation (regex blocklist only today).

---

## System architecture

![System diagram](docs/system-diagram.svg)

```mermaid
flowchart TD
    subgraph Clients
        B["Browser SPA<br/>(vanilla JS, static)"]
    end

    subgraph App["Spring Boot (single jar)"]
        REST["REST Controllers<br/>/api/**"]
        WS["WebSocket Hub<br/>/ws?since=&lt;lastSeq&gt;"]
        SIM["SimulatorService<br/>(single writer, ~1 ball/3s)"]
        SVC["Services<br/>Scorecard · Prediction · Chat"]
        AI["AI layer<br/>Commentary · grounded Ask · usage log"]
    end

    subgraph Data
        DB[("Neon PostgreSQL<br/>(Flyway migrations)")]
        LLM["Groq LLM<br/>(optional, GROQ_API_KEY)"]
    end

    B <-->|"HTTPS REST"| REST
    B <-->|"WebSocket"| WS
    SIM -->|"persist + seq"| DB
    SIM --> WS
    REST --> SVC
    SVC --> DB
    AI --> DB
    AI -.->|"API key only"| LLM
```

**Key idea:** the simulator is the **single writer** of balls. It persists a ball (assigning the next `seq`), then hands it to the WebSocket hub, which broadcasts the **same** commentary line to every subscriber. All other features read from the same store, so nothing drifts.

---

## Realtime data flow

### Ball broadcast

```mermaid
sequenceDiagram
    participant T as Scheduler / Admin
    participant SIM as SimulatorService
    participant DB as Database
    participant H as WebSocket Hub
    participant C as Fans (N clients)

    T->>SIM: tick() every ~3s (or /simulate)
    SIM->>DB: insert ball (seq = max+1)
    SIM->>H: broadcast(ball)
    H->>H: commentary = line(ball)  (one line for all)
    loop each session
        H-->>C: ball frame (seq > lastSeq)
    end
```

### Chat broadcast

```mermaid
sequenceDiagram
    participant A as Fan A (sender)
    participant S as Spring Boot
    participant B as Fan B (subscriber)

    A->>S: POST /api/matches/demo/chat {text}
    S->>S: rate-limit (429) + moderation (422)
    S->>S: persist message
    S-->>A: WS chat frame (echo)
    S-->>B: WS chat frame (instant, no reload)
```

---

## Reconnect replay

```mermaid
sequenceDiagram
    participant C as Client (lastSeq = 5)
    participant H as WebSocket Hub
    participant DB as Database

    C->>H: connect /ws?matchId=demo&since=5
    H->>DB: snapshot S = max seq
    H->>DB: backlog (since, S] in order
    DB-->>H: balls seq 6..S
    H-->>C: replay frames 6..S (ordered)
    H-->>C: live frames seq > S
```

The client is idempotent by seq: any frame with `seq <= lastSeen` is dropped, so duplicates are harmless.

---

## Data model

```mermaid
erDiagram
    USERS ||--o{ PREDICTIONS : makes
    USERS ||--o{ MESSAGES : sends
    USERS ||--o{ AI_USAGE_LOG : triggers
    MATCHES ||--o{ BALLS : contains
    MATCHES ||--o{ PREDICTIONS : has
    MATCHES ||--o{ MESSAGES : has

    USERS {
        int id PK
        string email UK
        string password_hash
        string name
        string role
    }
    MATCHES {
        string id PK
        string status
        int current_innings
    }
    BALLS {
        int id PK
        string match_id FK
        int seq
        int innings
        int over
        int ball_in_over
        string type
        int runs_off_bat
        int extras
        int total_runs
        boolean wicket
        string wicket_type
        string batter
        string bowler
    }
    PREDICTIONS {
        int id PK
        int user_id FK
        string match_id FK
        int innings
        int over
        int bucket
        int points
    }
    MESSAGES {
        int id PK
        int user_id FK
        string match_id FK
        string text
        string status
    }
    AI_USAGE_LOG {
        int id PK
        string endpoint
        string model
        int prompt_tokens
        int completion_tokens
        int latency_ms
    }
```

`balls` has a unique index on `(match_id, seq)` and `predictions` on `(user_id, match_id, innings, over)` — both enforce the no-duplicates guarantees at the DB level.

---

## Tech stack

| Layer | Technology |
|-------|-----------|
| Language | Java 21 |
| Framework | Spring Boot 4.2.x, Spring WebMVC, Spring Security, Spring Data JPA, Spring WebSocket |
| Auth | JWT (`jjwt` 0.12.6), BCrypt |
| DB | H2 (in-memory, PostgreSQL mode) locally · Neon/Postgres in prod, Flyway migrations |
| Realtime | native WebSockets (single hub: replay + live fan-out) |
| AI | optional OpenAI-compatible LLM client (Groq); phrase-bank + grounded pipeline |
| Frontend | vanilla JS SPA (no toolchain) served as static resources from the same jar |

---

## Quickstart (local dev)

Prerequisites: **Java 21** and Maven (or use the included `mvnw` wrapper).

```bash
# 1. Run (uses H2 in-memory; no DB setup needed)
./mvnw spring-boot:run
# Windows: mvnw.cmd spring-boot:run
```

Wait for `Started KrikbuzzLiveApplication` log line, then open:

- App: <http://localhost:8080/>
- Health: <http://localhost:8080/api/health>

Run the tests:

```bash
./mvnw test
```

---

## Configuration

All env vars are optional — sensible local dev defaults exist. Copy `.env.example` → `.env` locally, or set these in your host / deploy platform.

| Variable | Default | Purpose |
|----------|---------|---------|
| `PORT` | `8080` | Server port (Render injects `PORT`) |
| `DB_URL` | H2 memory | JDBC URL — set to your Neon/Postgres string in prod |
| `DB_USER` / `DB_PASSWORD` | H2 defaults | DB credentials |
| `SEED_ADMIN_EMAIL` / `SEED_ADMIN_PASSWORD` | dev fallback | Admin seed account (needed for `/simulate`) — **must** be overridden in prod |
| `SEED_FAN_EMAIL` / `SEED_FAN_PASSWORD` | dev fallback | Fan seed account — **must** be overridden in prod |
| `SEED_FAN2_*` / `SEED_FAN3_*` | dev fallback | Extra fan seed accounts — **must** be overridden in prod |
| `JWT_SECRET` | dev-only value | JWT signing secret — **must** be ≥32 bytes and overridden in prod |
| `JWT_EXPIRATION_MS` | `86400000` | Token lifetime in ms (24h) |
| `GROQ_API_KEY` | *(empty)* | Enables the LLM-written commentary phrase bank at startup + LLM phrasing for Ask; templates otherwise |
| `AI_BASE_URL` / `AI_MODEL` | Groq / `openai/gpt-oss-20b` | LLM provider endpoint/model (`llama-3.3-70b-versatile` is retired on Groq) |
| `AI_REASONING_EFFORT` / `AI_MAX_TOKENS` | `low` / `500` | Keeps `gpt-oss` replies fast/short (hidden reasoning otherwise eats the token budget) |
| `AI_COMMENTARY_BANK` | `true` | Generate the commentary phrase bank from the LLM at startup (ignored without a key) |
| `AI_COMMENTARY_SPACING_MS` | `6500` | Delay between startup bank calls (keeps under the free-tier 10 RPM limit) |

**Never commit real secrets.** `.env` is gitignored; only `.env.example` is tracked.

---

## API reference

All endpoints live under `/api`. Uniform error contract: `{"error":"message"}` with 400 / 401 / 403 / 404 / 409 / 422.

| Method & Path | Auth | Description |
|---------------|------|-------------|
| `POST /api/auth/signup` | — | `{email, password, name}` → `{token, user}` |
| `POST /api/auth/login` | — | `{email, password}` → `{token, user}` |
| `GET /api/me` | Bearer | Current user |
| `GET /api/matches` | — | List matches |
| `GET /api/matches/{id}` | — | Match + scorecard summary |
| `GET /api/matches/{id}/balls?since=N` | — | Balls with seq > N (capped to latest `REPLAY_MAX_BALLS`) |
| `GET /api/matches/{id}/scorecard?innings=N` | — | Full scorecard: `batting`, `bowling`, `fallOfWickets`, `overs`, `current` (defaults to current innings) |
| `GET /api/matches/{id}/teams` | — | Static squads `{matchId, teamA, teamB}` with player roles |
| `POST /api/matches/{id}/simulate` | Admin | `{"force":"wicket"|"six"|null}` |
| `POST /api/matches/{id}/predictions` | Bearer | `{innings, over, bucket}` (bucket 0–2) |
| `GET /api/matches/{id}/leaderboard` | — | Live leaderboard |
| `POST /api/matches/{id}/chat` | Bearer | `{text}` (rate limited, moderated) |
| `GET /api/matches/{id}/messages` | — | Recent chat messages |
| `POST /api/matches/{id}/ask` | Bearer | `{question}` — grounded match Q&A |

### Examples

```bash
# Login (use a valid account)
curl -X POST localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"yourpassword"}'
# → {"token":"eyJ...","user":{...}}

# Predict over 3 (bucket 1 = 6-10 runs)
curl -X POST localhost:8080/api/matches/demo/predictions \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"innings":1,"over":3,"bucket":1}'

# Chat
curl -X POST localhost:8080/api/matches/demo/chat \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"text":"go team!"}'

# Ask the match
curl -X POST localhost:8080/api/matches/demo/ask \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"question":"Who is the top scorer?"}'
```

---

## WebSocket protocol

```
ws://<host>/ws?matchId=demo&since=<lastSeq>
```

On connect the server sends:

1. Backlog: every ball with `since < seq <= S` (S = max seq at connect), in order.
2. Live frames: pushed as balls are produced, only for `seq > S`.

Ball frames carry the ball JSON with a `commentary` field. Chat messages arrive as:

```json
{"type":"chat","message":{...}}
```

---

## How features work

### Predictions

- Buckets: `0` = 0–5 runs, `1` = 6–10, `2` = 11+ (total runs in the over, extras included).
- Locked when the over's **first legal ball** is persisted → `409` if too late (wides/no-balls do not lock). The UI lists the in-progress over as disabled ("in progress (locked)") and preselects the next open over, with a short hint under the over picker.
- Only the current innings can be predicted → `409` otherwise; once an innings is complete (20 overs or 10 wickets) no more predictions are accepted.
- Duplicate prediction for the same (user, match, innings, over) → `409` (DB unique).
- Scoring: 10 pts exact bucket, 3 pts adjacent. Every completed over is scored (an innings ending on wickets mid-over still scores that over). Leaderboard accumulates across innings, shows fan display names (`User #id` fallback), highlights the signed-in fan, and refreshes live as each over finishes.
- Overs notation in the UI follows cricket convention: completed overs `.` balls bowled (`1.0` after six legal balls, `1.2` after eight).

### Chat moderation

- Rate limit: 5 messages / 10s per user → `429`.
- Regex blocklist fast-path → `422` and **not persisted**.
- LLM second-stage moderation is **not wired yet** — today only the instant regex blocklist (stage 1) runs before a message is accepted or rejected with 422.

### AI (commentary + Ask)

- **Commentary (phrase bank):** at startup, in a background thread, the LLM writes ~6 lines for each of the 11 ball archetypes (one call per archetype, spaced 6.5s → ~11 calls, ~70s, under the free-tier 10 RPM). Each ball's line is then picked and filled **locally** with the real `{batter}`, `{bowler}` (and `{runs}` for extras) from the ball row — **zero LLM calls during play, so the feed never waits**. Lines containing digits or missing placeholders are rejected (numbers always come from the ball data). No key, quota error, or bad output → deterministic template lines for that archetype. Every LLM attempt (success or failure) is logged to `ai_usage_log`.
- **Ask the match (grounded):** intent classify → compute from DB → LLM formats only (if a key is set) → number verification against the facts → template fallback → log to `ai_usage_log`. It refuses anything the data can't answer — it never invents numbers. Supported intents: scoreboard, runs in the last over, run rate in the last over, a named player's runs (`"How many runs did Kohli score?"`) or bowling figures (`"How many wickets does Starc have?"`), top scorer, top wicket-taker, prediction leaderboard.

---

## Deployment (Render + Neon)

Production uses:

- **Render** free Web Service (Docker deploy, `PORT` injected)
- **Neon** free Postgres (no expiry — required to keep the live link up through 31 Jan); Flyway migrates the schema on first boot

Set these env vars in the Render service (see `render.yaml` for the full template):

```
JWT_SECRET=<strong random ≥32 bytes>
DB_URL=jdbc:postgresql://<neon-host>/<db>?sslmode=require
DB_USER=<neon-user>
DB_PASSWORD=<neon-password>
GROQ_API_KEY=<optional>
```

A keep-awake ping (e.g. cron-job.org hitting `/api/health` every 14 min) prevents Render's free-tier sleep.

---

## Security

- Passwords hashed with BCrypt; JWT signed with an env-provided secret (never committed).
- Roles enforced server-side; admin-only endpoints never rely on the UI.
- Uniform error contract; input validation on auth/chat/ask.
- No secrets in git history (`.env` ignored, `.env.example` only). See `SECURITY.md` for the full posture and how to report vulnerabilities.

---

## Documentation

| File | What it's for |
|------|---------------|
| `README.md` | You are here |
| `ARCHITECTURE.md` | Deep-dive system design, data model, replay algorithm, scale story |
| `SECURITY.md` | Security posture & vulnerability reporting |
| `plan.md` | Full plan, cost research, decisions |
| `decision.md` | Running decision log (D1–D12) |
| `tasks.md` | Progress tracker + bug ledger (BUG-001..007) |
| `spec.md`, `DESIGN.md`, `ALL_DOCS.md` | Brief & design reference |
