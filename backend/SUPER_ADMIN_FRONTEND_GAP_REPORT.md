# GymFlow — Super Admin Frontend Gap Report

**Purpose:** record every place where a requested Super Admin frontend capability is **not** fully backed by the existing backend, plus integration notes. Per the task rules, gaps are **documented, not worked around** — no backend change was made.
**Method:** verified by inspecting `web/AdminController.java`, `web/dto/AdminDtos.java`, the admin services, `web/AuthController.java`, `SecurityConfig`, `application.yml`, and the workspace tree (backend module under `backend/` and the existing React + TypeScript + Vite frontend under `frontend/`).

**Severity:** 🔴 blocker · 🟠 affects a requested feature · 🟡 minor / note.

---

## GAP-01 🟡 The existing frontend is the owner/staff app — the Super Admin console is an *additional* surface

- **Correction (verified):** a frontend project **does exist** in this Git repository, under `frontend/` — Vite 6 + React 18 + TypeScript 5.6 + `react-router-dom` 6, icons via `lucide-react`, tests via Vitest + jsdom + Testing Library. It is the **gym-owner/staff** application (login, dashboard, members, payments, WhatsApp, settings). It is **not** a Super Admin console and contains **no** `/api/admin/**` integration.
- **What is reusable (verified — see HANDOVER §7 "Reuse map"):** the HTTP client and token/refresh machinery (`frontend/src/api/client.ts`), the shared auth calls (`frontend/src/api/endpoints.ts` → `authApi`), the `PageResponse`/`ApiErrorResponse`/`AuthResponse` types (`frontend/src/types/api.ts`), the design-token system (`frontend/src/styles/tokens.css`) plus utility classes (`global.css`), the `AuthProvider` / `RequireAuth` route-guard pattern (`frontend/src/context/AuthContext.tsx`, `App.tsx`), the app-shell layout pattern (`frontend/src/components/AppShell.tsx`), and the Vitest/jsdom setup.
- **Impact:** the Super Admin console is **not greenfield** — it should be added to the existing app (a guarded `/admin` route tree) or built as a sibling app that reuses the same conventions. The "reuse the existing design system" requirement **is satisfiable**.
- **Residual small gaps (frontend-only, not blockers):** `UserRole` does not include `SUPER_ADMIN`; `AuthGym` is modelled non-null though an admin's `gym` is `null`; and the shared 401 interceptor auto-refreshes only on `TOKEN_INVALID`/`UNAUTHENTICATED`, whereas admin failures use `ACCOUNT_DISABLED`/`ACCOUNT_ROLE_CHANGED`/`TOKEN_REVOKED` (those must force re-login).
- **Recommended handling (no code):** extend the existing `frontend/` app — add an `adminApi` module, admin DTO types, and a guarded `/admin` route tree — reusing the client, tokens and design system above. No backend change is required.

## GAP-02 🟠 No API to list or read administrator accounts

- **Finding:** the only admin-account endpoint is `POST /api/admin/admins/{userId}/deactivate`. There is **no** `GET /api/admin/admins`, no admin search, and no admin detail. (Reflected in the API contract §7 "Not implemented" and the Stage 5 plan — no admin listing endpoint was approved.)
- **Impact:** the requested screen "List or display admin accounts only if supported by existing APIs" is **only partly** backed. A deactivation UI has **no data source**: the console cannot discover `userId` values.
- **Mitigating facts:** (a) the console *can* obtain its **own** id via `GET /api/auth/me` but must **not** deactivate itself; (b) audit rows of type `ADMIN_DEACTIVATED` contain `actorUserId`/`actorEmail` and the target id/email inside `details`, but that is a poor substitute for a directory.
- **Recommended handling (no code):** ship deactivation as an action reachable **only** when a `userId` is already known (e.g. an operator-entered id or a future directory). Do **not** build an admin list screen. Document the limitation in the console. If a directory is required, it is a **new backend endpoint** and therefore out of scope for this handover.

## GAP-03 🟠 No "recent activity" on the dashboard

- **Finding:** `GET /api/admin/dashboard` returns **only** the ten absolute counters; it has no recent-activity/event list. There is no general admin activity/feed endpoint.
- **Impact:** the requested dashboard item "Recent activity, only if supported by the actual API" is **not supported**.
- **Recommended handling (no code):** omit a recent-activity panel, or link to the **Audit History** screen (`GET /api/admin/audit`), which is the closest existing capability.

## GAP-04 🟡 Audit rows carry `gymId` but no `gymName`

- **Finding:** `AdminAuditEntry` exposes `gymId` (UUID, nullable) but **not** the gym name.
- **Impact:** an audit table cannot show a human-readable gym without an extra lookup; platform-level rows (`ADMIN_DEACTIVATED`) have `gymId = null`.
- **Recommended handling (no code):** resolve names client-side by joining `gymId` against the gym list/detail the user has already loaded, or display the UUID with a "view gym" link to `/gyms/{gymId}`. There is no batch name-resolution endpoint.

