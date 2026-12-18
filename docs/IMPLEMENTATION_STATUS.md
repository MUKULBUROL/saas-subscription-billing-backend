# Implementation Status

> Verified against actual implementation and automated test runs (`mvn verify`).

| Feature Area | Status | Evidence & Notes |
|---|---|---|
| **1. Customer & Organization Management** | Implemented and tested | Registration, `/me` profile & updates, org creation, billing settings (`PATCH /api/v1/orgs/{orgId}`), role-based memberships (`OWNER`, `ADMIN`, `MEMBER`), duplicate slug/membership protection, strict tenant isolation. |
| **2. Authentication & Authorization** | Implemented and tested | BCrypt password hashing, HMAC-SHA256 bearer tokens with `jti` & `tokenVersion`, `/logout` revocation, `/logout-all` session invalidation, platform RBAC (`USER`, `ADMIN`), `401` vs `403` handlers, zero secret/hash leakage. |
| **3. Plans & Pricing** | Implemented and tested | Plan CRUD (`POST`, `PUT`, `PATCH /status`), currency, trial days, included/extra seat pricing, API/storage limits, pagination & filtering, and pure `BigDecimal` (`RoundingMode.HALF_UP`) pricing & proration calculations. |
| **4. Subscription Management** | Implemented and tested | Trial & active subscription creation with `Idempotency-Key`, state machine transitions (`TRIALING`, `ACTIVE`, `PAST_DUE`, `CANCELLED`), plan/seat upgrades with proration invoices, immediate/period-end cancellation, reactivation, and `subscription_history` audit logs. |
| **5. Invoices** | Implemented and tested | Sequential invoice numbers (`INV-YYYYMM-XXXXXXXX`), immutable `invoice_line_items` snapshots unaffected by later plan price edits, subtotal/discount/tax/total, due dates, voiding, and paginated history. |
| **6. Payments** | Implemented and tested | Provider-independent `PaymentProvider` interface + `DeterministicMockPaymentProvider` (`SUCCEEDED`, `DECLINED`, `PENDING`, `FAILED`), duplicate-payment & optimistic-lock protection, raw card rejection, retry tracking & limits. |
| **7. Webhooks** | Implemented and tested | HMAC-SHA256 signature verification, `webhook_events` persistence, `(provider, external_event_id)` deduplication, isolated `REQUIRES_NEW` processing, exponential backoff retries (`FAILED_RETRYABLE`), and `DEAD_LETTER` handling. |
| **8. Background Tasks** | Implemented and tested | Idempotent `BillingJobService` (`@Scheduled` + `POST /api/v1/admin/jobs/run`) for trial expiration, cycle renewals without duplicate invoices, payment retries, and webhook retries. |
| **9. Usage & Plan Limits** | Implemented and tested | Idempotent `usage_records` ingestion (`api_calls`, `storage_mb`), period aggregation, limit enforcement, and usage history. |
| **10. API Quality, Docs & DX** | Implemented and tested | `/api/v1` versioning, DTO-only endpoints, Bean Validation, `ApiErrorResponse`, `PageResponse`, OpenAPI 3 (`/v3/api-docs`, Swagger UI), Actuator health, rate limiting, CORS, Flyway `V1`+`V2`, `Dockerfile`, `docker-compose.yml`, `.env.example`, Checkstyle, and JaCoCo. |
| **External Live Payment Gateways (Stripe/Razorpay)** | Blocked by external credentials | Out of scope for no-credentials MVP; pluggable via `com.acme.saas.provider.PaymentProvider`. |
