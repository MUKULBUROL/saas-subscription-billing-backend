# Project Context: SaaS Subscription & Billing Backend

## 1. Purpose
The **SaaS Subscription & Billing Backend** is a production-structured Java 21 / Spring Boot 3.4 modular monolith that manages SaaS customer accounts, organizations, subscription plans, subscription lifecycles, immutable invoices with line items, provider-independent payment processing, webhook ingestion, metered usage limits, and idempotent recurring billing jobs.

This repository also serves as a realistic sample customer repository for **Codebase Caretaker**.

## 2. Target Users & Consumers
- **End Customers (Organization Owners, Admins, Members):** Register accounts, manage organization profiles and billing settings, subscribe to plans, upgrade/downgrade seats or plans, view invoices, pay open invoices, track metered usage, and cancel or reactivate subscriptions.
- **Platform Administrators (`ADMIN` platform role):** Create, update, activate, and deactivate subscription plans, inspect webhook dead-letter/retry queues, and trigger administrative billing reconciliation jobs.
- **External Payment Webhooks (Mock / Future Stripe or Razorpay Adapters):** Deliver asynchronous payment and invoice settlement events via signed webhook endpoints.
- **Internal Scheduled Billing Workers:** Execute recurring trial expirations, cycle renewals, invoice generation, payment retries, and retryable webhook processing.

## 3. Technology Stack & Architectural Boundaries
- **Language & Runtime:** Java 21
- **Framework:** Spring Boot 3.4 (Web MVC, Spring Data JPA, Spring Security, Bean Validation, Spring Scheduling)
- **Database & Migrations:** PostgreSQL 16 (with Flyway SQL migrations in `src/main/resources/db/migration/`). Tests run with Flyway migrations against H2 in PostgreSQL compatibility mode (`MODE=PostgreSQL`) and `spring.jpa.hibernate.ddl-auto=validate`, ensuring JPA mappings and SQL migrations stay synchronized.
- **API Documentation:** `springdoc-openapi` (OpenAPI 3.1 / Swagger UI) under `/api/v1/**`.
- **Architecture Style:** Modular Monolith with strict layer boundaries:
  1. `controller` — HTTP routing, Bean Validation, `@AuthenticationPrincipal` extraction, OpenAPI annotations, DTO mapping only. Never exposes JPA entities.
  2. `service` — Transactional business workflows, state machine enforcement, RBAC/ownership checks, idempotency, and pricing logic.
  3. `provider` — Provider-independent `PaymentProvider` abstraction and deterministic `DeterministicMockPaymentProvider`.
  4. `repository` — Spring Data JPA persistence interfaces.
  5. `model` — JPA domain entities and state enums.
  6. `dto` — Immutable Java `record` request/response contracts and paginated envelopes.
  7. `security` — Stateless HMAC-SHA256 token verification, token revocation/logout checks, rate limiting, and RBAC.
  8. `config` / `exception` — CORS, OpenAPI, scheduling, and standardized error responses (`ApiErrorResponse`).

## 4. Main Business Workflows
1. **Onboarding & Tenant Isolation:**
   - User registers (`/api/v1/auth/register`) and receives an HMAC-SHA256 bearer token with a unique `jti`.
   - User creates an Organization (`/api/v1/orgs`), automatically becoming `OWNER`.
   - Owners and Admins can invite/add existing users (`OWNER`, `ADMIN`, `MEMBER`), update organization billing settings, and manage status. Every tenant-scoped resource checks `OrgMembership` before access.
2. **Plan Catalog Management:**
   - Public endpoints list active plans (`/api/v1/plans`) with monthly/annual pricing, currency, trial days, included seats, max seats, API call limits, and storage limits.
   - `ADMIN` users can create, update, and activate/deactivate plans. Deactivating a plan prevents new subscriptions without corrupting existing subscriptions or historical invoices.
