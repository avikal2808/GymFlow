# GymFlow — Super Admin Frontend Handoff (Start Here)

**For:** Sumit.
**Welcome.** This is the single entry point for building the **GymFlow Super Admin console**. Read this first; it links to the other six documents and tells you exactly what exists, what to build, and the rules that keep you out of trouble.

---

## 1. Project overview

GymFlow is a **multi-tenant gym-management SaaS** for the Indian market. Gym owners primarily use WhatsApp; the web app provides visibility, review, search, corrections, CSV import/export and administration.

- **Backend:** Java 21 · Spring Boot · Spring Security · JPA · Flyway · PostgreSQL. Multi-tenant: a gym's `gym_id` is derived **only** from the verified JWT, never from a request body.
- **Frontend:** React 18 + TypeScript + Vite (already exists — see §3).
- **The Super Admin console** is a **platform-operator surface** that sits above all tenants: it lists gyms, manages subscriptions, reads the audit trail and monitors failed notifications. It is built on the backend's `/api/admin/**` API and is **entirely new frontend work** (no admin UI exists yet).

**Stage:** GymFlow is under active development with **no real customers**. Reasonable development-stage changes are acceptable, but **do not** perform careless destructive actions (especially anything touching the database).

---

## 2. Repository location and branch

| Item | Value |
|---|---|
| Git repo root | `c:\Users\avika\Downloads\backend` |
| Backend module | `c:\Users\avika\Downloads\backend\backend` (Spring Boot) |
| Frontend module | `c:\Users\avika\Downloads\backend\frontend` (Vite + React + TS) |
| Default branch | `main` (Render auto-deploys the backend from `main`) |
| Current HEAD | `4aa44d2` — Super Admin backend release (already pushed to `origin/main`) |
| Super Admin backend commit range | `3611070` → `4d27a96` → `4aa44d2` |

> The frontend lives at `frontend/` — **not** inside `backend/`. Every npm command runs from `c:\Users\avika\Downloads\backend\frontend`.

---

## 3. Existing frontend status

A **working frontend already exists.** Do **not** create a duplicate app, and do **not** rewrite it to a preferred architecture.

