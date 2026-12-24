# DESIGN — Krikbuzz Live UI Handoff

Revision: **2 — minimal** (24 Dec 2026, post-Phase-F UI pass).

## Direction

- **Concept:** "Reduce to the match." The score is the hero; everything else recedes to type, whitespace, and hairline rules.
- **Mood:** dark, calm, live-sports broadcast — not a dashboard, not a marketing page.
- **Anti-patterns this system forbids:** gradients, drop shadows, card-on-card, emoji icons, pill badges, glow, decorative borders, centered three-column feature blocks, purple/blue SaaS gradients.

## Tokens (see `styles.css` `:root`)

| Token | Value | Use |
|---|---|---|
| `--bg` | `#0a0d11` | page canvas |
| `--surface` | `#10141a` | inputs, answer block, badge |
| `--rule` | `#1e252d` | hairline dividers |
| `--rule-strong` | `#2a333d` | control borders |
| `--text` | `#eef2f6` | primary text |
| `--muted` | `#93a1af` | labels, meta |
| `--accent` | `#f2b623` | **reserved**: score digits, live dot, primary button, focus ring |
| `--good` / `--bad` | `#46c47a` / `#ee6a6a` | success / error only |
| `--font` | system stack | body + UI |
| `--numeric` | mono stack | all numbers (score, overs, RR, seq, points) — tabular-nums |

## Hierarchy

1. **Score** — 4.5rem, mono, tabular. The only element allowed to dominate.
2. **Section titles** — 0.8rem uppercase, letter-spaced, muted. Labels, never decoration.
3. **Body/feed** — 0.95rem, one weight, hairline separators.

## Layout

- Max width 1040px, centered; gutters grow at 1920, measure does not.
- Sections stack vertically, separated by hairline rules; 2-column grid ≥ 860px (feed side-by-side with predictions/chat/ask).
- No boxes around sections — whitespace and rules do the grouping.

## Motion (GSAP, `motion.js`)

All gated by `gsap.matchMedia("(prefers-reduced-motion: no-preference)")` — reduced-motion users get none.

| Moment | Animation |
|---|---|
| Page load | sections fade + rise, stagger 80ms |
| Live dot | opacity pulse 1.4s, yoyo |
| New ball in feed | fade + rise 10px, 400ms |
| New chat message | same, lighter |
| Score change | count-up 600ms, power1.out |

Rules: never animate `width/height/top/left`; transform/opacity only; clearProps after entrance; keep durations ≤ 600ms.

## Accessibility

- Contrast: text `#eef2f6` on `#0a0d11` ≈ 17:1; muted `#93a1af` ≈ 7:1 — both pass AA/AAA.
- Accent gold on dark passes AA for large text and controls.
- `:focus-visible` gold outline everywhere; `accent-color` on radios.
- `aria-live="polite"` on feed + chat; `role="alert"` on errors; `role="status"` on messages/badge.
- Keyboard: all controls reachable; buttons ≥ 44px tall.
- Reduced motion honored (above). No content hidden behind animation.

## Files

- `src/main/resources/static/styles.css` — tokens + layout (the only styling file)
- `src/main/resources/static/motion.js` — GSAP layer (no logic)
- `src/main/resources/static/index.html` — semantic structure (IDs are the API for `app.js`; do not rename them)
- `src/main/resources/static/app.js` — behavior only; never style or animate here
