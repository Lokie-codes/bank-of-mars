# Load & Stress Benchmark Harness

Local benchmarking toolkit for `bom-mars-core`: a Java/Testcontainers PG16 + Ed25519 stress harness (no `k6` CLI required) plus Dockerized `k6` traffic tiers.

## Prerequisites

- **Java PG16 stress mode:** Docker, Java 21, Maven 3.9+.
- **HTTP benchmark mode (Bash):** `bash`, `python3` (or `python`).
- **k6 tiers:** Docker (`grafana/k6:latest`). Grafana auto-provisions at `http://localhost:3000` (`admin`/`admin`).

## Usage (Bash)

```bash
# 1. Local PG16 double-entry + Ed25519 stress burst (no running server needed)
./backend/bom-load-harness/run-stress-bench.sh --mode java-pg16

# 2. HTTP benchmark against a running Mars Core API (default port 18080)
./backend/bom-load-harness/run-stress-bench.sh \
  --mode http \
  --base-url "http://localhost:18080/api/v1" \
  --access-token "<JWT>" \
  --requests 200 \
  --concurrency 16

# 3. Optional load stack overlay (set BOM_SYSTEM_ACCOUNT_SHARDS=16 for ADR-005 sharding A/B)
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml up -d --build

# 4. Dockerized k6 suite (pass --duration-override "30s" for a quick smoke run)
./backend/bom-load-harness/run-load-suite.sh \
  --access-token "<JWT>" \
  --from-account-id "<SENDER_UUID>" \
  --to-account-id "<RECIPIENT_UUID>"
```

<details>
<summary>Windows (PowerShell)</summary>

```powershell
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode java-pg16
.\backend\bom-load-harness\run-stress-bench.ps1 -Mode http -BaseUrl "http://localhost:18080/api/v1" -AccessToken "<JWT>" -Requests 200 -Concurrency 16
.\backend\bom-load-harness\run-load-suite.ps1 -AccessToken "<JWT>" -FromAccountId "<SENDER_UUID>" -ToAccountId "<RECIPIENT_UUID>" -DurationOverride "30s"
```

</details>

## Outputs

All outputs are written locally under `results/` (gitignored, not committed):
- `results/java-bench-measured.json` — concurrent ledger TPS, p50/p95/p99, zero-imbalance check, Ed25519 ops/s.
- `results/http-bench-measured.json` — live endpoint latency percentiles and status breakdown.
- `results/{normal,high,intense}.json` & `results/load-report-*.json` — `k6` tier exports.
