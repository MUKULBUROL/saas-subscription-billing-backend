# SaaS Subscription Management Backend

Reference Java 21 / Spring Boot 3.4 target repository for **Codebase Caretaker**.

## Features
- **Users & Organizations:** Account registration, stateless HMAC token authentication, organization creation, and role-based memberships (`OWNER`, `ADMIN`, `MEMBER`).
- **Subscription Plans & Lifecycle:** Plan catalog, subscription creation, upgrades with seat/proration quotes, cancellation, and renewal.
- **Invoices & Payment Records:** Billing calculation, invoice issuance, payment recording, and status lifecycle.
- **Persistence & Tests:** PostgreSQL schema migration (`V1__init.sql`), Spring Data JPA, and JUnit 5 + MockMvc tests (using H2 PostgreSQL mode in test profile).

## Branches
- `main`: **Baseline** version containing documented, intentional engineering issues for Codebase Caretaker evaluation.
- `healthy-reference`: **Healthy reference** implementation with issues resolved and full unit/regression coverage.

## Running Tests (Local JDK/Maven or Docker)
```bash
# Using Docker (recommended if Maven/JDK 21 are not installed locally)
docker run --rm -v "$(pwd)":/workspace -w /workspace maven:3.9.9-eclipse-temurin-21-alpine mvn test
```
