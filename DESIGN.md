# DESIGN — Krikbuzz Live UI Handoff

Revision: **6 — code + AI, Filllo-lean + charts** (27 Dec 2026, chart expansion).

## Direction

- **Concept:** "Reduce to the match" — now on surfaced, rounded cards (Filllo-inspired) over a neutral code-editor dark base. The score is the hero, the feed color-codes each ball at a glance.
- **Mood:** live-sports broadcast meets a developer console: dark, calm, precise, but friendlier — rounded cards, soft elevation, one accent signal plus semantic ball colors.
- **Anti-patterns this system forbids:** hard gradients on cards, glow, emoji icons, decorative borders, centered three-column feature blocks, purple/blue SaaS gradients. One restrained radial wash on the hero card is the only gradient allowed.

## Tokens (see `styles.css` `:root`)

| Token | Value | Use |
|---|---|---|
| `--bg` | `#0c0f13` | page canvas (neutral, no blue cast) |
| `--surface` | `#141920` | inputs, answer block, badge |
| `--rule` | `#1f252d` | hairline dividers |
| `--rule-strong` | `#2e3740` | control borders |
| `--text` | `#e6edf3` | primary text |
| `--muted` | `#8b949e` | labels, meta |
| `--accent` | `#5aa2ff` | **reserved**: score digits, live dot, primary button, focus ring |
| `--good` / `--bad` | `#46c47a` / `#f08888` | success / error only |
| `--aqua` | `#36d6c3` | boundary fours in the feed + chart segments |
| `--gold` | `#ffc23d` | sixes in the feed + chart segments |
| `--red` | `#ff4a3d` | wickets in the feed + chart markers |
| `--radius` / `--radius-lg` | `10px` / `18px` | controls / cards |
| `--shadow` | `0 12px 32px rgba(0,0,0,.35)` | card elevation |
| `--font` | Inter (+ system fallback) | body + UI |
| `--numeric` | JetBrains Mono (+ mono fallback) | all numbers (score, overs, RR, seq, points) — tabular-nums |

## Hierarchy

1. **Score** — 4.5rem, mono, tabular, on a hero card with a subtle accent wash. The only element allowed to dominate.
2. **Section titles** — 0.85rem, 500, sentence case, untracked, muted. Labels, never decoration.
3. **Body/feed** — 0.95rem, one weight, hairline separators inside their card; ball outcome color-codes the `ball-seq` marker (dot muted · four aqua · six gold · wicket red · extra accent).

## Layout

- Max width 1040px, centered; gutters grow at 1920, measure does not.
- Sections stack vertically, separated by hairline rules; 2-column grid ≥ 860px (feed side-by-side with predictions/chat/ask).
- No boxes around sections — whitespace and rules do the grouping.

## Charts (inline SVG, no chart library)

Placed in a full-width "Match charts" card between the hero score and the 2-column grid; two panels side by side ≥ 860px, stacked below. Data: `GET /api/matches/{id}/charts?innings=` (aggregated from the DB in `ChartService`, so charts are not clipped by replay cap).

- **Runs per over (Manhattan)** — 20 fixed over slots so the shape is stable as the match grows. Each bar stacks other runs (accent), fours (aqua), sixes (gold); a red dot above the bar marks an over with a wicket. The current over is brighter (`--accent-strong`). Y axis 3 ticks (0 / mid / max); X labels thin out to 1, 5, 10, 15, 20 on narrow widths.
- **Run worm** — cumulative runs by over: accent line, flat 10% accent fill under it, dots per over, last dot emphasized. Fixed 20-over X axis; Y ceiling snaps to multiples of 6 (min 12).
- **Sizing** — SVG rendered at the container's pixel width and re-rendered on resize (debounced, no animation). No text scaling distortion.
- **Accessibility** — each chart body is `role="img"` with a live `aria-label` summary (best over; total after N overs; required rate; batter/bowler summaries); sr-only tables carry the underlying data (`chartsTable` per-over; `battersTable`; `bowlersTable`).
- **Live** — refreshed on every ball (piggybacks `refreshScoreboard`), stale responses dropped by sequence guard + innings check.

Additional panels (all from the same `/charts` response):

- **Current vs required RR** — two horizontal baseline lines: current RR (accent solid), required RR (gold dashed, only when a target exists, i.e. innings ≥ 2). Footer note: target, projected score, balls remaining. Single 3-tick axis.
- **Batter run breakdown** — horizontal stacked bars per batter (top 6 by runs): dots (rule-strong), 1s (muted), 2s–3s (violet `#c58bff`), 4s (aqua), 6s (gold). Row label shows `name runs (balls)`. Width segments are proportional to share of balls faced.
- **Bowler economy by over** — per bowler (top 4 by wickets), a lane of small vertical bars, one per over bowled, height = runs conceded that over; bars turn red and get a `W` marker when the over contained a wicket. Axis labels overs actually bowled (not fixed 20).

## Motion (GSAP, `motion.js`)

All gated by `gsap.matchMedia("(prefers-reduced-motion: no-preference)")` — reduced-motion users get none.

| Moment | Animation |
|---|---|
| Page load | sections fade + rise, stagger 80ms |
| Live dot | opacity pulse 1.4s, yoyo |
| New ball in feed | fade + rise 10px, 400ms |
| New chat message | same, lighter |
| Score change | count-up 600ms, power1.out |
| Charts first render / innings change | bars grow from baseline (scaleY, 450ms, 18ms stagger); worm line draws via stroke-dashoffset 900ms; area fades in |
| New over begins | only the new Manhattan bar grows + last worm dot pops (400ms) |
| Same-over update | no chart animation — bars already at final geometry |
| Charts while reduced motion | hook is a no-op; final SVG shown immediately |
| New chart panels first render | RR lines fade in; batter segments + bowler bars grow (scaleY, 400ms, 20ms stagger) |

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
- `src/main/resources/static/index.html` — semantic structure (IDs are the API for `app.js`; do not rename them); loads Inter + JetBrains Mono
- `src/main/resources/static/app.js` — behavior + chart SVG rendering (no styling, no animation; animations delegated to `window.KrikMotion.charts` in `motion.js`)
