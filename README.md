# SaaS Subscription & Billing Backend

A complete, modular-monolith **SaaS Subscription & Billing Backend** built with **Java 21**, **Spring Boot 3.4**, **PostgreSQL 16**, **Flyway**, **Spring Data JPA**, **Spring Security**, and **OpenAPI 3**.

Designed for reliability, strict multi-tenant isolation, `BigDecimal` monetary precision, idempotency, and zero-credential local development/testing. Also serves as the sample customer repository for **Codebase Caretaker**.

---

## Architecture Overview

The codebase follows a clean modular monolith under `com.acme.saas`:

| Layer | Package | Responsibility |
|---|---|---|
| **Controllers** | `com.acme.saas.controller` | Versioned `/api/v1` REST endpoints, Bean Validation, OpenAPI annotations, DTO-only input/output |
| **Services** | `com.acme.saas.service` | Transactional workflows, state machine enforcement, RBAC/tenant checks, `BigDecimal` pricing, idempotency, background jobs |
| **Payment Providers** | `com.acme.saas.provider` | Provider-independent `PaymentProvider` interface + `DeterministicMockPaymentProvider` |
| **Security** | `com.acme.saas.security` | BCrypt hashing, HMAC-SHA256 bearer tokens with `jti` revocation & `tokenVersion`, CORS, sliding-window rate limiting |
| **Models & Repos** | `com.acme.saas.model`, `repository` | JPA entities, optimistic locking (`@Version`), Flyway-validated schema, paginated queries |
| **DTOs & Exceptions** | `com.acme.saas.dto`, `exception` | Immutable Java `record` DTOs, `PageResponse<T>`, `ApiErrorResponse`, `GlobalExceptionHandler` |
| **Migrations** | `src/main/resources/db/migration` | Versioned Flyway SQL (`V1__init.sql`, `V2__mvp_billing_schema.sql`) |

---

## Implemented Features

- **Customer & Organization Management:** User registration/profile, organization creation, billing settings (`billingEmail`, `defaultCurrency`, `taxRateBps`, `autoChargeEnabled`, `invoicePrefix`, `status`), and role-based memberships (`OWNER`, `ADMIN`, `MEMBER`) with strict tenant isolation.
- **Authentication & Authorization:** BCrypt password hashing, HMAC-SHA256 bearer tokens, single-token revocation (`POST /api/v1/auth/logout`), full-session invalidation (`POST /api/v1/auth/logout-all`), platform RBAC (`USER`, `ADMIN`), and `401`/`403` error separation.
- **Plans & Pricing:** Monthly/annual billing, currency, trial periods, included/extra seat pricing, API call & storage limits, plan activation/deactivation, pagination, and pure `BigDecimal` (`RoundingMode.HALF_UP`) calculations.
- **Subscriptions:** Trial & active creation with `Idempotency-Key`, validated state machine (`TRIALING`, `ACTIVE`, `PAST_DUE`, `CANCELLED`), plan/seat upgrades with `BigDecimal` proration, immediate or period-end cancellation, reactivation, and `subscription_history` audit trail.
- **Invoices & Line Items:** Sequential-format invoice numbers (`INV-YYYYMM-XXXXXXXX`), immutable `invoice_line_items` snapshots (unaffected by later plan price updates), subtotal/discounts/tax/total, due dates, voiding, and paginated history.
- **Payments:** Provider-independent `PaymentProvider` interface with `DeterministicMockPaymentProvider` supporting `SUCCEEDED`, `DECLINED` (`pm_decline*`), `PENDING` (`pm_pending*`), and `FAILED` (`pm_fail*` / missing method) without storing raw card numbers or CVVs, plus duplicate-payment prevention and retry limits.
- **Webhooks:** HMAC-SHA256 signed ingestion (`X-Webhook-Signature`), persistent `webhook_events`, deduplication by `(provider, external_event_id)`, isolated `REQUIRES_NEW` dispatch transactions, exponential-backoff retries (`FAILED_RETRYABLE`), and `DEAD_LETTER` handling.
- **Usage & Plan Limits:** Idempotent usage recording (`api_calls`, `storage_mb`), billing-period aggregation, limit enforcement, and usage history.
- **Background Jobs:** Idempotent `BillingJobService` (scheduled + admin-triggerable) for trial conversions, cycle renewals, payment retries, and webhook retries.

