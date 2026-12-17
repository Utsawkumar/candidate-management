# AI-Assisted Development Notes

## Where I Used AI

I used AI coding assistants during development as a pair-programming tool to speed up boilerplate and stress-test design choices:

- **Project scaffolding:** Outlining the layered enterprise package layout (`config`, `controller`, `dto`, `entity`, `exception`, `filter`, `mapper`, `repository`, `service`, `specification`, `util`), Maven dependencies, and Spring profiles (`dev`, `prod`, `test`).
- **Database and query design:** Comparing PostgreSQL indexing options for substring search (`pg_trgm` GIN vs full-text `tsvector`) and reviewing keyset cursor pagination patterns in Spring Data JPA.
- **Boilerplate and tests:** Drafting initial DTO records, RFC 9457 `ProblemDetail` mappings, security filter scaffolding, and baseline unit/`@WebMvcTest` cases, plus the `k6` load-test script.
- **Documentation review:** Structuring the README and design notes cleanly.

## How I Used It

Instead of generating the whole project in one shot, I worked feature by feature:
1. Built the core CRUD and JPA Specification search first, then reviewed SQL behavior and edge cases.
2. Added security hardening, observability, and optimistic locking iteratively after inspecting what was missing from the initial setup.
3. Used AI to review potential OWASP and Hibernate pitfalls (for example, `N+1` lazy collection fetches and missing exception handlers).

## How I Validated the Output

Every AI-suggested change was reviewed against actual Spring Boot 3.4 / Hibernate 6 / PostgreSQL 16 behavior and verified with automated checks:

- **Compilation and unit/slice tests:** Ran `mvn test` across unit tests (`CandidateTest`, `CandidateRequestValidationTest`, `CandidateCursorTest`, `CandidateServiceTest`, `SecurityAndFilterUnitTest`) and `@WebMvcTest` security/API tests (`CandidateControllerSecurityWebMvcTest`).
- **Contract and error verification:** Checked that invalid UUIDs, invalid enum query params, malformed JSON, oversized payloads (`>64 KB`), and missing auth all return consistent `application/problem+json` responses without leaking internal details.
- **Migration safety:** Verified that Flyway changes were added as an additive `V2` migration without altering `V1`.

## Changes I Made to AI-Generated Output

1. **Replaced `JOIN` + `DISTINCT` with `EXISTS` in `CandidateSpecifications`:** The initial skill filter joined `candidate_skills` and set `criteriaQuery.distinct(true)`. I switched it to a correlated `EXISTS` subquery so pagination counts stay accurate without row multiplication or extra `DISTINCT` sorting.
2. **Fixed `N+1` queries on `skills`:** The initial `@ElementCollection(fetch = FetchType.LAZY)` triggered a separate query per candidate row during paginated searches. I added `@BatchSize(size = 100)` on `Candidate.skills` (since `JOIN FETCH` with pagination forces Hibernate to paginate in memory).
3. **Closed the optimistic-locking gap:** The initial entity had `@Version`, but neither the response DTO nor `PUT` accepted or returned a version. I exposed `version` and `ETag` headers and enforced `If-Match` / body `version` checks in `CandidateService` (`409 Conflict` on stale updates).
4. **Fixed missing MVC exception mappings:** Invalid UUID path variables and invalid `CandidateStatus` query parameters originally fell through to the catch-all `500` handler. I added explicit `400 Bad Request` handlers for `MethodArgumentTypeMismatchException`, `MissingServletRequestParameterException`, and parameter-level `ConstraintViolationException`.
5. **Added a bounded Docker check for integration tests:** On Windows with an unresponsive Docker named pipe, `@Testcontainers(disabledWithoutDocker = true)` hung instead of skipping. I added `PostgresAvailableCondition` with a 5-second timeout and an optional `TEST_DATABASE_URL` override for external PostgreSQL 16.

## AI Recommendations I Chose Not to Follow

- **Redis-backed distributed rate limiting and caching:** Adding Redis for an assignment-sized REST API introduces infrastructure overhead without measured traffic to justify it. I implemented a bounded-memory in-process token bucket (`RateLimitFilter`) for single-node protection and documented moving rate limiting to an API gateway or Redis if deployed across multiple replicas.
- **Elasticsearch / OpenSearch for candidate search:** Unnecessary operational complexity at this stage; PostgreSQL `pg_trgm` GIN indexes keep search transactional and inside one database.
- **MapStruct + extra service/DAO interfaces:** With one primary aggregate (`Candidate`), a lightweight explicit `CandidateMapper` utility and direct `CandidateService` -> `CandidateRepository` wiring keep mapping clean and stack traces easy to debug without annotation-processor complexity.
- **H2 in-memory fallback for integration tests:** H2 diverges from PostgreSQL on `pg_trgm`, `TIMESTAMPTZ`, `CHECK` constraints, and `ON DELETE CASCADE`, so I kept integration tests strictly on PostgreSQL 16 (via Testcontainers or `TEST_DATABASE_URL`).
