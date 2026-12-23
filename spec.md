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
