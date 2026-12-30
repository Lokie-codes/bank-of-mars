# Bank of Mars — Load Test & Stress Benchmark Harness

## Prerequisites
- **Option A (No k6 required — recommended locally):** Docker Desktop running (PostgreSQL 16 Testcontainer) + Java 21 + Maven 3.9+.
- **Option B (k6 via Docker):** Docker Desktop running (`grafana/k6:latest`).
- Grafana dashboards auto-provision at `http://localhost:3000` (`admin` / `admin`).

## 1. Runnable Local Stress Benchmark (No `k6` CLI Needed)
Runs real concurrent double-entry ledger bursts (16 virtual threads on PG16 non-owner `bom_app`), Ed25519 sign/verify bursts, and invariant checks (zero ledger imbalance, zero negative non-overdraft balances), exporting `results/java-bench-measured.json`:
```powershell
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16
```

To benchmark a live running HTTP server (including `/status`, `/time/now`, `/earth-link/status`, and optional authenticated `/analytics/overview`, `/logs`, `/audit`):
```powershell
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode http -BaseUrl "http://localhost:8080/api/v1" -AccessToken "<JWT>" -Requests 200 -Concurrency 16
```

## 2. Start the Pinned Observability + Load Stack
```powershell
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml up -d --build
```
To test ADR-005 hot-row sharding A/B:
```powershell
$env:BOM_SYSTEM_ACCOUNT_SHARDS = "16"
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml up -d mars-app
```

## 3. Run Normal / High / Intense / Ops-Analytics Load Tiers (Dockerized k6)
```powershell
.\backend\bom-load-harness\run-load-suite.ps1 `
  -AccessToken "<JWT>" `
  -FromAccountId "<SENDER_UUID>" `
  -ToAccountId "<RECIPIENT_UUID>"
```
Or pass `-DurationOverride "30s"` for a fast smoke run. The new `k6/ops-and-analytics.js` script exercises `/status`, `/time/now`, `/earth-link/status`, `/analytics/overview`, `/logs`, and `/audit`.

## 4. View Results
- **Live telemetry:** Grafana `http://localhost:3000` (5 dashboards across Prometheus, Tempo, and Loki, including `bank-of-mars-load.json`).
- **Measured Java benchmark:** `results/java-bench-measured.json`.
- **Saved k6 JSON outputs:** `results/normal.json`, `results/high.json`, `results/intense.json`, and `results/load-report-*.json`.