---

## Quick Start (Docker Compose)

1. Copy the environment template:
   ```bash
   cp .env.example .env
   ```
2. Start PostgreSQL 16 and the API service:
   ```bash
   docker compose up --build
   ```
3. Verify health & Swagger UI:
   - Health: `http://localhost:8080/actuator/health`
   - Swagger UI: `http://localhost:8080/swagger-ui.html`
   - OpenAPI JSON: `http://localhost:8080/v3/api-docs`

---

## Running Locally & Database Migrations

Flyway runs automatically on application startup (`spring.flyway.enabled=true`) and applies:
- `src/main/resources/db/migration/V1__init.sql`
- `src/main/resources/db/migration/V2__mvp_billing_schema.sql`

With PostgreSQL running locally (matching `.env.example`):
```bash
mvn spring-boot:run
```

---

## Running Tests & Quality Checks

The automated test suite uses **Flyway + H2 (`MODE=PostgreSQL`) + `ddl-auto=validate`** with `DeterministicMockPaymentProvider`—no external database or payment credentials are required.

```bash
# Using local Maven + JDK 21:
mvn verify

# Or using Docker (no local JDK/Maven required):
docker run --rm -v "$(pwd)":/workspace -w /workspace maven:3.9.9-eclipse-temurin-21-alpine mvn verify
```

`mvn verify` executes:
1. Unit, integration, failure/concurrency, and E2E tests (`mvn test`)
2. JaCoCo code coverage report (`target/site/jacoco/index.html`)
3. Checkstyle static checks (`config/checkstyle/checkstyle.xml`)

---

## Key API Endpoints (`/api/v1`)

| Domain | Endpoints |
|---|---|
| **Auth** | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/logout`, `POST /api/v1/auth/logout-all`, `GET /api/v1/auth/me`, `PATCH /api/v1/auth/me` |
| **Organizations** | `POST /api/v1/orgs`, `GET /api/v1/orgs/{orgId}`, `PATCH /api/v1/orgs/{orgId}`, `POST/PATCH/DELETE/GET /api/v1/orgs/{orgId}/members` |
| **Plans** | `GET /api/v1/plans`, `GET /api/v1/plans/{code}`, `POST /api/v1/plans` (`ADMIN`), `PUT /api/v1/plans/{code}` (`ADMIN`), `PATCH /api/v1/plans/{code}/status` (`ADMIN`) |
| **Subscriptions** | `POST /api/v1/subscriptions`, `GET /api/v1/subscriptions/{id}`, `GET /api/v1/orgs/{orgId}/subscriptions`, `POST /api/v1/subscriptions/{id}/change-plan`, `POST /api/v1/subscriptions/{id}/cancel`, `POST /api/v1/subscriptions/{id}/reactivate`, `GET /api/v1/subscriptions/{id}/history` |
| **Invoices & Payments** | `POST /api/v1/invoices/renew/{subscriptionId}`, `GET /api/v1/invoices/{invoiceId}`, `GET /api/v1/orgs/{orgId}/invoices`, `POST /api/v1/invoices/{invoiceId}/pay`, `POST /api/v1/invoices/{invoiceId}/retry`, `POST /api/v1/invoices/{invoiceId}/void`, `GET /api/v1/invoices/{invoiceId}/payments`, `GET /api/v1/orgs/{orgId}/payments` |
| **Webhooks** | `POST /api/v1/webhooks/mock`, `GET /api/v1/webhooks/events` (`ADMIN`), `POST /api/v1/webhooks/events/{id}/retry` (`ADMIN`) |
| **Usage** | `POST /api/v1/orgs/{orgId}/usage`, `GET /api/v1/orgs/{orgId}/usage/summary`, `GET /api/v1/orgs/{orgId}/usage/history` |
| **Admin Jobs** | `POST /api/v1/admin/jobs/run` (`ADMIN`) |

### Example Usage

```bash
# 1. Register
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"founder@acme.io","password":"StrongPass123!","displayName":"Founder"}'

# 2. List active plans
curl -s "http://localhost:8080/api/v1/plans?active=true"
```

---

## Documentation

- [Project Context](docs/PROJECT_CONTEXT.md)
- [Agent Implementation Prompt](docs/AGENT_IMPLEMENTATION_PROMPT.md)
- [Implementation Status](docs/IMPLEMENTATION_STATUS.md)
