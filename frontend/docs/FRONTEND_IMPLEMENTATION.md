# GymFlow Frontend Implementation Status

**Stack:** Vite + React 18 + TypeScript (strict) + React Router v6 + Lucide React + Vitest  
**Design System:** Stitch `GymFlow Mobile Utility` (`src/styles/tokens.css`, `src/styles/global.css`)  
**API Contract:** `API_CONTRACT.md` (Zero invented endpoints or DTOs; `gymId` is never sent by the client)

---

## Screen & Feature Matrix

| Screen / Module | Route | Status | Backend Endpoints Wired | Mocked (`[NOT YET IMPLEMENTED IN BACKEND]`) |
|---|---|---|---|---|
| **Login** | `/login` | Live | `POST /api/auth/login`, `POST /api/auth/refresh`, `GET /api/auth/me` | None |
| **App Shell & Navigation** | All protected | Live | `GET /api/gym/usage` (`writesAllowed` suspension banner, member cap) | None (QR check-in & analytics excluded) |
| **Owner Dashboard** | `/` | Live | `GET /api/dashboard/summary` (KPIs, `membershipLimit`, `recentPayments`, `recentNotifications`) | Central GymFlow Assistant status strip (`src/mocks/whatsappMock.ts`) |
| **Members Directory** | `/members` | Live | `GET /api/members` (debounced `q`, `status`, `archived`, pagination), `POST /api/members` (`409 MEMBER_LIMIT_REACHED` -> Upgrade modal) | None |
| **Member Profile & Record Payment** | `/members/:memberId` | Live | `GET /api/members/{id}/profile`, `PUT /api/members/{id}`, `POST /api/members/{id}/archive`, `POST /api/members/{id}/restore`, `GET /api/members/{id}/renewal-quote`, `POST /api/members/{id}/memberships`, `POST /api/members/{id}/memberships/renew`, `POST /api/memberships/{id}/cancel`, `POST /api/members/{id}/payments` (append-only, capped to `outstandingBalance`) | None |
| **Payments Ledger** | `/payments` | Live | `GET /api/payments` (date range `from`/`to`, `method`, pagination) | None (append-only, no edit/delete) |
| **WhatsApp Automation** | `/whatsapp` | Hybrid | `GET /api/gym`, `GET /api/notifications` (outbound member reminder logs) | Central GymFlow Assistant status, Owner AI Command logs, WABA Embedded Signup wizard (`src/mocks/whatsappMock.ts`) |
| **Settings & Operations** | `/settings` | Live | `GET /api/gym`, `PUT /api/gym`, `GET /api/gym/usage`, `GET /api/plans`, `POST /api/plans`, `DELETE /api/plans/{id}`, `POST /api/plans/{id}/restore`, `POST /api/auth/change-password`, `POST /api/auth/logout`, `GET /api/members/import/template`, `POST /api/members/import`, `GET /api/members/export` | Reminder preference toggles (UI state) |

---

## Responsive Layout

- **`< 768px` (Default Mobile-First):** `390px` max-width column, `16px` horizontal padding, `44px` minimum touch targets, frosted-glass 5-tab bottom navigation bar, and slide-up bottom sheets.
- **`>= 768px` (Desktop):** Fixed `248px` left sidebar navigation, `960px` max-width content column, and centered modal dialogs.
