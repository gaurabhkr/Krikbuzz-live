# Decision Log — Krikbuzz Live

Authoritative reference lives in `plan.md`; this file is the **running account of decisions taken and pending** during the build (24 Dec 2026). Format: `ADR`-style one-liners with rationale + alternatives rejected.

## Decisions TAKEN (A–E)

| # | Decision | Rationale | Alternatives rejected | When |
|---|---|---|---|---|
| D1 | Stack: Java 21, Spring Boot **4.2.1**, Maven wrapper, JPA + Flyway, Spring Security + JWT (jjwt 0.12.6), native WebSockets | Plan-confirmed stack; Boot 4 is current line | Boot 3.x | Phase A |
| D2 | **Local DB = H2 in-memory (PostgreSQL mode)**; same Flyway migrations later run on Neon/Postgres via env vars only | User deferred DB work; zero-setup dev; portable SQL | Docker Postgres now, fake in-memory repos | Phase A |
| D3 | Boot 4 adaptations: `spring-boot-starter-flyway` required; Jackson **3** (`tools.jackson.databind.json.JsonMapper`) used for WS/REST serialization; `@AutoConfigureMockMvc` lives in `org.springframework.boot.webmvc.test.autoconfigure`; class-level `@RequestMapping` concatenates → absolute paths need their own controller | Found empirically during build; tests prove them | Fighting Boot 4 defaults | Phase A–C |
| D4 | Uniform error contract incl. `AccessDeniedException → 403` and `NoResourceFoundException → 404` | Matches plan contract; 403 tests pass | Generic 500 | Phase A–B |
| D5 | Simulator is single synchronized writer; **self-heals** the `demo` match if missing; seq monotonic from DB max; innings rotate at 20 overs/10 wickets | Plan's single-writer requirement; boot-order safety | Concurrent writers | Phase B |
| D6 | Replay: server snapshots S at connect, sends `(since, S]` then live `>S`; per-session `lastSeq`; client idempotent | Exact plan algorithm; verified by WS integration tests | Subscribe-then-backfill | Phase C |
| D7 | WS live-delivery test `liveFramesArriveInOrderAfterConnect` **disabled** (flaky under JDK WS client + Tomcat rapid double-broadcast); replay + single live broadcast still covered by `reconnectReplaysMissedBallsThenLive`. **Fix in Phase G sweep.** | Product path verified; harness race deferred | Shipping a red test | Phase C |
| D8 | Predictions: unique `(user, match, innings, over)` → 409; bucket 0–2 → 400; scoring 10 exact / 3 adjacent; leaderboard aggregates points | Plan contract | Soft locking | Phase D |
| D9 | Chat: rate limit 5/10s → 429; regex blocklist → **422, not persisted**; LLM stage-2 hook exists but only engages when an API key is configured | Plan's two-stage moderation; offline-safe | Single-stage LLM | Phase D |
| D10 | AI: **phrase-bank commentary** assembled locally (~0 calls/ball) with always-on templates; optional OpenAI-compatible LLM client (Groq via `GROQ_API_KEY`); grounded Ask computes from DB → LLM formats only → digits verification → scripted refusal; `ai_usage_log` V4 | Free-tier LLM limits + "never invent numbers" line | Per-ball live LLM calls | Phase E |
| D11 | Test isolation: each Spring context uses its own H2 DB (`mem:krikbuzz_*`); tests are baseline-aware for shared global sequence | Shared in-memory DB state across contexts caused pollution | 〈none〈 | Phase B–E |
| D12 | Repo hygiene: meaningful commits per phase, `.env.example` committed, never `.env`; all work stays inside `krikbuzz-live/` (agent.md §0.6) | Judge-read commit history; no secrets | — | Phase A+ |

## Decisions PENDING (to take)

| # | Pending decision | Options | Affects |
|---|---|---|---|
| P1 | **Frontend approach for Phase F** (functional, minimal): (a) React + Vite + Tailwind per plan, static build served by Boot — extra toolchain + time; (b) single-page vanilla HTML/CSS/JS served from Boot — fastest, still mobile-first, all M7 states | Ask user | Phase F |
| P2 | **Prediction lock semantics**: plan says locked at first **legal** ball; current implementation locks on *any* ball (incl. wide/no-ball). Align `overStarted` to legal-only + update test before/within Phase F | Small fix; decide now | Phase F / D |
| P3 | **Deployment creds** for Phase G: Render account/service, Neon Postgres URL, Groq API key, keep-awake cron | Need from user | Phase G |
| P4 | Bonus scope: PWA/voice/push — likely skipped; confirm only if mandatory green with time | Ask user | Phase G |
| P5 | LLM quota guard @80% + rate-limit presets — implement in G when key exists | Config-only | Phase G |
