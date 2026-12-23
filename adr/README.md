# Architecture Decision Records — Krikbuzz Live

ADRs capture **why** a decision was made so trade-offs stay auditable (a scored rubric in Round 2). The full Decision Log with dates/status lives in `plan.md` §2; these ADRs are the "why" narratives for the load-bearing calls.

## Index

| ADR | Decision | Status |
|---|---|---|
| [0001](0001-neon-postgres.md) | Neon Postgres over Render Postgres | Accepted |
| [0002](0002-llm-phrase-bank.md) | Phrase-bank commentary over per-ball LLM | Accepted |

## Template

Use this shape for new ADRs:

```markdown
# ADR-00XX: <title>

Status: Draft | Proposed | Accepted | Superseded by ADR-00YY
Date: YYYY-MM-DD

## Context
What forces/constraints led here (facts, verified limits, requirements).

## Decision
What we chose, and how it shows up in the code.

## Consequences
Positive: ...   Negative / costs: ...   Risks & mitigations: ...

## Alternatives considered
- X — why rejected.
- Y — why rejected.
```

Rules: one concern per ADR; keep to ~40–60 lines; mark superseded, never delete.
