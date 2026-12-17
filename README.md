# Candidate Management API

A production-minded Java 22 / Spring Boot 3.4 REST API for creating, viewing, updating, deleting, searching, and filtering candidate records backed by PostgreSQL 16 and Flyway.

## Technology Stack

- **Runtime & Language:** Java 22
- **Framework:** Spring Boot 3.4.5 (Web, Data JPA / Hibernate, Validation, Security, Actuator)
- **Database & Migrations:** PostgreSQL 16, HikariCP, Flyway (`V1` + `V2`)
- **Observability:** Micrometer, Prometheus registry (`/actuator/prometheus`), correlation ID MDC filter, structured JSON logging (`prod` profile)
- **API Docs:** Springdoc OpenAPI / Swagger UI (`2.8.6`)
- **Testing:** JUnit 5, Mockito, Spring Security Test, MockMvc (`@WebMvcTest`), Testcontainers (`postgres:16-alpine`)
- **Load Testing & Packaging:** k6, multi-stage Docker & Docker Compose

## Architecture Overview

The application is a stateless modular monolith with clear separation of concerns:

- **Filters (`config`):** `CorrelationIdFilter` (sanitizes/propagates `X-Request-Id` into MDC and logs PII-free request summaries), `RequestSizeLimitFilter` (enforces 64 KB body cap on both `Content-Length` and chunked bodies), `RateLimitFilter` (bounded token-bucket IP limiter returning `429` + `Retry-After`).
- **Security (`config`):** Stateless Spring Security HTTP Basic with BCrypt, RBAC (`ADMIN` vs `READER`), fail-fast strong credential checks in `prod`, strict HTTP security headers, explicit CORS configuration, and RFC 9457 JSON responses for `401`/`403`.
- **Controller (`candidate`):** Validates request DTOs, query params, allowlisted sort fields, and `If-Match` / `ETag` optimistic-locking headers.
- **Service (`candidate`):** Owns transaction boundaries, normalization, optimistic concurrency enforcement, bounded offset pagination, and keyset cursor pagination.
- **Repository & Specifications (`candidate`):** Spring Data JPA + Specifications using parameterized criteria, `EXISTS` subqueries for skill filtering (no `JOIN` + `DISTINCT` multiplication), and `@BatchSize(size = 100)` to eliminate N+1 `candidate_skills` queries.
- **Error Handling (`common`):** `GlobalExceptionHandler` + `ProblemDetailWriter` returning consistent RFC 9457 `application/problem+json` responses without leaking stack traces or SQL details.

## Prerequisites

- JDK 22 (`JAVA_HOME` pointing to JDK 22)
- Maven 3.9+
- Docker Desktop / Docker Engine (for PostgreSQL 16, Docker Compose, and Testcontainers)
- Optional: `k6` for running load tests

## Configuration & Profiles

| Profile | Purpose | Key Behavior |
|---|---|---|
| `dev` (default) | Local development | Local Docker Compose DB defaults, public Swagger UI, relaxed dev credentials (`admin` / `local-dev-only-change-me`, `reader` / `local-reader-only-change-me`) |
| `prod` | Production deployment | Requires `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `APP_USERNAME`, `APP_PASSWORD` (min 12 chars, no weak defaults); Swagger restricted to `ADMIN`; structured Logstash JSON console logging |
| `test` | Automated tests | Isolated test credentials and rate limits |

Important environment variables:
- `SPRING_PROFILES_ACTIVE` (`dev` or `prod`)
- `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `DB_POOL_MAX_SIZE` (default `20`), `DB_POOL_MIN_IDLE` (default `5`), `DB_STATEMENT_TIMEOUT_MS` (default `5000`), `DB_LOCK_TIMEOUT_MS` (default `2000`)
- `APP_USERNAME`, `APP_PASSWORD`, `APP_READER_USERNAME`, `APP_READER_PASSWORD`
- `CORS_ALLOWED_ORIGINS` (empty by default = cross-origin denied)
- `RATE_LIMIT_ENABLED`, `RATE_LIMIT_RPM`, `RATE_LIMIT_BURST`

## Running Locally

### Option 1: Full Stack with Docker Compose

```bash
docker compose up -d --build
```

### Option 2: PostgreSQL in Docker + Local Maven

1. Start PostgreSQL:
   ```bash
   docker compose up -d postgres
   ```
2. Run the API:
   ```bash
   mvn spring-boot:run
   ```
3. Swagger UI (enabled in `dev` profile):
   `http://localhost:8080/swagger-ui.html`
