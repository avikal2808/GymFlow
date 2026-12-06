# Super Admin Frontend — Implementation Specification

**Audience:** Sumit.
**Purpose:** a complete, screen-by-screen build specification for the GymFlow Super Admin console, backed **only** by endpoints that exist in the backend today.
**Rule:** do not build a screen or action for backend functionality that does not exist. Unsupported items are flagged explicitly and detailed in `FRONTEND_BACKEND_GAP_ANALYSIS.md`.

Endpoint payloads, DTO shapes and error codes referenced here are documented precisely in `SUPER_ADMIN_API_INTEGRATION.md` and were verified against `backend/src/main/java/com/gymflow/backend/web/AdminController.java`, `web/dto/AdminDtos.java` and the admin services.

---

## 0. Global conventions

- **API base:** `import.meta.env.VITE_API_BASE_URL` (default `http://localhost:8080`); admin base path `/api/admin`, auth base path `/api/auth`.
- **Auth:** every admin call sends `Authorization: Bearer <accessToken>` for an **active SUPER_ADMIN**.
- **Envelopes:** errors → `ApiErrorResponse` `{ timestamp, status, code, message, path, requestId, details[] }`; lists → `PageResponse<T>` `{ content, page, size, totalElements, totalPages, first, last }`.
- **Pagination:** `page=0` based, default `size=20`, max `100`; lists are **fixed `createdAt desc`** — there is no user-selectable sort anywhere.
- **Dates:** `Instant` = ISO-8601 UTC string; audit `from`/`to` = `YYYY-MM-DD`; failures `since` = ISO instant.
- **Cross-cutting requirements for every screen:**
  1. define **loading**, **empty** and **error** states;
  2. branch behaviour on `ApiError.code` (never show raw JSON/stack);
  3. every mutation has a **confirmation** and a **success/failure toast**;
  4. never send `gymId` except as the explicit `{gymId}` path variable.

---

## Screen 1 — Super Admin Login

| | |
|---|---|
| **Purpose** | Authenticate a platform administrator and start a session. |
| **Route** | `/admin/login` (public; redirect to `/admin` if already authenticated). |
| **Authorization** | None required. After success, `user.role` **must** equal `SUPER_ADMIN` to enter the console. |

**Layout:** centered card on a dark surface. Product name "GymFlow — Platform Administration", short subtitle, email + password fields, primary submit button, inline error area.

**Components:** page container; `Card`; form; email input (`type=email`, `autoComplete=email`); password input (`type=password`, `autoComplete=current-password`); submit button (disabled while submitting, shows a spinner/"Signing in…"). Reuse the existing `LoginPage` visual structure (`frontend/src/pages/LoginPage.tsx`) but themed dark and scoped to admin.

**API calls:** `POST /api/auth/login` `{ email, password }` → `200 AuthResponse`; then optionally `GET /api/auth/me`.

**Request/response handling:**
- On `200`: read `accessToken`, `refreshToken`, `expiresIn`, `user`. Store both tokens via the existing `tokenStorage`. If `user.role !== 'SUPER_ADMIN'`, discard tokens and show "This console is for platform administrators only." Then navigate to `/admin`.
- `AuthResponse.gym` is `null` for an admin — handle the nullable gym.

**Form validation:**
- Client: email required + valid format; password required.
- Server (`400 VALIDATION_FAILED`): map `details[].field` → the matching input.

**Loading / empty / error states:**
- Loading: submit button disabled + inline spinner.
- Empty: n/a.
- Error: `401 INVALID_CREDENTIALS` → "Incorrect email or password"; `401 ACCOUNT_DISABLED` → "This account has been disabled"; `400 VALIDATION_FAILED` → field-level messages; network failure → generic retry message.

**Success feedback:** redirect to Dashboard (no toast needed). **Confirmation dialog:** none.

**Pagination/filters:** none.

**Deep-link behaviour:** an unauthenticated visit to any `/admin/**` route redirects to `/admin/login`, preserving the intended path (e.g. `?returnTo=`), and returns there after login.

---

