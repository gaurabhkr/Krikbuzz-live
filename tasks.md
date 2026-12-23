# Tasks — live tracker

Updated at the end of every loop (agent.md §2). See `plan.md` for decisions; this file tracks execution.

## Phase A — Foundation & Auth (in progress)

- [x] git init; git identity confirmed; `.gitignore` (+ `.env`, node_modules); `.env.example`
- [x] pom: security, validation, jjwt 0.12.6, Flyway (h2 pinned 12.11.0), H2 runtime
- [x] application.properties: H2 default (PostgreSQL mode), env overrides (DB_URL/JWT_SECRET/PORT)
- [x] Flyway V1__init.sql (users table)
- [x] Entities/security/auth/health/seeding + error contract (`{"error":"message"}`)
- [x] AuthApiTest (11 contract tests)
- [ ] `mvnw test` green (running)
- [ ] Commit Phase A
- [ ] Exit: auth + health contract tests pass on build

## Next (Phases B→G)

- B Live Engine (simulator, scorecard, REST balls?since)
- C Realtime Hub (WebSocket, replay, 50-client script)
- D Predictions & Chat
- E AI layer (phrase-bank, grounded ask, usage log)
- F Functional frontend (minimal wiring)
- G Docs, deploy (Render + Neon), verify live, walkthrough

## Known bugs / notes

- Flyway `flyway-database-h2` not in Boot BOM → pinned to 12.11.0 (matches managed `flyway-core`).
- H2 default in dev; Neon/Postgres later via `DB_URL` env (no code change needed).
