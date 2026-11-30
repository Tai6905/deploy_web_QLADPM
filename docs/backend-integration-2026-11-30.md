# Backend integration — 2026-11-30

Base: Azure `final` / `integration/qc-104-114-131`, commit `9815718`.
Work branch: `integration/backend-unification-20261130`.

## Source review

| Azure branch | Reviewed head | Integrated behavior |
| --- | --- | --- |
| final | 9815718 | Current checkout/payment/inventory/cancellation APIs, partial returns, review images/rating trigger, analytics/CSV exports, support WebSocket/media/unread |
| integration/qc-104-114-131 | 9815718 | Same head as final; no duplicate merge needed |
| feature/ho-anh-dung | de936c2 | Customer CRM from commit 8351310; existing final review/analytics features retained |
| feature/ho-anh-dung-sprint5-123-131 | 251ba2b | Customer tracking history (58435d5), search/autocomplete/multiple filters, notification DTOs and tracking API; realtime chat capabilities reuse final support rooms |
| fix/catalog-security-auth | 2fb0de1 | Search/tracking features arrive through the Sprint 5 branch; its older auth/controller replacements are superseded by final |
| main | 9fb664e | Profile metadata/password audit (US-16), return evidence/exchange/refund metadata (US-12), conversation references/assignment/resolve (USA-08) from f3dceb1 |
| feature/task-36-auth | d741e72 | BCrypt/session authentication already present and retained with final CSRF, active-account and role checks |
| fe | 0571bce | Older frontend/deployment base already present; no backend additions |

The first experimental whole-branch merge was aborted after conflicts. Source heads are preserved as local backup refs. Integration uses a traceable CRM cherry-pick and additive API ports, rather than replacing the deployed core with incompatible old schemas.

## Compatibility decisions

- `/orders`, `/api/account/orders`, checkout/payment states and `orders.customer_id` remain the storefront source of truth. `integrated_tracking_orders` derives tracking states from existing payment/delivery states. No owner-column or payment-status conversion is performed.
- Staff tracking uses `/api/tracking/orders`; customer tracking uses `/api/account/tracking-orders`. `/orders/{id}/status` delegates stock/payment transitions to canonical services. Notifications are session-owned.
- `/users/{userId}/profile` verifies the authenticated ID. Extended date/avatar fields live in `user_profiles`; display name, phone and password use AccountService, so both API families see the same identity and session revocation rules.
- `/return-requests` uses existing return lines, quantities and inventory transitions. Evidence, refund metadata and a seven-day customer return window are added. Amounts are bounded to the returned line value and whole VND. Refund metadata does not perform a real bank transaction.
- `/conversations` uses existing `support_rooms`, `support_messages`, image storage and per-user unread cursors. Query `userId`, `isAdmin` or `adminId` cannot bypass session ownership or role checks. Product/order references are validated against the room customer.
- No second order, customer-chat or return state store is created. Older duplicated schemas and permissive auth controllers are not substituted for the final APIs.
- The branch email worker is a logging-only prototype, not an SMTP sender. This integration keeps in-app notifications; it does not claim to send emails or mark messages delivered through an unconfigured provider.

## Database changes requiring deployment approval

1. `create_user_profile_tables.sql`: additive profile metadata and password-change audit tables.
2. `integrate_backend_features.sql`: additive tracking fields/view, notification/history tables, return evidence/refund fields, expanded return lifecycle constraint, and shared conversation metadata.
3. `create_fulltext_search_indexes.sql`: search-vector backfill, indexes and update trigger for product search.

The user explicitly approved updating the database and deploying this integration. Production now lists exactly these additive migrations after the existing review/chat upgrade scripts. VerifyBackendIntegration.java executed the old baseline plus all upgrade scripts twice in a freshly created PostgreSQL schema, checked data preservation/search/filters/triggers, and rolled back the entire schema and synthetic rows. No public application rows were modified by that check. Full backend/frontend checks must complete before pushing the release to Azure final and GitHub main.


## Validation

- Backend: 70 tests, 67 passed and 3 optional local-PostgreSQL test classes skipped; no failures/errors. The separate PostgreSQL verification below executed the migration/search checks against the configured PostgreSQL connection using a rollback-only isolated schema.
- Frontend: 69 tests passed; TypeScript and Vite production build passed.
- `VerifyBackendIntegration.java`: full baseline plus the eight approved upgrade scripts executed twice; payment state/chat preservation, tracking projection, FTS/autocomplete/filters and product-update trigger passed; all synthetic schema/data rolled back.
- `VerifyBackendIntegration.java --preflight`: read-only production status compatibility check passed.
- `scripts/check-deployment.mjs`: checks the public deployed API contract for CRM, profiles, tracking, notifications, returns, conversations, analytics and search. Run after deployment; a passing local build alone is insufficient.
