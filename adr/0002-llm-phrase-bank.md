# ADR-0002: Phrase-bank commentary over per-ball LLM

Status: **Accepted**
Date: 2026-12-23

## Context

M6 requires one line of commentary per ball, generated from ball data only, never blocking the live feed. Per-ball LLM calls at ~20 balls/min would need ~200 calls/10 min. Verified free-tier limits (Dec 2026): **Groq 10 RPM / 100 RPD**; Gemini Flash 5 RPM / 20 RPD; OpenRouter 20 RPM / 50 RPD. Per-ball live calls are impossible within the budget (and would exhaust the day's quota before the evaluation window ends).

## Decision

Use a **phrase-bank strategy**:

1. At startup, the LLM generates a rich library of commentary lines per ball type (one-time ~30–50 calls).
2. Each ball's commentary is **assembled locally from the bank** — ~zero API calls per ball, still AI-authored, per-ball lines, immune to rate limits.
3. Bounded live "flavor" per-over calls (≤ ~30/day) when quota allows.
4. Template lines ( any gap; a quota guard auto-falls back at ~80% usage.
5. Broadcast never waits on the LLM.

## Consequences

- Positive: per-ball commentary without exceeding free quota; AI never on the critical path; satisfies the "AI judgment / checked use" rubric via `ai_usage_log`.
- Negative / costs: commentary is bank-assembled (not fully unique per ball) — acceptable; a one-time startup cost.
- Risks: startup LLM call failure → fall back to the template bank.

## Alternatives considered

- **Per-ball live LLM calls** — rejected: ~200 calls/10min ≫ 10 RPM / 100 RPD.
- **Per-over batching alone** — rejected: still exceeds 100 RPD when running all day.
