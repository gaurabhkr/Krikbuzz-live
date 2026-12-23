# Security — Krikbuzz Live

## 1. Reporting vulnerabilities

- Found a security issue? **Do not** open a public issue. Email the maintainer or open a private issue with:
  - Affected endpoint/area, steps to reproduce (incl. payloads), impact, suggested fix.
- We acknowledge within 3 business days and aim to patch before public disclosure.
- Scope: this repository and the deployed live service.

## 2. Security posture

### Authentication & identity
- Passwords hashed with **BCrypt** (never plaintext, never reversible).
- **JWT** signed with `JWT_SECRET` from env (never committed). Role claims inside the token.

### Authorization
- Roles `fan` / `admin` enforced **server-side** (`@PreAuthorize`). Admin-only `/simulate` is never protected by UI alone.

### Input validation
- Email format, password length, request body size caps (chat/question length).
- Uniform error contract `{"error":"message"}`; 400/401/403/404/409/422.

### Secrets
- `.env.example` committed; real `.env` never committed; `.gitignore` covers `.env`, `target/`, `node_modules/`.
- No secrets in git history — scrub before any push.

### Transport & config
- HTTPS via Render default; CORS restricted to the deployed origin.
- Rate limits on auth/chat; quotas on LLM calls.

### Data
- Only the `demo` match; no PII beyond name/email for auth; chat moderation blocks abuse (422, not persisted).

## 3. Threat notes

- Rate-limit abuse → per-user windows (auth, chat 5/10s).
- LLM prompt abuse → grounding + verification; AI never on critical path.
- Free-tier abuse → quota guard auto-falls back at ~80% usage.