## GAP-05 🟡 Limited notification filters

- **Finding:** the global failures feed (`GET /api/admin/notifications/failures`) filters only by `gymId` and `since`. The per-gym history filters only by `status`. There is **no** filter by notification `type`, no `from`/`to` date range, and no search.
- **Impact:** requested "supported filters" are limited to the above.
- **Recommended handling (no code):** expose exactly the supported filters; do not add type/date-range controls.

## GAP-06 🟡 No user-selectable sorting on any admin list

- **Finding:** gym, audit and notification lists are all fixed to `createdAt desc`; no `sort`/`direction` parameter exists on any `/api/admin/**` list endpoint.
- **Impact:** if the UI design calls for sortable table columns, the backend cannot honour it.
- **Recommended handling (no code):** render **non-sortable** columns (or sort only the current page client-side, clearly labelled as such). Do not imply server-side sorting.

## GAP-07 🟠 Deactivation is irreversible; no create/promote/reactivate admin API

- **Finding:** there is **no** endpoint to create, promote, reactivate or recover an administrator. `POST /api/admin/admins/{userId}/deactivate` permanently disables the account (revokes refresh tokens and invalidates access tokens). Recovery/provisioning is an **out-of-band operator job** (see the Stage 5 plan / platform-admin docs), not a console action.
- **Impact:** the Admin Account Management screen can only **deactivate**; it cannot undo.
- **Recommended handling (no code):** the confirmation modal must state irreversibility explicitly and point to the out-of-band recovery process. This is an intentional security property, not a defect.

## GAP-08 🟡 No time-series or deltas on the dashboard

- **Finding:** the dashboard exposes absolute lifetime counters only (no per-period deltas, trends, or charts).
- **Impact:** trend/metric-over-time widgets are unsupported.
- **Recommended handling (no code):** show counters/stat cards only; no charts.

## GAP-09 🟡 No gym lookup by id in the list search

- **Finding:** `GET /api/admin/gyms?q=` searches name/owner name/city/email, but **not** gym id. There is no "get gym by id" list filter (the detail endpoint `GET /api/admin/gyms/{gymId}` does accept an id).
- **Impact:** to populate an audit `gymId` filter picker by typing an id, there is no server-side id search.
- **Recommended handling (no code):** source gym choices from the gym list (paginate/search) and store their ids; if an operator has a raw id, navigate directly to `/gyms/{gymId}`.

## GAP-10 🟡 `audit.details` is a JSON string, not an object

- **Finding:** the backend has no JSON mapping library on the compile classpath, so `details` is returned as a **serialized JSON string**.
- **Impact:** clients must `JSON.parse` it; it may be `null`.
- **Recommended handling (no code):** parse defensively (try/catch) and fall back to showing the raw string; never assume it is an object.

## GAP-11 🟡 CORS is localhost-only by default

- **Finding:** default `CORS_ORIGINS` = `http://localhost:5173,http://127.0.0.1:5173,http://localhost:3000`.
- **Impact:** a console served from any other origin will be blocked by CORS until the backend owner updates `CORS_ORIGINS`.
- **Recommended handling (no code):** run the dev server on one of the default origins, or request a backend deployment-config update. This is a backend configuration change and is **out of scope** for the frontend (and for this documentation task).

## GAP-12 🟡 No OpenAPI/Swagger

- **Finding:** Swagger/OpenAPI is disabled and there is no `springdoc` dependency.
- **Impact:** no machine-readable schema is available for codegen.
- **Recommended handling (no code):** use the DTO interfaces in HANDOVER §7.3 (verified against the Java records) and the mapping document as the schema source of truth.

---

## Summary

| ID | Severity | Topic | Blocks a requested feature? |
|---|---|---|---|
| GAP-01 | 🟡 | Existing frontend is the owner/staff app; Super Admin console is an added surface | No — reuse client/theme/router |
| GAP-02 | 🟠 | No admin list/read API | Yes — Admin Account Management list |
| GAP-03 | 🟠 | No dashboard recent activity | Yes — "recent activity" item |
| GAP-07 | 🟠 | Deactivation irreversible; no create/reactivate admin | Partly — recovery UX |
| GAP-04 | 🟡 | Audit rows lack gym name | No — workaround exists |
| GAP-05 | 🟡 | Limited notification filters | No — use supported filters |
| GAP-06 | 🟡 | No selectable sorting | No — render unsortable columns |
| GAP-08 | 🟡 | No dashboard trends/deltas | No — counters only |
| GAP-09 | 🟡 | No gym id search in list | No — use list search/direct nav |
| GAP-10 | 🟡 | `details` is a JSON string | No — parse defensively |
| GAP-11 | 🟡 | CORS localhost-only | No — configure origin |
| GAP-12 | 🟡 | No OpenAPI | No — use documented DTOs |

**No backend changes were made to close these gaps.** Any gap that requires new API surface (notably GAP-02 and GAP-03) must go through a separate approval; it is outside this handover and outside Stage 5 boundaries.
