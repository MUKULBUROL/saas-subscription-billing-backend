# Agent Implementation Prompt: SaaS Subscription & Billing Backend

You are working on the **SaaS Subscription & Billing Backend**, a Java 21 / Spring Boot 3.4 modular monolith using PostgreSQL, Flyway, Spring Data JPA, Spring Security, Bean Validation, and JUnit 5.

Read this entire document before modifying code.

## 1. Project Purpose
This service provides a reliable, multi-tenant-ready SaaS subscription and billing backend supporting:
- User registration, authentication, token revocation (logout), and platform RBAC (`USER`, `ADMIN`).
- Organization management with role-based memberships (`OWNER`, `ADMIN`, `MEMBER`) and strict tenant isolation.
- Subscription plan catalog (`starter`, `growth`, `scale`, custom plans) with monthly/annual pricing, currency, trial periods, seat caps, and metered feature limits.
- Subscription lifecycle management (`TRIALING`, `ACTIVE`, `PAST_DUE`, `CANCELLED`), proration quotes, upgrades/downgrades, cancellations, reactivation, and immutable `SubscriptionHistory` audit logs.
- Invoice issuance with sequential invoice numbers, immutable `InvoiceLineItem` snapshots, discounts, taxes, due dates, and voiding.
- Provider-independent payment execution via `PaymentProvider` (`DeterministicMockPaymentProvider` in MVP) supporting `PENDING`, `SUCCEEDED`, `DECLINED`, and `FAILED` states plus payment retries.
- Signed webhook ingestion (`WebhookEvent`) with deduplication, idempotent processing, retry scheduling, and dead-lettering.
- Metered usage tracking (`UsageRecord`) and plan limit enforcement.
- Idempotent background billing jobs (`BillingJobService`).

## 2. Architecture & Package Boundaries
All production code resides under `src/main/java/com/acme/saas/`:
- `config/` — `OpenApiConfig`, `CorsConfig`, `SchedulingConfig`, `AppProperties`.
- `security/` — `SecurityConfig`, `AuthFilter`, `RateLimitFilter`, `TokenService`, `AuthenticatedUser`, `RestAuthenticationEntryPoint`.
- `model/` — JPA entities (`User`, `RevokedToken`, `Organization`, `OrgMembership`, `SubscriptionPlan`, `Subscription`, `SubscriptionHistory`, `Invoice`, `InvoiceLineItem`, `PaymentRecord`, `WebhookEvent`, `UsageRecord`, `IdempotencyRecord`) and enums.
- `repository/` — Spring Data JPA interfaces.
- `dto/` — Immutable `record` DTOs (`ApiDtos`, `PageResponse`, `ApiErrorResponse`). Controllers MUST ONLY accept and return DTOs, never JPA entities.
- `exception/` — Domain exceptions and `GlobalExceptionHandler`.
- `provider/` — `PaymentProvider`, `PaymentChargeRequest`, `PaymentChargeResult`, `DeterministicMockPaymentProvider`.
- `service/` — Transactional business services (`AuthService`, `OrganizationService`, `PlanService`, `PricingCalculator`, `SubscriptionService`, `BillingService`, `WebhookService`, `UsageService`, `BillingJobService`, `IdempotencyService`).
- `controller/` — Versioned REST controllers mapped under `/api/v1/**`.

Database migrations reside in `src/main/resources/db/migration/` using Flyway (`V1__init.sql`, `V2__mvp_billing_schema.sql`, etc.).

## 3. Non-Negotiable Rules & Invariants
1. **Never use floating-point arithmetic (`float`/`double`) for money.** All monetary percentages, discounts, taxes, and prorations MUST use `BigDecimal` with explicit `RoundingMode.HALF_UP`, stored as integer minor units (`*_cents` `BIGINT`) paired with ISO-4217 `currency`.
2. **Never expose JPA entities in API responses.** Always map to DTO records. Never expose `passwordHash`, `hmacSecret`, `webhookSecret`, or raw payment card data.
3. **Never allow arbitrary status transitions.** All subscription, invoice, payment, and webhook status changes MUST pass through validated service transition methods.
4. **Never recalculate historical invoices.** Once an invoice is issued, its `InvoiceLineItem` rows and totals are immutable snapshots regardless of subsequent plan price edits.
5. **Enforce tenant isolation on every org-scoped operation.** Always verify `OrgMembership` for the authenticated user before reading or mutating organizations, subscriptions, invoices, payments, or usage records.
6. **Enforce role checks:**
   - Organization mutations, member management, subscription changes, and billing actions require `OWNER` or `ADMIN` (unless explicitly permitted for `MEMBER` read access).
   - Plan creation/updates/activation and manual job/webhook admin actions require `PlatformRole.ADMIN`.
