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