3. **Subscription Lifecycle & Proration:**
   - Organizations subscribe to an active plan (`TRIALING` if plan has `trialDays > 0` or `startTrial=true`, otherwise `ACTIVE`), protected by optional `Idempotency-Key` to avoid duplicate subscriptions.
   - Plan/seat changes validate seat bounds and calculate exact `BigDecimal` prorated differences (`RoundingMode.HALF_UP`) without floating-point arithmetic, recording every change in `subscription_history`.
   - Cancellations support immediate cancellation or `cancelAtPeriodEnd`, safely handling null `paymentMethodId`.
   - Reactivation is allowed from `CANCELLED` (before period end, or with valid active plan) and `PAST_DUE` (upon successful invoice settlement).
4. **Invoicing & Historical Immutability:**
   - Invoices are generated with unique sequential-style invoice numbers (`INV-YYYYMM-XXXXXXXX`), period boundaries, due dates, subtotal, discount, tax, total, currency, and snapshot `InvoiceLineItem` rows.
   - Historical invoices store exact price/plan snapshots in `invoice_line_items` and are never silently recalculated when a plan's price changes.
5. **Payment Processing & Retries:**
   - Payments execute through the `PaymentProvider` interface (`DeterministicMockPaymentProvider` in MVP).
   - Supports `SUCCEEDED`, `DECLINED`, `PENDING`, and `FAILED` outcomes deterministically based on payment method token conventions (never storing card numbers or CVVs).
   - Open/failed invoices enforce idempotency keys and prevent double-paying `PAID` or `VOID` invoices.
6. **Webhook Ingestion & Deduplication:**
   - Incoming webhook payloads verify HMAC-SHA256 signatures (`X-Webhook-Signature`), persist immediately in `webhook_events`, and deduplicate on `(provider, external_event_id)`.
   - Processing transitions `RECEIVED -> PROCESSING -> PROCESSED` or `FAILED_RETRYABLE -> DEAD_LETTER` after `maxAttempts`, updating payment records, invoices, and subscriptions idempotently.
7. **Usage Tracking & Limit Enforcement:**
   - Organizations record metered usage (`api_calls`, `storage_mb`, `seats`) with optional idempotency keys, query period aggregations and history, and check limits against the active subscription plan.
8. **Background Jobs:**
   - Scheduled / triggerable jobs expire elapsed trials, renew due subscriptions (generating at most one invoice per billing period via period-scoped idempotency keys), retry failed/pending payments with backoff, and process retryable webhook events.

## 5. Core Entities & Relationships
- `User (1) --< (N) OrgMembership >-- (1) Organization`
- `User (1) --< (N) RevokedToken` (revoked `jti` entries until token expiration)
- `Organization (1) --< (N) Subscription >-- (1) SubscriptionPlan`
- `Subscription (1) --< (N) SubscriptionHistory`
- `Organization (1) --< (N) Invoice >-- (1) Subscription`
- `Invoice (1) --< (N) InvoiceLineItem`
- `Invoice (1) --< (N) PaymentRecord`
- `Organization (1) --< (N) UsageRecord >-- (1) Subscription`
- `WebhookEvent` (standalone persisted event log keyed uniquely by `(provider, external_event_id)`)
- `IdempotencyRecord` (scoped request-key deduplication with payload hash verification)

## 6. Lifecycle State Machines
### Subscription Lifecycle
- `TRIALING` -> `ACTIVE` (trial converted/renewed), `PAST_DUE` (conversion charge failed), `CANCELLED`
- `ACTIVE` -> `ACTIVE` (renewal/plan change), `PAST_DUE` (payment failed/declined), `CANCELLED`
- `PAST_DUE` -> `ACTIVE` (payment succeeded/retried), `CANCELLED`
- `CANCELLED` -> `ACTIVE` (reactivation allowed only if plan is active and within reactivation rules; never arbitrary status override via API)

