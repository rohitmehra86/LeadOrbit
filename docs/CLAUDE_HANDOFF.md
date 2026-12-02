# LeadOrbit — Claude AI handoff (prompt + MCP setup)

Give your friend **two things**:
1. The **system / project prompt** below (paste into Claude Project instructions, or the first message of a Claude Code / Claude Desktop chat).
2. The **MCP setup** section so Claude can talk to GitHub, Supabase, and Render.

Do **not** paste live secrets into Claude. Share secrets via Render / Supabase / Meta dashboards, or a password manager.

---

## 1) Copy-paste project prompt for Claude

```text
You are helping continue development of LeadOrbit — a multi-tenant real estate marketing + lead capture + CRM SaaS.

# Product
LeadOrbit helps builders/agents: Meta ads → property landing pages → Instant Form / web form leads → CRM pipeline.
Live staging URL: https://leadorbit-tsaf.onrender.com
Public landing pages: https://leadorbit-tsaf.onrender.com/p/{orgId}/{slug}
Example: /p/bcbdbe7a-2b3d-46da-b859-ad27135a8dd5/flat-by-vrs-rajpura-leads

# Repositories (IMPORTANT)
- Canonical deploy source for Render: GitHub `rohitmehra86/LeadOrbit` branch `main`
- Cursor Origin remote may also exist; always sync critical fixes to GitHub `main` or Render will build stale code
- Prefer working on `main` unless asked for a feature branch

# Stack
- Frontend: Next.js 16 (App Router) + TypeScript + Tailwind in `frontend/`
- Backend: Java 21 + Spring Boot 3.4.5 in `backend/`
- DB: Supabase PostgreSQL project ref `kqmuxocbmtydkxdvmypy`
  URL: https://kqmuxocbmtydkxdvmypy.supabase.co
  Migrations: `database/supabase/migrations/`
- Deploy: Render Docker from **repo root** `Dockerfile` (combined image)
  - Next.js listens on `$PORT` (public)
  - Spring Boot on 8081 internally
  - Next rewrites `/api-proxy/*`, `/api/v1/*`, `/livez`, `/actuator/*` → Spring
- Blueprint: `render.yaml` (service name historically `leadorbit-tsaf`)

# Local run
Backend (H2):
  cd backend && mvn spring-boot:run   # http://127.0.0.1:43127
Frontend:
  cd frontend && npm install && npm run dev   # http://127.0.0.1:34127
Tests:
  cd backend && mvn test
  cd frontend && npm run typecheck && npm run build

# Architecture rules
- Tenant isolation by `org_id` on every SaaS table / API
- JWT auth with `jti` session tracking (`lo_sessions`); logout / password-reset revoke sessions
- RBAC roles: OWNER, ADMIN, MANAGER, AGENT (`OrgRole` + `OrgAccessService`)
- Meta tokens encrypted at rest AES-GCM (`TokenCrypto`, prefix `enc:v1:`) — needs `TOKEN_ENCRYPTION_KEY`
- Public landing is now Next: `frontend/src/app/p/[orgId]/[slug]/page.tsx`
  backed by `GET /api/v1/public/pages/{orgId}/{slug}` and
  `POST /api/v1/public/forms/{orgId}/submit`
- Legacy Thymeleaf still exists on Spring (`/app/**`, `/p/**`) during cutover
- `API_AUTH_REQUIRED` is still `false` on Render for legacy cutover — set `true` before commercial launch
- Docker Maven build MUST use `bash -euo pipefail` (dash `/bin/sh` cannot `set -o pipefail`)

# Key env vars (Render dashboard — do not invent values)
Required for staging DB:
  SPRING_PROFILES_ACTIVE=supabase
  DATABASE_URL=jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres?sslmode=require&prepareThreshold=0
  DATABASE_USERNAME=postgres.kqmuxocbmtydkxdvmypy
  DATABASE_PASSWORD=<Supabase DB password>
  JWT_SECRET=<>=32 chars>
  APP_URL=https://leadorbit-tsaf.onrender.com
  FRONTEND_URL=https://leadorbit-tsaf.onrender.com
  CORS_ALLOWED_ORIGINS=https://leadorbit-tsaf.onrender.com
  NEXT_PUBLIC_API_BASE_URL=/api-proxy   # same-origin proxy in combined image

Meta:
  META_ADS_DEMO_MODE=true (default) — local Connect Meta works without app secrets (demo assets)
  Real OAuth: META_ADS_APP_ID / META_ADS_APP_SECRET / META_ADS_LOGIN_CONFIG_ID
  META_ADS_OAUTH_REDIRECT_URI=https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback
  META_WEBHOOK_VERIFY_TOKEN
  When real APP_ID+SECRET are set, demo auto-disables

Optional / production-hardening:
  TOKEN_ENCRYPTION_KEY
  RESEND_API_KEY, EMAIL_FROM
  RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, RAZORPAY_WEBHOOK_SECRET
  STRIPE_SECRET_KEY, STRIPE_WEBHOOK_SECRET
  SUPABASE_ANON_KEY, SUPABASE_SERVICE_ROLE_KEY, SUPABASE_STORAGE_BUCKET=leadorbit-media
  OPENAI_API_KEY

# Features already implemented (verify before redoing)
- Security: TokenCrypto, sessions/jti, RBAC, tenant isolation tests
- Email: Resend for verify / reset / invite
- Billing: Razorpay + Stripe checkout + signed webhooks + QuotaService
- Meta: OAuth, asset pick (ad accounts/pages/pixels/forms), Instant Form webhook HMAC + idempotency, Insights, token refresh
- Media: Supabase Storage upload API
- Landing: Next public `/p/{orgId}/{slug}` (fixed previous Next 404 vs Thymeleaf-only)

# Known gaps / not launch-ready
- Live Meta / Razorpay / Stripe / Resend credentials may be missing on Render
- Full customer E2E journey not sandbox-verified
- Force API_AUTH_REQUIRED=true + retire Thymeleaf
- WhatsApp / durable notification workers incomplete
- See docs/PRODUCT_READINESS.md, docs/GAPS.md, docs/DEPLOY_RENDER.md, docs/SECURITY.md

# Recent production bugs fixed (do not regress)
1. Meta OAuth returned to http://127.0.0.1:34127 — frontend-url must prefer FRONTEND_URL then APP_URL
2. Pixel / Instant Form dropdowns empty until adAccountId / pageId selected — fetch assets dynamically
3. Render Docker Maven compile failures when GitHub lagged Origin — keep GitHub main in sync
4. `set -o pipefail` under /bin/sh exit 2 — use bash in Dockerfile
5. `/p/...` 404 on combined Next+Spring image — Next route + public page API

# How you should work
1. Read existing code/docs before inventing new architecture
2. Prefer small, production-safe fixes; keep Origin + GitHub main synced when deploy-critical
3. After Docker/backend changes, ensure `mvn test` / package and frontend typecheck pass
4. Never commit secrets. Never disable webhook signature checks
5. When debugging Render: check GitHub main SHA, Dockerfile at repo root, env vars, `/api/v1/health`, and build logs
6. Use MCP tools (GitHub / Supabase / Render) when available instead of guessing deploy/DB state

# First tasks you may be asked
- Help configure Render env + redeploy
- Debug Meta OAuth / webhooks / landing pages
- Apply or review Supabase migrations
- Finish launch checklist (secrets, API_AUTH_REQUIRED=true, E2E)
```

---

## 2) MCP configuration (GitHub + Supabase + Render)

Configure these in **Claude Desktop** (Customize → Connectors / MCP) or **Claude Code** (CLI). Restart Claude after edits.

### A) GitHub MCP

**Claude Desktop (preferred):** Customize → Connectors → add **GitHub** → sign in with OAuth (local connector) or use GitHub’s hosted MCP.

**Claude Code:**

```bash
claude mcp add --transport http github https://api.githubcopilot.com/mcp/
# then: claude /mcp  → authenticate GitHub
```

Or local stdio with a fine-grained PAT (repo + contents + PRs as needed):

```json
{
  "mcpServers": {
    "github": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-github"],
      "env": {
        "GITHUB_PERSONAL_ACCESS_TOKEN": "ghp_YOUR_TOKEN"
      }
    }
  }
}
```

Claude Desktop config file paths:
- macOS: `~/Library/Application Support/Claude/claude_desktop_config.json`
- Windows: `%APPDATA%\Claude\claude_desktop_config.json`

Ask Claude after connect: `Show the latest commits on rohitmehra86/LeadOrbit main`

---

### B) Supabase MCP

Hosted endpoint: `https://mcp.supabase.com/mcp`

**Scoped to this project (recommended):**

```
https://mcp.supabase.com/mcp?project_ref=kqmuxocbmtydkxdvmypy
```

Read-only while exploring (safer):

```
https://mcp.supabase.com/mcp?project_ref=kqmuxocbmtydkxdvmypy&read_only=true
```

**Claude Code:**

```bash
claude mcp add --scope project --transport http supabase \
  "https://mcp.supabase.com/mcp?project_ref=kqmuxocbmtydkxdvmypy"
# then: claude /mcp → Authenticate (browser OAuth)
```

**Claude Desktop:** Customize → Connectors → Add custom connector → paste the URL above → complete OAuth.

Ask Claude after connect:
`List tables in project kqmuxocbmtydkxdvmypy and confirm lo_landing_pages, lo_sessions exist`

---

### C) Render MCP

Hosted endpoint: `https://mcp.render.com/mcp`

**Claude Desktop (easiest):** Customize → Connectors → search **Render** → Connect → OAuth.

**Claude Code plugin:**

```text
/plugin install render@claude-plugins-official
/reload-plugins
```

**Claude Code API key:**

```bash
claude mcp add --transport http render https://mcp.render.com/mcp \
  --header "Authorization: Bearer YOUR_RENDER_API_KEY"
```

**Claude Desktop API key** (in `claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "render": {
      "command": "npx",
      "args": [
        "mcp-remote",
        "https://mcp.render.com/mcp",
        "--header",
        "Authorization: Bearer ${RENDER_API_KEY}"
      ],
      "env": {
        "RENDER_API_KEY": "rnd_YOUR_KEY"
      }
    }
  }
}
```

Create the API key: Render → Account Settings → API Keys (limit to the workspace that owns `leadorbit-tsaf`).

First prompt after connect:

```text
Set my Render workspace to <WORKSPACE_NAME>.
List services. Show latest deploy status and recent error logs for leadorbit-tsaf.
```

---

### Combined Claude Desktop example

Merge into one config (OAuth connectors can also be added via UI instead of JSON):

```json
{
  "mcpServers": {
    "github": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-github"],
      "env": {
        "GITHUB_PERSONAL_ACCESS_TOKEN": "ghp_YOUR_TOKEN"
      }
    },
    "supabase": {
      "command": "npx",
      "args": [
        "mcp-remote",
        "https://mcp.supabase.com/mcp?project_ref=kqmuxocbmtydkxdvmypy"
      ]
    },
    "render": {
      "command": "npx",
      "args": [
        "mcp-remote",
        "https://mcp.render.com/mcp",
        "--header",
        "Authorization: Bearer ${RENDER_API_KEY}"
      ],
      "env": {
        "RENDER_API_KEY": "rnd_YOUR_KEY"
      }
    }
  }
}
```

For Supabase hosted OAuth, prefer Claude Desktop **Connectors** UI over stuffing tokens.

---

## 3) Access checklist to give your friend

| Access | Why |
|--------|-----|
| GitHub repo `rohitmehra86/LeadOrbit` (write) | Code + Render auto-deploy |
| Render workspace with `leadorbit-tsaf` | Env vars, deploys, logs |
| Supabase project `kqmuxocbmtydkxdvmypy` | DB, migrations, storage |
| Meta app (Ads / Login / webhooks) | OAuth + Instant Forms |
| Optional: Resend, Razorpay, Stripe, OpenAI | Email / billing / AI |

---

## 4) Quick verify commands for Claude

```text
1) GitHub: latest commit on main and whether Dockerfile uses bash -euo pipefail
2) Render: latest deploy of leadorbit-tsaf — success? build/runtime logs?
3) Health: https://leadorbit-tsaf.onrender.com/api/v1/health
4) Supabase: list lo_* tables; sample published landing pages
5) Open a published /p/{orgId}/{slug} URL and confirm Next form loads (not 404)
```