## Screen 2 — Admin Dashboard

| | |
|---|---|
| **Purpose** | At-a-glance platform health: gym counts by subscription status, member/user/notification totals. |
| **Route** | `/admin` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** responsive grid of statistic cards under a page header ("Dashboard"). 4-up desktop / 2-up tablet / 1-up mobile.

**Components:** `StatCard` (label + large value + subtle accent + optional icon); a segmented/badged "subscription status" group; a "View failed notifications" shortcut linking to Screen 7.

**API calls:** `GET /api/admin/dashboard` (no params) → `200 AdminDashboardResponse`.

**Request/response handling:** render all ten counters: `totalGyms`, `trialGyms`, `activeGyms`, `pastDueGyms`, `suspendedGyms`, `cancelledGyms`, `totalMembers`, `totalUsers`, `totalNotifications`, `failedNotifications`. Note: `totalMembers` = non-archived members; `totalUsers` **includes SUPER_ADMIN accounts**; `failedNotifications` = logs with status `FAILED`.

**Loading/empty/error:** skeleton cards while loading; error banner + Retry on failure; no empty state (counters are absolute).

**Success feedback:** n/a (read-only). **Confirmation dialog:** none. **Form validation:** none.

**Pagination/filters:** none.

**Explicitly NOT available (do not build):** recent-activity feed, trend/delta widgets, or charts — the endpoint returns absolute counters only.

---

## Screen 3 — Gym Management / Gym Listing

| | |
|---|---|
| **Purpose** | Browse, search and filter all gyms; navigate to a gym's detail. |
| **Route** | `/admin/gyms` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** page header with a search input and filter controls; a data table below; pagination footer.

**Components:** search input (debounced ~300 ms, bound to `q`); `status` select (`TRIAL | ACTIVE | PAST_DUE | SUSPENDED | CANCELLED`); `tier` select (`STARTER | PRO`); "Clear filters"; `DataTable`; `StatusBadge`; `Pagination`.

**Columns (from `AdminGymSummary`):** name, owner name, city, tier, subscription status, active-member limit, created date; row action "Open" → `/admin/gyms/{id}`.

**API calls:** `GET /api/admin/gyms?page&size&q&status&tier` → `200 PageResponse<AdminGymSummary>`.

**Request/response handling:** `q` is a case-insensitive substring over gym name / owner name / city / email. Any change to `q`, `status` or `tier` resets `page` to `0`. Navigate using the `id` field.

**Loading/empty/error:** skeleton rows; empty state "No gyms match your filters" (with a "Clear filters" action); error state with retry.

**Success feedback:** n/a. **Confirmation dialog:** none.

**Form validation:** client-side none (free-text search). Server: `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` → clamp and retry; `400 INVALID_PARAMETER` (bad enum/type) → reset the offending filter and show a friendly message.

**Pagination/filters:** server-driven via the `PageResponse` fields (`first`/`last`, `totalPages`, `totalElements`); page-size selector limited to ≤100. **No sort control** (server is fixed `createdAt desc`).

---

## Screen 4 — Gym Details

| | |
|---|---|
| **Purpose** | Full profile, subscription state, capacity usage and account list for one gym. |
| **Route** | `/admin/gyms/:gymId` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** page header with gym name + status badge + back-to-list; a profile card; a subscription card; a capacity card; an owners table; a notification-history panel (Screen 8).

**Components:** `DetailCard`s; `StatusBadge`; `DataTable` (owners); a subscription action toolbar (Screen 5); the per-gym notification table (Screen 8).

**Fields shown (from `AdminGymDetail`):**
- profile: `name`, `ownerName`, `phone`, `email`, `address`, `city`, `whatsappNumber`, `whatsappConnected`, `createdAt`;
- subscription: `subscriptionStatus`, `tier`, `activeMemberLimit`, `trialEndsAt`, `graceEndsAt`, `suspensionReason`, `suspendedAt`, `writesAllowed`;
- capacity: `activeMembers`, `remaining`;
- `owners[]`: `id`, `name`, `email`, `role`, `active`, `lastLoginAt`.