7. **Idempotency & Concurrency:**
   - Operations that can be retried (subscription creation, invoice renewal, invoice payment, usage recording, webhook ingestion) must honor idempotency keys and database unique constraints.
   - Use `@Transactional` for multi-table atomic mutations and `@Version` optimistic locking on `Subscription` and `Invoice`.
   - Do not claim "exactly-once" external delivery; implement **at-least-once delivery with deterministic deduplication**.
8. **Never add real payment credentials or call live external payment APIs.** Only `DeterministicMockPaymentProvider` is permitted without explicit credential configuration.

## 4. API Contracts (`/api/v1`)
- `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/logout`, `GET /api/v1/auth/me`
- `POST /api/v1/orgs`, `GET /api/v1/orgs/{orgId}`, `PATCH /api/v1/orgs/{orgId}`, `POST /api/v1/orgs/{orgId}/members`, `PATCH /api/v1/orgs/{orgId}/members/{userId}`, `DELETE /api/v1/orgs/{orgId}/members/{userId}`, `GET /api/v1/orgs/{orgId}/members`
- `GET /api/v1/plans`, `GET /api/v1/plans/{code}`, `POST /api/v1/plans`, `PUT /api/v1/plans/{code}`, `PATCH /api/v1/plans/{code}/status`
- `POST /api/v1/subscriptions`, `GET /api/v1/subscriptions/{id}`, `GET /api/v1/orgs/{orgId}/subscriptions`, `POST /api/v1/subscriptions/{id}/change-plan`, `POST /api/v1/subscriptions/{id}/cancel`, `POST /api/v1/subscriptions/{id}/reactivate`, `GET /api/v1/subscriptions/{id}/history`
- `POST /api/v1/invoices/renew/{subscriptionId}`, `GET /api/v1/invoices/{invoiceId}`, `GET /api/v1/orgs/{orgId}/invoices`, `POST /api/v1/invoices/{invoiceId}/pay`, `POST /api/v1/invoices/{invoiceId}/retry`, `POST /api/v1/invoices/{invoiceId}/void`
- `GET /api/v1/orgs/{orgId}/payments`, `GET /api/v1/invoices/{invoiceId}/payments`
- `POST /api/v1/webhooks/mock`, `GET /api/v1/webhooks/events`, `POST /api/v1/webhooks/events/{id}/retry`
- `POST /api/v1/orgs/{orgId}/usage`, `GET /api/v1/orgs/{orgId}/usage/summary`, `GET /api/v1/orgs/{orgId}/usage/history`
- `POST /api/v1/admin/jobs/run`

## 5. How to Add New Functionality Safely
1. Update Flyway SQL in a new `V<N>__<description>.sql` migration; never edit already-applied migrations (`V1__init.sql`).
2. Update or add JPA entities and verify Hibernate `ddl-auto=validate` passes in tests.
3. Add explicit DTOs in `com.acme.saas.dto` with Jakarta Validation annotations.
4. Implement business rules in `service/`, keeping controllers thin.
5. Add unit tests (`*Test`), integration tests (`*IntegrationTest`), failure-path tests, and update `docs/IMPLEMENTATION_STATUS.md` and `docs/PROJECT_CONTEXT.md`.

## 6. Definition of Done for Any Feature
A feature is complete ONLY when:
- Database schema + Flyway migration + JPA validation pass.
- Business rules, state transitions, and RBAC/ownership checks are enforced.
- Idempotency and failure cases are handled without silent data corruption.
- Unit, integration, and failure tests pass via `mvn test` (and Checkstyle/SpotBugs/JaCoCo checks pass).
- Documentation accurately reflects the implemented behavior.
