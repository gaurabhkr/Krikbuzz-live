# Design — Krikbuzz Live (UI handoff)

> Bridges UI handoffs with tokens, accessibility targets, and layout guardrails. This is a living baseline; it grows as the frontend (Phase F) and UI polish loop land. Design floor per the `hallmark`/`taste-skill` skills.

## 1. Product surface

One mobile-first screen: **scoreboard** (top), **ball feed**, **predictions**, **leaderboard**, **chat**, **Ask narrowing match**, and **auth**. All states below must exist for every view.

## 2. States (mandatory, M7)

| State | Requirement |
|---|---|
| Loading | skeleton/spinner on fetch; never blank |
| Empty | e.g. no balls yet — clear empty state, not a dead screen |
| Error | friendly message + retry; never raw stack traces |

## 3. Layout & behaviour

- Mobile-first; single column; scoreboard pinned/fixed at top.
- Live feed appends with smooth insert; nothing jars/reflows the scoreboard.
- Predictions locked once the over starts — visual lock state, disabled controls.
- Chat: input + send; rate-limit feedback (disable + countdown).
- Keyboard: all actions reachable via Tab; focus order logical; visible focus ring.
- Screen-reader: semantic landmarks, `aria-live` for ball/commentary updates.

## 4. Token baseline (to grow)

- **Palette:** live/referee feel — deep ink background, high-contrast score text, accent for runs/wickets (exact hex finalized in the UI loop).
- **Type:** strong display numerals for scores; readable body size ≥ 15px; adequate line-height; scale with container.
- **Spacing/radius:** consistent 4px grid; small radius on live chips.
- **Motion:** calm, eased; respect `prefers-reduced-motion`.

## 5. Guardrails

- Never block the live feed with UI work; feed is the product.
- Every good-looking state must also be the *accessible* state — check with keyboard + screen-reader before calling it done.
- Keep WS payloads compact (Render free bandwidth 5 GB/mo) — no redundant fields in the UI contract.