**API calls:** `GET /api/admin/gyms/{gymId}` → `200 AdminGymDetail`; `GET /api/admin/gyms/{gymId}/notifications` (Screen 8).

**Request/response handling:** handle every nullable field (`phone`, `email`, `address`, `city`, `whatsappNumber`, `trialEndsAt`, `graceEndsAt`, `suspensionReason`, `suspendedAt` may be `null`). `remaining = max(0, activeMemberLimit - activeMembers)`. `writesAllowed` mirrors the subscription gate.

**Loading/empty/error:** skeleton page while loading; `404 GYM_NOT_FOUND` → clean "Gym not found" state with a link back to the list; generic error + retry otherwise.

**Success feedback:** after a Screen 5 mutation, update the view in place from the returned `AdminGymDetail` and toast success.

**Confirmation dialog:** none on the page itself (actions own their dialogs).

**Form validation:** none on the read view.

**Pagination/filters:** the owners list is not paginated (small, name-sorted); the notification panel paginates (Screen 8).

---

## Screen 5 — Subscription Management

| | |
|---|---|
| **Purpose** | Change a gym's subscription status/tier (activate, suspend, reactivate, update). |
| **Route** | actions on `/admin/gyms/:gymId` (no standalone route). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** an action toolbar on Gym Details; modals for confirmations/forms.

**Components:** `ConfirmDialog` (Activate / Reactivate); `FormDialog` for Suspend (required `reason`) and for Update subscription; `StatusBadge`; danger-styled primary button for Suspend.

**API calls:**
- `POST /api/admin/gyms/{gymId}/activate` (no body) → `200 AdminGymDetail`
- `POST /api/admin/gyms/{gymId}/suspend` `{ reason }` → `200 AdminGymDetail`
- `POST /api/admin/gyms/{gymId}/reactivate` (no body) → `200 AdminGymDetail`
- `PATCH /api/admin/gyms/{gymId}/subscription` `{ status?, tier?, graceEndsAt?, reason? }` → `200 AdminGymDetail`

**Request/response handling:** every endpoint returns the updated `AdminGymDetail`; update the local view from the response (do not assume, always use the returned object). After success, re-fetch the list/dashboard data on next visit.

**Legal transitions (server-enforced — use to enable/disable UI options):**
`TRIAL → {ACTIVE, SUSPENDED}`; `ACTIVE → {PAST_DUE, SUSPENDED, CANCELLED}`; `PAST_DUE → {ACTIVE, SUSPENDED, CANCELLED}`; `SUSPENDED → {ACTIVE, CANCELLED}`; `CANCELLED` is terminal.

**Form validation:**
- **Suspend:** `reason` **required**, ≤500 chars. Block submit when blank.
- **Update subscription:** `status` optional (enum); `tier` optional (`STARTER|PRO`); `graceEndsAt` optional but **only valid while target status is `PAST_DUE`**, must be in the future and after `trialEndsAt`; `reason` **required iff** `status = SUSPENDED`, otherwise must be omitted.

**Loading/empty/error:** disable action buttons + spinner while a mutation is in flight. Handle:
`400 REASON_REQUIRED` (highlight the reason field), `400 INVALID_REASON` (reason only valid for SUSPENDED), `400 INVALID_GRACE_PERIOD` (grace rules), `400 VALIDATION_FAILED` (field map), `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION` (explain + refresh the gym), `409 CONCURRENT_UPDATE` (toast "record changed, reloading" → refetch).

**Success feedback:** success toast + in-place detail update.

**Confirmation dialogs:** Activate and Reactivate use a simple confirm. Suspend uses a required-reason form. Update subscription uses a prefilled form. Destructive actions use a danger primary button.

**Pagination/filters:** none.

---

## Screen 6 — Audit Logs

| | |
|---|---|
| **Purpose** | Read-only administrative audit trail. |
| **Route** | `/admin/audit` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** page header with a filter bar; a read-only data table; pagination footer.

