# Bank of Mars — Load Test & Observability Harness

## Prerequisites
- Docker Desktop running (pinned overlay sized for **12 vCPU / ~7.4 GiB Docker RAM** -> `6.0 GiB` budget).
- Grafana dashboard auto-provisions at `http://localhost:3000` (`admin` / `admin`) → **Bank of Mars — Load & Settlement Telemetry**.

## 1. Start the Pinned Stack
```powershell
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml up -d --build
```
To test ADR-005 hot-row sharding A/B:
```powershell
$env:BOM_SYSTEM_ACCOUNT_SHARDS = "16"
docker compose -f backend/infra/docker-compose.yml -f backend/infra/docker-compose.load.yml up -d mars-app
```

## 2. Run Normal / High / Intense Load Tiers (Dockerized k6)
```powershell
.\backend\bom-load-harness\run-load-suite.ps1 `
  -AccessToken "<JWT>" `
  -FromAccountId "<SENDER_UUID>" `
  -ToAccountId "<RECIPIENT_UUID>"
```
Or pass `-DurationOverride "30s"` for a fast smoke run.

## 3. View Results
- **Live telemetry:** Grafana `http://localhost:3000` (Prometheus scrapes `mars-app:8080/actuator/prometheus` and `earth-app:8081/actuator/prometheus`; traces export to Tempo).
- **Offline 3-tier comparison:** Open `load_performance_dashboard.html` and click **Import k6 JSON** to load `results/normal.json`, `results/high.json`, or `results/intense.json`.
