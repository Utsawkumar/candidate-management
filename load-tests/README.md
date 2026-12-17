# Load Testing Guide

This directory contains a reproducible `k6` load-testing suite covering realistic CRUD, search/filter, and cursor pagination operations.

## Prerequisites

- Running PostgreSQL 16 and Candidate Management API (`docker compose up -d --build`)
- [k6](https://k6.io/docs/get-started/installation/) installed locally or run via Docker (`grafana/k6`)

> Note: When benchmarking application and PostgreSQL throughput from a single k6 client IP, disable or raise the per-IP rate limiter (`RATE_LIMIT_ENABLED=false`) so requests measure API/DB capacity rather than intentional `429` throttling. Keep rate limiting enabled in production.

## Scenarios

| Scenario | Command | Purpose |
|---|---|---|
| Baseline | `SCENARIO=baseline k6 run load-tests/k6/candidates-load-test.js` | 5 VUs for 1m to establish warm baseline latency and error rate |
| Normal | `SCENARIO=normal k6 run load-tests/k6/candidates-load-test.js` | Ramp 5 → 25 VUs over 3m |
| Peak | `SCENARIO=peak k6 run load-tests/k6/candidates-load-test.js` | Ramp 10 → 75 VUs over 3m |
| Stress | `SCENARIO=stress k6 run load-tests/k6/candidates-load-test.js` | Step 50 → 100 → 150 → 200 VUs to identify saturation/breaking point |
| Spike | `SCENARIO=spike k6 run load-tests/k6/candidates-load-test.js` | Sudden jump 10 → 150 VUs |
| Endurance | `SCENARIO=endurance k6 run load-tests/k6/candidates-load-test.js` | Sustained 30 VUs for 15m to detect connection/memory leaks |

## Metrics to Record

- `http_req_duration`: average, `p(95)`, `p(99)`
- `http_reqs`: requests/sec throughput
- `api_errors`: failed checks rate
- `/actuator/metrics/hikaricp.connections.active` and `hikaricp.connections.pending`
- `/actuator/metrics/jvm.memory.used` and `process.cpu.usage`
- PostgreSQL `pg_stat_statements` / `EXPLAIN (ANALYZE, BUFFERS)` for top queries
