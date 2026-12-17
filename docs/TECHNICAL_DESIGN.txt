# Technical Design

## Overview

The Candidate Management API is a stateless Spring Boot 3.4 REST service backed by PostgreSQL 16 and Flyway. The goal is to keep the codebase clean and easy to follow while covering real production concerns: data integrity, predictable query plans, security boundaries, clear error contracts, and observability.

## Architecture

I kept the application as a **stateless modular monolith** using an enterprise Spring Boot layered package layout (`config`, `filter`, `controller`, `dto`, `mapper`, `service`, `repository`, `specification`, `entity`, `exception`, `util`) rather than splitting into microservices:

1. **HTTP Filters (`filter`):**
   - `CorrelationIdFilter` runs first (`HIGHEST_PRECEDENCE`), validates or generates `X-Request-Id` (blocking CRLF log injection), binds it to SLF4J `MDC`, and logs PII-free request summaries (`method`, `path`, `status`, `durationMs`).
   - `RequestSizeLimitFilter` enforces a 64 KB cap on request bodies for both `Content-Length` and chunked streams (`413 Payload Too Large`).
   - `RateLimitFilter` applies a bounded-memory per-IP token bucket (`429 Too Many Requests` + `Retry-After`), skipping `/actuator/health/**` probes.
2. **Security & Config (`config`):**
   - Stateless Spring Security (`SessionCreationPolicy.STATELESS`) with HTTP Basic and BCrypt (`BCryptPasswordEncoder(10)`).
   - Role-based access control: `READER` can call `GET /api/v1/candidates/**`; `ADMIN` can call all CRUD endpoints and non-health `/actuator/**` endpoints.
   - `AppSecurityProperties` fails startup in `prod` (`require-strong-credentials: true`) if credentials are missing, short (`< 12` chars), or match known dev defaults.
   - Security headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `CSP`, `Cache-Control`) and profile-gated Swagger UI (`app.openapi.public=false` in `prod`).
3. **Controller, DTO & Mapper (`controller`, `dto`, `mapper`):**
   - `CandidateController` handles HTTP mapping, Jakarta Bean Validation, allowlisted sort fields (`CandidateSortField`), `ETag` response headers, and `If-Match` parsing.
   - Java `record` DTOs (`CandidateRequest`, `CandidateResponse`, `PagedResponse`, `CursorPageResponse`) isolate the API contract from JPA entities via explicit `CandidateMapper` methods.
4. **Service Layer (`service`, `util`):**
   - `CandidateService` owns `@Transactional` boundaries (`readOnly = true` for reads), optimistic locking version checks, bounded offset pagination (`page <= 10,000`, `size <= 100`), and keyset cursor pagination (`CandidateCursor`).
5. **Persistence & Exceptions (`repository`, `specification`, `entity`, `exception`):**
   - `CandidateRepository` uses Spring Data JPA + `JpaSpecificationExecutor` with parameterized Criteria queries (`CandidateSpecifications`).
   - `GlobalExceptionHandler` + `ProblemDetailWriter` standardize all errors (MVC, validation, security `401`/`403`, `413`, `429`) to RFC 9457 `application/problem+json`.

## Data Model & PostgreSQL Design

- **`candidates` table:** Uses `UUID` primary keys (avoiding sequential ID enumeration), `version BIGINT` for `@Version` optimistic locking, normalized lowercase `email` with both `UNIQUE (email)` and `UNIQUE INDEX uk_candidates_email_lower ON candidates (LOWER(email))`, and `TIMESTAMPTZ` audit timestamps.
- **`candidate_skills` table:** Normalized lowercase skills stored in an `@ElementCollection` table with `ON DELETE CASCADE` and composite PK `(candidate_id, skill)`.
- **Flyway ownership:** `V1` creates the base schema; `V2` adds `pg_trgm` GIN indexes on `LOWER(first_name)`, `LOWER(last_name)`, `LOWER(email)`, and `LOWER(location)` so `LIKE '%term%'` searches avoid sequential table scans, plus `(created_at DESC, id DESC)` and `(status, created_at DESC, id DESC)` indexes and `CHECK` constraints (`status`, non-blank fields, normalized lowercase email/skills).
- **Hibernate `ddl-auto: validate` + `open-in-view: false`:** Prevents accidental schema drift and ensures no lazy queries happen during JSON serialization.

## Key Performance & Correctness Decisions