4. Health & Metrics:
   - `http://localhost:8080/actuator/health` (public)
   - `http://localhost:8080/actuator/prometheus` (`ADMIN` role)

## Running Tests

```bash
mvn test
```

- Unit tests and `@WebMvcTest` security/API tests run without Docker.
- PostgreSQL integration tests (`CandidateApiIntegrationTest`) run against Testcontainers `postgres:16-alpine` when Docker responds, or against an external PostgreSQL 16 database if `TEST_DATABASE_URL` (`TEST_DATABASE_USERNAME`, `TEST_DATABASE_PASSWORD`) is provided. If Docker is unavailable/unresponsive and `TEST_DATABASE_URL` is unset, PostgreSQL integration tests skip cleanly within 5 seconds rather than hanging.

## API Endpoints

Base path: `/api/v1/candidates`

| Method | Endpoint | Roles | Description |
|---|---|---|---|
| `POST` | `/api/v1/candidates` | `ADMIN` | Create candidate (returns `201`, `Location`, `ETag`) |
| `GET` | `/api/v1/candidates/{id}` | `READER`, `ADMIN` | Get candidate by UUID (returns `ETag`) |
| `PUT` | `/api/v1/candidates/{id}` | `ADMIN` | Replace candidate (supports `If-Match` / `version` optimistic locking) |
| `DELETE` | `/api/v1/candidates/{id}` | `ADMIN` | Delete candidate (supports optional `If-Match`) |
| `GET` | `/api/v1/candidates` | `READER`, `ADMIN` | Bounded offset search (`page` 0–10000, `size` 1–100, `sortBy` in `createdAt`, `yearsExperience`, `lastName`) |
| `GET` | `/api/v1/candidates/cursor` | `READER`, `ADMIN` | Keyset cursor search (`size` 1–100, `cursor` token) avoiding `OFFSET` and `COUNT(*)` |

Search example:

```http
GET /api/v1/candidates?q=grace&location=new%20york&minExperience=5&maxExperience=20&skill=java&status=SCREENING&page=0&size=20&sortBy=createdAt&sortDir=desc
```

## Security & Privacy Considerations

- **Stateless HTTP Basic Trade-off:** Per-request BCrypt verification adds significant CPU latency (~100+ ms/request at cost 10). For high-throughput production workloads, replace HTTP Basic with signed JWT/OAuth2 Bearer tokens or an API gateway / short-lived verified token cache.
- **Least-Privilege DB Access:** In production, provision a dedicated application PostgreSQL role with DML permissions only (run Flyway migrations under a separate migration role if strict schema-DDL separation is required).
- **Rate Limiting:** In-memory per-instance token-bucket rate limiting protects a single instance; in horizontally scaled deployments behind a load balancer, enforce distributed rate limiting at the ingress/API gateway.
- **PII Handling:** Candidate records contain personal data. Request logs record only HTTP method, path, status, latency, and `correlationId` — never query parameters, headers, credentials, or bodies.

## Horizontal Scaling Strategy

1. **Stateless API Tier:** Run multiple replicas behind a TLS-terminating load balancer using `/actuator/health/readiness` and `/actuator/health/liveness` probes with graceful shutdown (`30s`).
2. **Database Connection Math:** Size `DB_POOL_MAX_SIZE` across replicas so `(replicas * DB_POOL_MAX_SIZE) + admin_overhead <= PostgreSQL max_connections`.
3. **Deep Pagination & Indexing:** Prefer `/api/v1/candidates/cursor` for deep traversal; `V2` adds `pg_trgm` GIN indexes for substring `LIKE` filters and composite `(created_at DESC, id DESC)` / `(status, created_at DESC, id DESC)` indexes.
4. **Next Bottleneck Steps (Only When Measured):** Add PostgreSQL read replicas for read-heavy search traffic, offload complex search to a dedicated search index if trigram GIN latency degrades, and partition `candidates` only when table size/retention measurements justify it.

## Load Testing

See [load-tests/README.md](load-tests/README.md) and [load-tests/k6/candidates-load-test.js](load-tests/k6/candidates-load-test.js) for reproducible `baseline`, `normal`, `peak`, `stress`, `spike`, and `endurance` k6 scenarios.

## Known Limitations

- In-memory `UserDetailsService` and per-instance `RateLimitFilter` are single-node mechanisms; production multi-replica deployments should use an external IdP (OAuth2/OIDC) and edge/gateway rate limiting.
- PostgreSQL integration tests and `k6` load tests require a working Docker daemon (or external PostgreSQL 16 + `k6` binary) to execute end-to-end.
