# Frontend ↔ Backend Gap Analysis (Super Admin)

**Audience:** Sumit.
**Purpose:** compare the **required** Super Admin frontend capabilities with the **actual** backend API, classify each requirement, and state the safe handling. Nothing here is silently worked around; anything needing a backend change is called out for separate approval.

**Method:** produced by inspecting the real sources — [`AdminController.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/AdminController.java), [`AdminDtos.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/AdminDtos.java), `AdminGymService` / `AdminAuditQueryService` / `AdminNotificationQueryService` / `AdminAccountService` / `SubscriptionLifecycleService`, [`SecurityConfig.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/security/SecurityConfig.java), `AdminAccessGuard.java`, `AdminPagination.java`, and the frontend under `frontend/`. **No backend code was changed.**

**Classification:**

- **AVAILABLE** — fully backed by an existing endpoint; build as specified.
- **PARTIALLY AVAILABLE** — backed but with a limitation (filter/sort/field); build within the limitation.
- **NOT AVAILABLE** — no endpoint/field; do **not** build (or build a documented placeholder).
- **BLOCKED** — cannot be delivered safely without a backend change or an operational action.

**Severity:** 🔴 blocker · 🟠 affects a requested feature · 🟡 minor/note.

---

## 1. Screen-by-screen classification

| Screen / requirement | Status | Backing / gap |
|---|---|---|
| Super Admin login | **AVAILABLE** | `POST /api/auth/login` + `GET /api/auth/me`. Requires a `SUPER_ADMIN` account to exist (see §4 BLOCKED-adjacent ops note). |
| Admin dashboard counters | **AVAILABLE** | `GET /api/admin/dashboard` (10 counters). |
| Dashboard “recent activity” / trends / charts | **NOT AVAILABLE** | No feed/trend endpoint. 🔴 GAP-03/GAP-08 |
| Gym listing (search/filter/paginate) | **AVAILABLE** | `GET /api/admin/gyms` (`q`, `status`, `tier`, page/size). |
| Gym listing sortable columns | **NOT AVAILABLE** | Server fixed `createdAt desc`; no `sort`. 🟡 GAP-06 |
| Gym listing search by gym id | **NOT AVAILABLE** | `q` covers name/owner/city/email only. 🟡 GAP-09 |
| Gym details | **AVAILABLE** | `GET /api/admin/gyms/{gymId}`. |
| Gym details — human gym name on audit rows | **PARTIALLY AVAILABLE** | Audit rows carry `gymId` only, no `gymName`. 🟡 GAP-04 |
| Subscription: activate / suspend / reactivate | **AVAILABLE** | Three POST endpoints; lifecycle rules enforced server-side. |
| Subscription: update status/tier/grace | **AVAILABLE** | `PATCH /api/admin/gyms/{gymId}/subscription`. |
| Audit logs (read + filters) | **AVAILABLE** | `GET /api/admin/audit` (`gymId`, `action`, `from`, `to`). |
| Audit `details` as structured object | **PARTIALLY AVAILABLE** | Returned as a JSON **string** (`details: string \| null`). 🟡 GAP-10 |
| Failed notifications (global) | **AVAILABLE** | `GET /api/admin/notifications/failures` (`gymId`, `since`). |
| Failed notifications — filter by type/date range/search | **NOT AVAILABLE** | Only `gymId` + `since`. 🟡 GAP-05 |
| Gym notification history (per gym) | **AVAILABLE** | `GET /api/admin/gyms/{gymId}/notifications` (`status`). |
| Admin deactivation action | **PARTIALLY AVAILABLE** | `POST /api/admin/admins/{userId}/deactivate` works, but there is **no** data source for `userId`. 🟠 GAP-02 |
| Admin directory (list/read/search admins) | **NOT AVAILABLE** | No `GET /api/admin/admins`. 🔴 GAP-02 |
| Create / promote / reactivate / recover admin | **NOT AVAILABLE** | No such endpoint; deactivation is irreversible via API. 🟠 GAP-07 |
| Admin deactivation undo in-console | **BLOCKED** | Recovery is an out-of-band operator job. 🟠 GAP-07 |

---

## 2. Missing backend endpoints

These do **not** exist and must **not** be faked. If any is required, raise it for separate backend approval.

| Wanted | Missing endpoint | Impact | Safe now |
|---|---|---|---|
| Admin directory / picker | `GET /api/admin/admins` (+ detail/search) | Deactivation has no data source; deactivation UI can only be reached with an operator-known `userId`. | Show a manual "enter admin user id" action; compare with `GET /api/auth/me` `user.id`. |
| Admin reactivation/recovery | e.g. `POST /api/admin/admins/{id}/reactivate` | Deactivation is permanent via API. | Surface irreversibility; point to the operator recovery process. |
| Dashboard recent activity | `GET /api/admin/activity` | No feed. | Link to Audit Logs instead. |
| Batch gym-name resolution | e.g. `GET /api/admin/gyms?ids=` | Audit table can't label gyms cheaply. | Resolve names from already-loaded gym list/detail; else show the UUID with a "view gym" link. |

**No backend changes were made to close these gaps.**

---

## 3. Missing / limited response fields

| Field / need | Status | Detail | Safe handling |
|---|---|---|---|
| `gymName` on audit rows | Missing | `AdminAuditEntry` has `gymId` (nullable) only. | Client-side join with a loaded gym list; `null` → platform-level row. |
| `details` on audit rows | Partial | JSON **string**, not object; may be `null`. | `JSON.parse` in try/catch; fall back to raw string. |
| `delta`/trend fields on dashboard | Missing | Absolute counters only. | No delta widgets/charts. |
| `gym.name` on failures feed | Present | `AdminNotificationEntry.gymName` is enriched. | Use directly. |
| `owner email` etc. on gym detail | Present | `AdminGymOwner` has `email`. | Use directly. |
| Notification `cost`/timestamps | Present, nullable | `cost`, `sentAt`, `deliveredAt`, `readAt`, `providerMessageId` may be `null`. | Render "—" for nulls. |

---

## 4. Unsupported filters and sorting

| List | Supported filters | Unsupported (do not build) | Sorting |
|---|---|---|---|
| `GET /api/admin/gyms` | `q`, `status`, `tier` | search by gym id | fixed `createdAt desc` |
| `GET /api/admin/audit` | `gymId`, `action`, `from`, `to` | free-text search | fixed `createdAt desc` |
| `GET /api/admin/notifications/failures` | `gymId`, `since` | `type`, `from`/`to`, search | fixed `createdAt desc` |
| `GET /api/admin/gyms/{id}/notifications` | `status` | `type`, date range, search | fixed `createdAt desc` |

Rendering sortable headers or unsupported filter controls would be misleading. If column sorting is desired, it may be applied **client-side to the current page only**, clearly labelled — never presented as server sorting.

---

## 5. Authentication limitations

| Topic | Finding | Handling |
|---|---|---|
| Admin token has no `gid` | A `SUPER_ADMIN` token is rejected by all owner/staff endpoints. | The console calls **only** `/api/admin/**` and `/api/auth/**`. |
| Per-request re-check (`AdminAccessGuard`) | Account deleted/disabled/demoted or token revoked → next request fails. | Force re-login on `UNAUTHENTICATED`/`ACCOUNT_DISABLED`/`ACCOUNT_ROLE_CHANGED`/`TOKEN_REVOKED`. |
| Refresh trigger narrow | Existing client auto-refreshes only on `TOKEN_INVALID`/`UNAUTHENTICATED`. | Extend to force re-login on the terminal admin codes (do not refresh-loop). |
| Transient auth backend error | `503 AUTH_UNAVAILABLE`. | Retry toast; **do not** log out. |
| Non-admin login | `AuthResponse.gym` is `null` for an admin. | Require `user.role === 'SUPER_ADMIN'`; handle nullable `gym`. |
| Token storage | `localStorage` (existing convention). | Keep as-is; XSS-readable is an accepted stage trade-off. |

**Do not** work around any authorization limitation (e.g. by attempting owner endpoints with an admin token, or by hiding an action the backend will reject). The backend is the authority.

---

## 6. CORS requirements

- **Finding:** the backend allows origins from `gymflow.cors.allowed-origins`; defaults are `http://localhost:5173`, `http://127.0.0.1:5173`, `http://localhost:3000`. Allowed headers include `Authorization`, `Content-Type`, `X-Request-Id`, `X-Internal-Api-Key`.
- **Impact (🟡 GAP-11):** a console served from any other origin (e.g. a Vercel preview URL or a custom domain) is blocked until `CORS_ORIGINS` is updated.
- **Status:** **BLOCKED for non-default origins** — this is a backend **deployment configuration** action, **out of scope** for frontend work and for this documentation task.
- **Handling now:** run the dev server on a default origin (`localhost:5173`) so local integration works. For production/preview, request the backend owner add the deployed origin to `CORS_ORIGINS`.

---

## 7. Pagination limitations

- Shared `PageResponse<T>`: `content, page, size, totalElements, totalPages, first, last`; **zero-based** page; default size **20**; **max size 100**.
- Over-limit/invalid: `400 INVALID_PAGE_SIZE`; negative page: `400 INVALID_PAGE`.
- No cursor pagination and no server-side page jumps beyond `page`/`size`.
- **Handling:** drive the UI from `first`/`last`/`totalPages`; cap the page-size selector at 100; clamp and retry on `INVALID_PAGE*`.
- The **owners list on gym details is not paginated** (small, name-sorted). The per-gym notification list **is** paginated.

---

## 8. Safe frontend workarounds (no backend change)

These are acceptable and do not mask a security/authorization limitation:

1. **Audit gym name** — join `gymId` against gyms already loaded in the session; else show the UUID with a link to `/admin/gyms/{gymId}`.
2. **Audit `details`** — parse defensively; show a formatted key/value list when parseable, otherwise the raw string.
3. **Deactivation entry point** — an action reachable only when a `userId` is already known; block self-deactivation with `GET /api/auth/me` `user.id`.
4. **Dashboard “activity”** — link to Audit Logs instead of a non-existent feed.
5. **Notifications “recent”** — sort within the current page client-side only if necessary, labelled as such; otherwise rely on the server's `createdAt desc`.
6. **Gym id handoff** — because `q` can't search ids, source gym choices from the list and carry their ids; direct-navigate for raw ids.

None of these change authorization behaviour or bypass any endpoint.

---

## 9. Backend changes required before implementation

**None are required to build the seven screens as documented** — all primary read screens and all mutations in the API guide §8 exist. The following would be **new backend work**, only if the product wants the corresponding capabilities:

| Would enable | Proposed backend change | Notes |
|---|---|---|
| Admin directory + safe deactivation UX | `GET /api/admin/admins` (list/search/detail) | Security-sensitive; needs approval. |
| Admin recovery | reactivate/recover admin endpoint | Currently out-of-band by design. |
| Richer audit table | add `gymName` to `AdminAuditEntry` | Small enrichment. |
| Dashboard trends | per-period counters/feed endpoint | New aggregate queries. |
| Richer notification filters | `type`, `from`/`to` on failures feed | New query params. |
| Sortable lists | `sort`/`direction` params | Touches pagination contract. |
| Codegen | enable OpenAPI/springdoc | Currently disabled; no `springdoc` dependency. |

**Do not implement any of the above as part of the frontend handover.** Each is a separate, approved backend change.

---

## 10. Summary table

| # | Item | Status | Severity |
|---|---|---|---|
| 1 | Login / auth | AVAILABLE | — |
| 2 | Dashboard counters | AVAILABLE | — |
| 3 | Dashboard trends/activity | NOT AVAILABLE | 🔴 |
| 4 | Gym listing | AVAILABLE | — |
| 5 | Gym list sorting / id-search | NOT AVAILABLE | 🟡 |
| 6 | Gym details | AVAILABLE | — |
| 7 | Audit logs | AVAILABLE | — |
| 8 | Audit `gymName` | PARTIALLY AVAILABLE | 🟡 |
| 9 | Audit `details` object | PARTIALLY AVAILABLE | 🟡 |
| 10 | Subscription management | AVAILABLE | — |
| 11 | Failed notifications | AVAILABLE | — |
| 12 | Failure filters (type/date/search) | NOT AVAILABLE | 🟡 |
| 13 | Gym notification history | AVAILABLE | — |
| 14 | Admin list/read | NOT AVAILABLE | 🔴 |
| 15 | Admin deactivation | PARTIALLY AVAILABLE | 🟠 |
| 16 | Admin recovery | BLOCKED (out-of-band) | 🟠 |
| 17 | Non-default-origin CORS | BLOCKED (ops/config) | 🟡 |

**Bottom line:** every screen in `SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md` can be built against the existing API **as documented**. The only things that cannot are the admin directory, dashboard trends, and richer list filters/sorting — all explicitly flagged, none worked around.