- **Stack:** Vite 6 · React 18.3 · TypeScript 5.6 (`strict`) · `react-router-dom` 6 · `lucide-react` · Vitest 2 + jsdom + Testing Library · plain CSS tokens (no Tailwind/CSS-in-JS/component library) · React Context + local state (no Redux/Zustand/React Query).
- **What exists:** gym-owner/staff app — login, dashboard, members, member profile, payments, WhatsApp, settings. Full route table in [`FRONTEND_PROJECT_OVERVIEW.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_PROJECT_OVERVIEW.md) §4.
- **What is reusable:** the HTTP client + token storage + refresh machinery (`src/api/client.ts`), the shared `authApi` (`src/api/endpoints.ts`), the shared envelope types (`src/types/api.ts`), the design tokens/utilities (`src/styles/`), the `AuthProvider`/`RequireAuth` pattern, the shell pattern (`src/components/AppShell.tsx`), the dialog pattern (`src/components/BottomSheet.tsx`), and the Vitest/jsdom setup.
- **What does NOT exist:** any `/api/admin/**` integration. The console is additive.
- **Known tech debt to fix as part of the work:** `UserRole` omits `SUPER_ADMIN`; `AuthResponse.gym`/`MeResponse.gym` are typed non-null (an admin's gym is `null`); the client's 401 refresh triggers on only `TOKEN_INVALID`/`UNAUTHENTICATED`.

---

## 4. Required reading order

1. **This document** (`SUMIT_FRONTEND_HANDOFF.md`).
2. [`FRONTEND_PROJECT_OVERVIEW.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_PROJECT_OVERVIEW.md) — what already exists and what to extend.
3. [`SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md) — the 9 screens, screen-by-screen.
4. [`SUPER_ADMIN_API_INTEGRATION.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/SUPER_ADMIN_API_INTEGRATION.md) — the exact API contract, DTOs, error codes.
5. [`FRONTEND_DESIGN_SYSTEM.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_DESIGN_SYSTEM.md) — dark theme, tokens, components.
6. [`FRONTEND_TASK_BREAKDOWN.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_TASK_BREAKDOWN.md) — the milestone plan.
7. [`FRONTEND_BACKEND_GAP_ANALYSIS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_BACKEND_GAP_ANALYSIS.md) — what the backend cannot do.
8. (Backend references, optional) [`SUPER_ADMIN_API_CONTRACT.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md), [`docs/PLATFORM_ADMIN_OPERATIONS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/PLATFORM_ADMIN_OPERATIONS.md).

---

## 5. Development environment setup

**Prerequisites:** Node.js (LTS) with npm; a running backend (local Spring Boot or a deployed URL); Docker only if you want the local PostgreSQL the backend needs.

**Frontend setup:**

```powershell
cd c:\Users\avika\Downloads\backend\frontend
npm install
Copy-Item .env.example .env      # then edit as needed
npm run dev                      # http://localhost:5173
```

**Backend (for local integration):** run the Spring Boot app from `c:\Users\avika\Downloads\backend\backend` (Maven wrapper `mvnw.cmd` — note `mvn` is not on PATH). It serves `http://localhost:8080`. Seed/bootstrap a `SUPER_ADMIN` account as described in the backend operations doc before testing admin login.

**Admin account:** the console requires an **existing, active `SUPER_ADMIN`** account. There is no self-registration and no admin-creation endpoint (gap analysis GAP-02/GAP-07). If you don't have one, coordinate with the backend owner (see §11).

---

## 6. Backend URL configuration

- One variable: **`VITE_API_BASE_URL`** in `frontend/.env` (see `frontend/.env.example`).
- `VITE_API_BASE_URL=http://localhost:8080` for local backend; point it at the deployed URL for remote.
- Only `VITE_`-prefixed vars reach the client. `.env` / `.env.local` are **gitignored** — never commit them, never commit secrets.
- The CORS allow-list is backend-side (`CORS_ORIGINS`); the default includes `http://localhost:5173`, so local dev works out of the box (gap analysis GAP-11).

---

## 7. Local development commands

Run from `frontend/`:

| Command | Purpose |
|---|---|
| `npm install` | install dependencies |
| `npm run dev` | Vite dev server on `5173` |
| `npm run build` | type-check (`tsc -b`) then production build to `dist/` |
| `npm run preview` | serve the built bundle |
| `npm run test` | run Vitest once |
| `npm run test:watch` | Vitest watch mode |

---

## 8. Implementation milestones

Follow [`FRONTEND_TASK_BREAKDOWN.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_TASK_BREAKDOWN.md) in order:

1. **Existing frontend audit & preparation** — confirm conventions; add dark tokens; fix `UserRole`/nullable `gym`.
2. **API client & authentication** — `adminApi`; extend the 401 handler for terminal admin codes.
3. **Login & protected routing** — admin login + `/admin/**` guard + `AdminShell`.
4. **Dashboard** — the 10 counters.
5. **Gym listing & details** — search/filter/paginate; detail view.
6. **Subscription management** — activate/suspend/reactivate/update.
7. **Audit logs** — read-only trail with filters.
8. **Notification monitoring** — global failures + per-gym history (+ deactivation action).
9. **Error handling & responsive polish** — unified code→UX; responsive/a11y.
10. **Testing & deployment** — test pass; deploy; smoke test.

**First task:** M1.1 (audit) then M1.2 (foundations) → M2.2 → M3.2. See §13.

---

## 9. Coding conventions

- **Reuse existing conventions; do not introduce a new stack.** No new HTTP client, no state library, no CSS framework, no component library.
- **TypeScript `strict`** — everything typed; admin DTOs hand-written in `src/types/admin.ts` mirroring the Java records (no codegen — the backend has no OpenAPI).
- **API access only via `apiRequest`** and the new `adminApi`; never `fetch` directly, never a second base URL.
- **Branch on `ApiError.code`, not message text**; every screen defines loading/empty/error states (design-system §6.9–6.11).
- **Style with the existing tokens/utility classes**, adding admin dark tokens in a scoped file; never overwrite the owner app's light-theme tokens.
- **Accessibility:** semantic elements, keyboard reachability, visible focus, labelled status (never colour-only), `prefers-reduced-motion` respected.
- **Formatting/helpers:** reuse `src/utils/format.ts` (`formatInr`, `formatDate`, `formatDateTime`, `formatPhone`).
- **Naming:** follow existing file/component conventions (`*Page.tsx`, PascalCase components, `*.test.tsx`).
- **No dead code, no speculative abstractions, no placeholder endpoints** in admin code.

---

## 10. Git workflow

- Work on a **feature branch** off `main` (e.g. `feat/super-admin-console`).
- **Never** force-push, never rewrite shared history, never commit `.env`/secrets.
- Keep commits focused and conventional (`feat(frontend): …`, `test(frontend): …`, `docs(frontend): …`).
- Do **not** touch `backend/` — this is frontend-only work (see §11).
- Before pushing: `npm run build` and `npm run test` must be green.
- Open a PR; describe screens delivered and link the acceptance evidence (screenshots + test output).

---

## 11. What must not be changed / how to coordinate backend changes

**Must not change:**

- Existing owner/staff screens, routes, light-theme tokens, or the existing HTTP client's owner behaviour (extend it, don't fork it).
- Any **backend** code, migration, config, or database data as part of this frontend work.
- The `main` branch history; the deployed backend.

**Coordinate, don't patch the backend.** If you need something the API does not provide (see [`FRONTEND_BACKEND_GAP_ANALYSIS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_BACKEND_GAP_ANALYSIS.md) §9), raise it as a **separate backend change request** — do not invent endpoints, mock a "live" feature, or work around authorization limits. Typical requests: an admin directory endpoint, a `gymName` field on audit rows, notification-type filters, sortable lists, an OpenAPI schema, or a CORS origin addition. If you genuinely need a `SUPER_ADMIN` account to test, ask the backend owner to provision one (or use the documented bootstrap/recovery config).

---

## 12. Definition of done

A screen is done when:

- It renders real backend data (no mocks) with **loading (skeleton), empty, and error** states.
- Every mutation has a **confirmation** (destructive actions) and a **success/failure toast**, and updates the view from the returned DTO.
- Errors are handled by `code` with the UX in API-guide §9; no raw JSON/stack.
- It is **responsive** (usable at 390 / 768 / 1280 px) and **accessible** (keyboard + contrast; design-system §7).
- It has **tests** covering happy path + representative errors, and `npm run build` + `npm run test` pass.
- It uses only endpoints in API-guide §8 and sends `gymId` only as the explicit path variable.

The whole console is done when the milestones pass and a post-deploy smoke test (login → dashboard → gyms → detail → audit → failures) succeeds.

---

## 13. Testing and deployment (quick start)

**Test:** `npm run test` (Vitest + jsdom + Testing Library). Setup at `src/test/setup.ts`; example suite at `src/test/app.test.tsx`. Mock `fetch`; assert method/path/query/body for API calls.

**Build:** `npm run build` → `dist/`.

**Deploy:** Vercel. `frontend/vercel.json` already rewrites all routes to `/index.html` (SPA routing), so `/admin/**` deep links resolve after deploy. Set `VITE_API_BASE_URL` in the deployment environment. Ensure the backend's `CORS_ORIGINS` includes the deployed origin (coordinate — gap analysis GAP-11).

**Smoke test after deploy:** login as a SUPER_ADMIN → Dashboard loads counters → Gym list search/filter/paginate → open a gym → run a subscription action → Audit Logs shows the new entry → Failed Notifications loads.

---

## 14. Recommended first task (for Sumit)

**Start with M1.1** (audit the existing app and confirm the conventions in §3) then **M1.2** (add `src/types/admin.ts`, widen `UserRole`, make `gym` nullable, add the dark admin tokens). Confirm `npm run build` and `npm run test` pass before writing any screen code. Then proceed to M2.2 (auth extension) and M3.2 (guard + shell).

If anything in these documents contradicts the actual code, **trust the code**, stop, and flag the discrepancy — the docs are a map, the code is the territory.
