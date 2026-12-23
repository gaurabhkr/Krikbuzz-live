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

## Phase B — Live Engine (in progress, 24 Dec)

- [x] V2 migration: matches + balls (unique match_id+seq, index)
- [x] Entities/repos: Match, Ball, BallType, WicketType
- [x] ScorecardService (recompute from balls; legal-only overs/RR)
- [x] SimulatorService (scheduled 3s, single writer, full rules, innings rotation, force wicket/six)
- [x] REST: GET /api/matches, /api/matches/{id}, balls?since=; POST /simulate (admin, 403 for fan, 400 invalid force)
- [x] Security: GET /api/matches/** public; /simulate admin-only
- [x] Seed demo match
- [ ] `mvnw test` green (running)
- [ ] Commit Phase B
- [ ] Exit: scorecard unit tests + simulator + API tests pass

## Next (Phases C→G)

- C Realtime Hub (WebSocket, replay, 50-client script)
- D Predictions & Chat
- E AI layer (phrase-bank, grounded ask, usage log)
- F Functional frontend (minimal wiring)
- G Docs, deploy (Render + Neon), verify live, walkthrough
- D Predictions & Chat
- E AI layer (phrase-bank, grounded ask, usage log)
- F Functional frontend (minimal wiring)
- G Docs, deploy (Render + Neon), verify live, walkthrough

## Known bugs / notes

- H2 in dev; Neon/Postgres later via `DB_URL` env (no code change needed).
- Generated default-security-password WARN at boot (UserDetailsServiceAutoConfiguration) — cosmetically noisy; revisit if time allows.
- H2 2.5 newer than Flyway-verified 2.3 — warning only, harmless for dev.