- **Solving `N+1` without breaking pagination:** Using `JOIN FETCH` on `skills` with a `Pageable` query forces Hibernate to paginate in memory (`HHH90003004`). Instead, `@BatchSize(size = 100)` on `Candidate.skills` keeps SQL `LIMIT/OFFSET` intact and loads skills for the entire page in one batched `IN (...)` query.
- **`EXISTS` instead of `JOIN` + `DISTINCT`:** Filtering by `skill` via a correlated `EXISTS` subquery avoids duplicate parent rows, keeps `COUNT(*)` accurate, and lets PostgreSQL use `idx_candidate_skills_skill` via a semi-join.
- **Offset + Keyset Cursor Pagination:** `GET /api/v1/candidates` preserves standard page-numbered results for UI tables, while `GET /api/v1/candidates/cursor` uses `FluentQuery.limit(size + 1)` with `(createdAt, id)` keyset comparison—skipping both `OFFSET` scans and `COUNT(*)` queries for deep traversal.
- **End-to-end Optimistic Locking:** `GET`/`POST`/`PUT` return `version` and `ETag`; `PUT`/`DELETE` accept `If-Match` (or body `version`) and return `409 Conflict` if another request modified the row first.
- **Connection Pool & Timeouts:** HikariCP is bounded (`maximum-pool-size: 20`, `connection-timeout: 3000ms`, `leak-detection-threshold: 10000ms`), and PostgreSQL JDBC sets `statement_timeout=5000ms` and `lock_timeout=2000ms` so slow or locked queries fail fast instead of exhausting the pool.

## Testing Strategy

- **Unit tests:** Cover entity normalization (`CandidateTest`), Bean Validation (`CandidateRequestValidationTest`), cursor encoding (`CandidateCursorTest`), service business rules/conflicts/bounds (`CandidateServiceTest`), and rate-limit/payload-size filters (`SecurityAndFilterUnitTest`).
- **WebMvc & Security tests:** `CandidateControllerSecurityWebMvcTest` exercises the full Spring Security filter chain, `ADMIN` vs `READER` RBAC, RFC 9457 error shapes (`400`, `401`, `403`, `404`, `409`, `413`, `500`), CRLF correlation-ID sanitization, `ETag`/`If-Match`, and SQL injection inputs without requiring Docker.
- **PostgreSQL Integration tests:** `CandidateApiIntegrationTest` runs against real PostgreSQL 16 (Testcontainers `postgres:16-alpine` or `TEST_DATABASE_URL`) verifying Flyway `V1`+`V2`, `pg_trgm` indexes, Hibernate SQL statement counts (`<= 3` statements per search page), optimistic locking conflicts, and cursor pagination.

## Scaling Evolution (If Traffic & Data Grow Substantially)

If users, request volume, and candidate records grow by orders of magnitude:

1. **Replace per-request BCrypt HTTP Basic with OAuth2 / JWT:** Executing BCrypt on every stateless request is intentionally CPU-expensive (~100+ ms/request at cost 10). Moving authentication to an external IdP (OIDC/OAuth2) with signed JWT verification cuts auth CPU overhead to sub-millisecond levels.
2. **Scale Stateless Replicas + Pool Math:** Run multiple API instances behind a load balancer using `/actuator/health/readiness` and graceful shutdown (`30s`). Size `DB_POOL_MAX_SIZE` across replicas so `(replicas * pool_size) + overhead <= PostgreSQL max_connections`, or place PgBouncer in front of PostgreSQL.
3. **Move Rate Limiting to the Edge / Redis:** Replace the per-instance `RateLimitFilter` with API gateway rate limiting (or Redis-backed token buckets) so limits apply consistently across all replicas.
4. **Read Replicas for Search Traffic:** Candidate recruiting workloads are typically read/search-heavy. Route search/list queries (`@Transactional(readOnly = true)`) to PostgreSQL read replicas while keeping writes (`POST`/`PUT`/`DELETE`) on the primary (accepting small replication lag on search).
5. **Dedicated Search Index (When Postgres Trigram Latency Grows):** Once `candidates` reaches tens of millions of rows or needs relevance ranking, typo tolerance, and faceted skill aggregations, replicate changes to OpenSearch/Elasticsearch rather than overloading PostgreSQL GIN indexes.
6. **Table Partitioning & Archival:** Partition `candidates` by a real lifecycle/retention boundary (e.g., range by `created_at` or active vs archived status) once `VACUUM` and index sizes justify it, and enforce GDPR/privacy retention policies.
7. **Asynchronous Downstream Processing:** When candidate creation/updates trigger resume parsing, email notifications, or webhook integrations, write domain events via a transactional outbox table and publish to Kafka/RabbitMQ so HTTP requests stay fast.
8. **Modular Split Only When Justified:** Keep the modular monolith until independent scaling profiles (e.g., heavy ML/resume ingestion vs CRUD API) or separate team ownership justify extracting a separate service.