### Invoice Lifecycle
- `OPEN` -> `PAID` (payment succeeded), `FAILED` (charge declined/failed), `VOID` (cancelled/voided before payment)
- `FAILED` -> `PAID` (retry payment succeeded), `VOID`
- `PAID` -> terminal (cannot be paid again or voided)
- `VOID` -> terminal (cannot be paid)

### Payment Lifecycle
- `PENDING` -> `SUCCEEDED` | `DECLINED` | `FAILED` (via webhook settlement or reconciliation)
- `DECLINED` / `FAILED` -> new retry `PaymentRecord` attempt on the invoice (`attemptNumber` incremented)
- `SUCCEEDED` -> terminal

### Webhook Event Lifecycle
- `RECEIVED` -> `PROCESSING` -> `PROCESSED` | `FAILED_RETRYABLE`
- `FAILED_RETRYABLE` -> `PROCESSING` -> `PROCESSED` | `FAILED_RETRYABLE` | `DEAD_LETTER`

## 7. Security Boundaries & Failure Handling
- **Authentication:** BCrypt password hashing; HMAC-SHA256 bearer tokens carrying `userId`, `email`, `platformRole`, `jti`, `tokenVersion`, and `exp`. Logout revokes `jti` in `revoked_tokens` and/or increments `tokenVersion`.
- **Authorization:** Every organization, subscription, invoice, payment, and usage endpoint enforces organization membership (`OrgMembership`) and role checks (`OWNER`/`ADMIN` for mutations/billing/member management; `MEMBER` for read-only/usage where permitted). Platform plan mutations and admin job triggers require `PlatformRole.ADMIN`.
- **No Sensitive Data Exposure:** Passwords, hashes, HMAC secrets, and raw card/CVV data are never accepted, stored, logged, or serialized. DTOs strictly filter response fields.
- **Rate Limiting & CORS:** Configurable per-client/IP in-memory sliding-window rate limiter filter and explicit CORS policy.
- **Monetary Safety:** All financial math uses `BigDecimal` with `RoundingMode.HALF_UP` and integer minor-unit storage (`BIGINT`) plus explicit ISO-4217 currency codes.
- **Failure & Concurrency Guarantees:** `@Transactional` wraps multi-entity updates; `@Version` optimistic locking protects concurrent subscription/invoice updates; DB unique constraints enforce idempotency and deduplication under at-least-once delivery.

## 8. Testing Strategy
- **Unit Tests:** `PricingCalculator`, subscription state transitions, invoice/line-item calculations, mock payment provider determinism, token issuance/revocation, idempotency hash matching, and validation rules.
- **Integration Tests:** Full Spring Boot + MockMvc + Flyway + H2 (PostgreSQL mode) tests covering auth/RBAC/tenant isolation, persistence, transactions, webhook signature verification and deduplication, usage limits, and background job execution.
- **Failure & Concurrency Tests:** Duplicate requests with identical/conflicting idempotency keys, declined/pending/failed payment retries, duplicate webhook deliveries, invalid state transitions, malformed payloads, and concurrent payment/subscription mutations.
- **End-to-End Tests:** Complete simulated customer lifecycle from registration through plan selection, trial/subscription, invoice generation, mock payment, webhook settlement, usage tracking, plan upgrade, and cancellation.

## 9. Known Limitations (MVP)
- **Payment Provider:** Uses `DeterministicMockPaymentProvider`; live Stripe/Razorpay adapters require external API credentials and SDK configuration.
- **Rate Limiting & Scheduling:** Uses an in-process rate limiter and Spring `@Scheduled` jobs suitable for single-instance or modest deployments; multi-instance horizontal scaling would require a distributed store (e.g., Redis) for rate-limit counters and ShedLock/Quartz for distributed job locking.
- **Tax Calculation:** Applies a configurable organization/default flat tax rate in `BigDecimal` rather than jurisdiction-specific external tax engine lookups.
- **Local Test DB vs Production DB:** Production targets PostgreSQL 16 via Docker Compose; automated tests run Flyway against H2 in PostgreSQL mode so CI requires no external database credentials.