**Components:** `DataTable`; filter bar — gym selector (UUID; sourced from the gym list), `action` text/select (exact code), `from` and `to` date inputs; `Pagination`; an expandable "details" cell.

**Columns (from `AdminAuditEntry`):** `createdAt` (timestamp), actor (`actorType` + `actorEmail`/`actorUserId`), `action`, target `gymId`, `reason`, and `details`.

**API calls:** `GET /api/admin/audit?page&size&gymId&action&from&to` → `200 PageResponse<AdminAuditEntry>`.

**Request/response handling:**
- `actorType` is `ADMIN` (with `actorUserId` + `actorEmail`) or `SYSTEM` (both `null`) — render `SYSTEM` rows without an email.
- `gymId` may be `null` for platform-level rows (e.g. `ADMIN_DEACTIVATED`).
- **`details` is a JSON object serialized as a string** (e.g. `"{\"previousStatus\":\"ACTIVE\",\"newStatus\":\"SUSPENDED\"}"`) and may be `null`. `JSON.parse` it inside a `try/catch` and fall back to showing the raw string; never assume it is an object.
- `from`/`to` are **dates** (`YYYY-MM-DD`); `from` is inclusive from start-of-day, `to` is inclusive to end-of-day (business timezone).

**Loading/empty/error:** skeleton rows; empty state "No audit entries for these filters"; error + retry. `400 INVALID_PAGE`/`INVALID_PAGE_SIZE`/`INVALID_PARAMETER` handled as on Screen 3.

**Success feedback:** n/a. **Confirmation dialog:** none.

**Form validation:** date inputs should enforce `from <= to` client-side.

**Pagination/filters:** supported filters are exactly `gymId`, `action`, `from`, `to`; server-driven pagination; no sort control.

**Explicitly NOT available (do not build):** edit/delete actions. The trail is append-only; a `PATCH`/`DELETE` returns `405 METHOD_NOT_ALLOWED`. Also note rows carry `gymId` but **no gym name** — resolve names client-side from the gym list if needed.

---

## Screen 7 — Failed Notifications

| | |
|---|---|
| **Purpose** | Cross-tenant feed of notification delivery failures. |
| **Route** | `/admin/notifications/failures` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** page header with a filter bar; a data table; pagination footer.

**Components:** `DataTable`; filter bar — gym selector (UUID), `since` datetime input; `StatusBadge`; `Pagination`.

**Columns (from `AdminNotificationEntry`):** `gymName`, `gymId`, `memberId`, `type`, `status` (always `FAILED`), `errorMessage`, `cost`, `sentAt`, `createdAt`.

**API calls:** `GET /api/admin/notifications/failures?page&size&gymId&since` → `200 PageResponse<AdminNotificationEntry>`.

**Request/response handling:** only `FAILED` rows are returned, newest first, each enriched with `gymName`. `since` filters `createdAt >= since`. `sentAt` may be `null`.

**Loading/empty/error:** skeleton rows; empty state "No failed notifications"; error + retry. `400 INVALID_PAGE`/`INVALID_PAGE_SIZE`/`INVALID_PARAMETER` handled as on Screen 3.

**Success feedback:** n/a. **Confirmation dialog:** none. **Form validation:** none (filters only).

**Pagination/filters:** supported filters are exactly `gymId` and `since`; server-driven pagination; no sort control.

**Explicitly NOT available (do not build):** filters by notification `type` or `from`/`to` date range, and free-text search.

---

## Screen 8 — Gym Notification History

| | |
|---|---|
| **Purpose** | Per-gym notification log (all statuses) on the Gym Details page. |
| **Route** | panel on `/admin/gyms/:gymId` (guarded). |
| **Authorization** | Active SUPER_ADMIN. |

**Layout:** a table panel within Gym Details with a `status` filter and pagination.

**Components:** `DataTable`; `status` select (`PENDING | SENT | DELIVERED | READ | FAILED`); `StatusBadge`; `Pagination`.

**Columns (from `NotificationDtos.NotificationResponse`):** `type`, `templateName`, `status`, `cost`, `sentAt`, `deliveredAt`, `readAt`, `errorMessage`, `createdAt` (plus `memberId`, `membershipId`, `providerMessageId` if useful).

