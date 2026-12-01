# GymFlow Frontend Handoff Guide (For Sumit)

**Target Stack:** React + TypeScript  
**Backend Reference:** [docs/API_CONTRACT.md](file:///c:/Users/avika/Downloads/backend/backend/docs/API_CONTRACT.md)

---

## 1. Product & UI Behavior Rules (Verified Against Backend Logic)

### 1.1 WhatsApp-First Product Model
- **Primary workflow:** Gym owners primarily add members and record payments via WhatsApp.
- **Role of the Web App:** The React web application is for **visibility, review, search, corrections, CSV import/export, and administration** (plans, gym settings, member profiles, payment ledger).
- **Do NOT build a WhatsApp chat clone.** There is no two-way chat inbox or real-time messaging UI; show structured activity logs (`GET /api/notifications`), member profiles, and operational summaries instead.

### 1.2 Two Separate WhatsApp Sender Identities
The UI must clearly distinguish two separate WhatsApp identities in Settings / WhatsApp Status:
1. **Central GymFlow Assistant Number** — Used for owner commands (e.g., adding members/payments via WhatsApp) and daily owner reports.
   - **Backend status:** `[NOT YET IMPLEMENTED IN BACKEND]` — Use static/mocked status UI for now.
2. **Gym's Own WhatsApp Business Number** — Used for sending expiry and payment reminders to members.
   - **Backend status:** `GET /api/gym` and `PUT /api/gym` currently expose `whatsappNumber` (string) and `whatsappConnected` (boolean) as display/configuration flags, and `GET /api/notifications` returns outbound reminder logs. Full WABA / Embedded Signup credentials and direct send triggers are `[NOT YET IMPLEMENTED IN BACKEND]`—mock any connection wizard or test-send actions.

### 1.3 Exact Business Rules Enforced by the Backend

| Rule | Backend Behavior | Required Frontend UX |
|---|---|---|
| **Active-Member Plan Caps** | `GymTier.STARTER` = **100** active (non-archived) members; `GymTier.PRO` = **200**. Creating or restoring a member beyond the cap returns `409 Conflict` (`MEMBER_LIMIT_REACHED`). | Check `usage.remaining` (`GET /api/gym/usage` or `dashboard.membershipLimit`). On `409 MEMBER_LIMIT_REACHED`, show an **upgrade prompt** (or suggest archiving inactive members). **Never** offer hard-delete—members and plans are archived, never deleted. |
| **Subscription Grace Period & Suspension** | `GymService.assertWritable` blocks all writes (`402 Payment Required`: `SUBSCRIPTION_SUSPENDED` or `SUBSCRIPTION_GRACE_EXPIRED`) when `subscriptionStatus` is `SUSPENDED`, `CANCELLED`, or `PAST_DUE` past `graceEndsAt` (15-day grace window). | Read `writesAllowed` from `GET /api/gym/usage` or `GET /api/dashboard/summary`. When `writesAllowed === false`, display a prominent subscription banner, disable create/edit/archive/payment buttons, and keep read/CSV export accessible. |
| **Calendar-Month Duration Math** | `MembershipDateCalculator`: `N` calendar months starting on day `D` ends on `D.plusMonths(N).minusDays(1)` inclusive (clamped to month-end if `D` doesn't exist in target month, e.g., Jan 31 + 1 month → Feb 28). | Use `GET /api/members/{memberId}/renewal-quote?planId=...` to preview exact `startDate`, `endDate`, and `totalPayableAfterRenewal` instead of re-implementing date math in TypeScript. |
| **Early Renewals** | `MembershipDateCalculator.renewalStart`: If the member's latest non-cancelled membership ends on or after today (`latestEnd >= today`), renewal starts on `latestEnd + 1 day` (no gap). If expired, renewal starts `today` (missed days are never back-filled). | Surface the quote from `/renewal-quote` in the Renew modal so the owner sees the exact start/end dates before confirming. |
| **Append-Only Immutable Payments** | Payments (`POST /api/members/{id}/payments`) cannot be edited or deleted. Overpayments above `outstandingBalance` are rejected (`400 PAYMENT_EXCEEDS_OUTSTANDING`). Memberships with recorded payments cannot be cancelled (`409 MEMBERSHIP_HAS_PAYMENTS`). | Do not render Edit/Delete buttons on payment rows. Pre-fill/cap the payment input to `outstandingBalance`. Disable "Cancel Membership" if `paidAmount > 0`. |
| **Member Statuses** | Status is computed server-side from dates (`ACTIVE`, `EXPIRING_SOON` within 7 days, `UPCOMING`, `EXPIRED`, `NO_PLAN`, `ARCHIVED`). | Render status badges directly from `member.status` / `membership.status`. |
| **Excluded Unbuilt Features** | QR check-in and advanced analytics are not in the backend. | **Exclude** QR check-in and advanced analytics from live navigation. |

---

## 2. Recommended Frontend Integration Sequence

Build and wire screens in this order so each layer validates the previous one:

1. **Auth & App Shell:**
   - `POST /api/auth/login`, `POST /api/auth/refresh` (Axios/fetch interceptor on `401 TOKEN_INVALID`), `POST /api/auth/logout`, `GET /api/auth/me`, `POST /api/auth/change-password`.
   - Store `accessToken` + `refreshToken`; never send `gymId` in requests.
2. **Dashboard Summary:**
   - `GET /api/dashboard/summary` — KPI cards, `membershipLimit` meter, `recentPayments`, `recentNotifications`, `writesAllowed` banner.
3. **Members List & Profile:**
   - `GET /api/members` (search `q`, `status`, `archived`, `sort`, `direction`, pagination), `POST /api/members`, `PUT /api/members/{id}`, `POST /api/members/{id}/archive`, `POST /api/members/{id}/restore`.
   - `GET /api/members/{id}/profile` — single call for member details, memberships, payments, recent notifications, and balance.
4. **Memberships & Plans:**
   - Plans CRUD: `GET /api/plans`, `POST /api/plans`, `PUT /api/plans/{id}`, `DELETE /api/plans/{id}` (archive), `POST /api/plans/{id}/restore`.
   - Member assignments: `GET /api/members/{id}/renewal-quote`, `POST /api/members/{id}/memberships`, `POST /api/members/{id}/memberships/renew`, `POST /api/memberships/{id}/cancel`.
5. **Payments & Ledger:**
   - `GET /api/payments` (date range `from`/`to`, `method`, `memberId`, pagination), `GET /api/members/{id}/payments`, `POST /api/members/{id}/payments`.
6. **CSV & WhatsApp Status / Activity:**
   - `GET /api/members/import/template`, `POST /api/members/import`, `GET /api/members/export`.
   - `GET /api/notifications`, `GET /api/wallet`, `GET /api/wallet/transactions`, `GET /api/gym`, `PUT /api/gym`.
   - Use **mock data** for `[NOT YET IMPLEMENTED IN BACKEND]` WhatsApp features (Central Assistant status, WABA Embedded Signup wizard, owner AI command history, daily report previews).

---

## 3. Team Workflow & Documentation Expectations

1. **Track Progress:** Create and maintain `docs/FRONTEND_IMPLEMENTATION.md` in the frontend repo to track screen completion, API integration status, and any mocked `[NOT YET IMPLEMENTED IN BACKEND]` modules.
2. **Environment Configuration:** Always read the API base URL from `import.meta.env.VITE_API_BASE_URL`. Add `.env.example` to git and **never commit `.env` or tokens/secrets**.
3. **Test Data Only:** Test strictly against the local backend (`owner@gymflow.app` / `Password123!` when `SEED_ENABLED=true`) or staging test gyms—never against live production data.
4. **Error Handling:** Parse `ApiErrorResponse.code` for programmatic UX (e.g., `MEMBER_LIMIT_REACHED` → upgrade modal, `SUBSCRIPTION_SUSPENDED` → billing banner, `VALIDATION_FAILED` → map `details[].field` to form inputs) and display `ApiErrorResponse.message` as fallback.

