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