**API calls:** `GET /api/admin/gyms/{gymId}/notifications?page&size&status` → `200 PageResponse<NotificationResponse>`.

**Request/response handling:** strictly scoped to the supplied `gymId`. `sentAt`/`deliveredAt`/`readAt`/`providerMessageId`/`errorMessage`/`cost` may be `null`.

**Loading/empty/error:** skeleton rows; empty state "No notifications for this gym"; `404 GYM_NOT_FOUND`; generic error + retry.

**Success feedback:** n/a. **Confirmation dialog:** none. **Form validation:** none.

**Pagination/filters:** the only supported filter is `status`; server-driven pagination; no sort control.

---

## Screen 9 — Admin Deactivation Action

| | |
|---|---|
| **Purpose** | Disable a platform administrator account. |
| **Route** | an action (usable from wherever an admin `userId` is known); no list screen. |
| **Authorization** | Active SUPER_ADMIN; self-deactivation is forbidden. |

**Layout:** a confirmation modal invoked from an admin context (e.g. an operator-supplied id, or a future directory).

**Components:** `ConfirmDialog` with a danger primary button; explicit irreversibility copy.

**API calls:** `POST /api/admin/admins/{userId}/deactivate` (no body) → `204 No Content`.

**Request/response handling:** on `204`, show a success toast.

**Form validation:** the only input is the target `userId` (UUID).

**Loading/empty/error:** disable the confirm button while in flight. Handle `409 SELF_DEACTIVATION_FORBIDDEN` (should be prevented in the UI by comparing against the current admin's `user.id` from `GET /api/auth/me`) and `404 ADMIN_NOT_FOUND` (target is not an existing SUPER_ADMIN, or an OWNER/STAFF id — not revealed).

**Success feedback:** success toast.

**Confirmation dialog:** **required**, and must state clearly that deactivation is **irreversible through this API** — the account is disabled, its refresh tokens are revoked, and its existing access tokens are invalidated immediately. Recovery is an out-of-band operator job, not a console action.

**Pagination/filters:** none.

**Explicitly NOT available (do not build):** any endpoint that lists, searches, reads, creates, promotes or reactivates administrator accounts. There is **no admin directory** and no `GET /api/admin/admins`.

---

## Implementation order

Build in this order; each step depends on the previous, and read screens gate the mutations.

1. **Foundations** — extend the existing app: `adminApi` module + admin DTO types; widen `UserRole` to include `SUPER_ADMIN`; make `gym` nullable; extend the 401 handler so admin codes force re-login. *(No working screen yet.)*
2. **Auth** — Screen 1 (Login) + protected routing (`/admin` subtree guard) + logout.
3. **Shell** — `AdminShell` (sidebar + top bar) and the admin route table.
4. **Screen 2** — Dashboard.
5. **Screen 3** — Gym listing (search, filters, pagination).
6. **Screen 4** — Gym Details (incl. owners + capacity + `writesAllowed`).
7. **Screen 5** — Subscription Management (all four actions + dialogs + error handling).
8. **Screen 6** — Audit Logs.
9. **Screen 7** — Failed Notifications; and **Screen 8** — Gym Notification History (reuses Screen 4's gym id).
10. **Screen 9** — Admin Deactivation action (+ self-guard).
11. **Polish** — responsive behaviour, skeletons/empty states, toast consistency, integration/acceptance pass.

**Cross-screen dependency notes:**
- Screens 5, 6, 7, 8 depend on the auth layer (step 2) and shell (step 3).
- Screen 5 depends on Screen 4 (it mutates the detail view).
- Screen 8 is part of Screen 4.
- Screen 9 depends on the current identity (step 2).
- After a Screen 5 mutation, Dashboard (Screen 2) and Gym listing (Screen 3) will reflect the change on their next fetch.

See `FRONTEND_TASK_BREAKDOWN.md` for the milestone-by-milestone task list and `FRONTEND_DESIGN_SYSTEM.md` for the visual specification.
