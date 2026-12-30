#!/usr/bin/env bash
set -euo pipefail

MODE="java-pg16"
BASE_URL="${BASE_URL:-http://localhost:18080/api/v1}"
ACCESS_TOKEN="${BOM_LOAD_TOKEN:-}"
REQUESTS=200
CONCURRENCY=16

usage() {
  cat <<'EOF'
Usage: run-stress-bench.sh [options]

Options:
  --mode MODE             Benchmark mode: java-pg16 (default) or http
  --base-url URL          Target Mars Core API base URL for http mode (default: http://localhost:18080/api/v1)
  --access-token TOKEN    Bearer JWT token for authenticated endpoints (default: $BOM_LOAD_TOKEN)
  --requests N            Requests per endpoint in http mode (default: 200)
  --concurrency N         Concurrent workers in http mode (default: 16)
  -h, --help              Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --mode)
      MODE="$2"
      shift 2
      ;;
    --base-url)
      BASE_URL="$2"
      shift 2
      ;;
    --access-token)
      ACCESS_TOKEN="$2"
      shift 2
      ;;
    --requests)
      REQUESTS="$2"
      shift 2
      ;;
    --concurrency)
      CONCURRENCY="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULTS_DIR="${SCRIPT_DIR}/results"
mkdir -p "${RESULTS_DIR}"

if [[ "${MODE}" == "java-pg16" ]]; then
  echo "=== Running Java 21 + PostgreSQL 16 Testcontainer Stress Benchmark ==="
  BACKEND_DIR="$(dirname "${SCRIPT_DIR}")"
  (
    cd "${BACKEND_DIR}"
    mvn verify -Pit -pl bom-mars-core -am "-Dtest=skip" "-Dit.test=StressBenchmarkHarnessIT" -B
  )
  OUT_FILE="${RESULTS_DIR}/java-bench-measured.json"
  if [[ -f "${OUT_FILE}" ]]; then
    echo
    echo "Measured report saved to: ${OUT_FILE}"
    cat "${OUT_FILE}"
  fi
  exit 0
fi

if [[ "${MODE}" == "http" ]]; then
  echo "=== Running Concurrent HTTP Benchmark against ${BASE_URL} ==="
  PYTHON_BIN=""
  if command -v python3 >/dev/null 2>&1; then
    PYTHON_BIN="python3"
  elif command -v python >/dev/null 2>&1; then
    PYTHON_BIN="python"
  else
    echo "Error: python3 (or python) is required for --mode http." >&2
    exit 1
  fi

  OUT_FILE="${RESULTS_DIR}/http-bench-measured.json"
  BOM_BENCH_BASE_URL="${BASE_URL}" \
  BOM_BENCH_TOKEN="${ACCESS_TOKEN}" \
  BOM_BENCH_REQUESTS="${REQUESTS}" \
  BOM_BENCH_CONCURRENCY="${CONCURRENCY}" \
  BOM_BENCH_OUT="${OUT_FILE}" \
  "${PYTHON_BIN}" - <<'PY'
import concurrent.futures
import datetime
import json
import math
import os
import time
import urllib.error
import urllib.request

base_url = os.environ["BOM_BENCH_BASE_URL"].rstrip("/")
token = os.environ.get("BOM_BENCH_TOKEN", "")
requests_n = int(os.environ["BOM_BENCH_REQUESTS"])
concurrency = int(os.environ["BOM_BENCH_CONCURRENCY"])
out_file = os.environ["BOM_BENCH_OUT"]

endpoints = [
    ("status", "/status", False),
    ("time_now", "/time/now", False),
    ("earth_link", "/earth-link/status", False),
]
if token:
    endpoints.extend([
        ("analytics_overview", "/analytics/overview", True),
        ("logs", "/logs?limit=50", True),
        ("audit", "/audit?limit=50", True),
    ])


def percentile(sorted_vals, p):
    if not sorted_vals:
        return 0.0
    idx = math.ceil((p / 100.0) * len(sorted_vals)) - 1
    idx = max(0, min(len(sorted_vals) - 1, idx))
    return round(sorted_vals[idx], 2)


def hit(url, headers):
    req = urllib.request.Request(url, headers=headers, method="GET")
    start = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            resp.read()
            ok = 200 <= resp.status < 300
    except (urllib.error.URLError, TimeoutError, OSError):
        ok = False
    elapsed_ms = (time.perf_counter() - start) * 1000.0
    return ok, elapsed_ms


summary = {}
with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
    for name, path, requires_auth in endpoints:
        url = f"{base_url}{path}"
        headers = {"Authorization": f"Bearer {token}"} if requires_auth and token else {}
        t0 = time.perf_counter()
        results = list(pool.map(lambda _i: hit(url, headers), range(requests_n)))
        elapsed_sec = max(0.001, time.perf_counter() - t0)
        latencies = sorted(ms for ok, ms in results if ok)
        errors = sum(1 for ok, _ms in results if not ok)
        summary[name] = {
            "requests": requests_n,
            "errors": errors,
            "errorRatePct": round((errors / float(requests_n)) * 100.0, 2),
            "throughputRps": round(requests_n / elapsed_sec, 2),
            "p50Ms": percentile(latencies, 50),
            "p95Ms": percentile(latencies, 95),
            "p99Ms": percentile(latencies, 99),
        }

report = {
    "generatedAt": datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
    "baseUrl": base_url,
    "concurrency": concurrency,
    "endpoints": summary,
}
with open(out_file, "w", encoding="utf-8") as fh:
    json.dump(report, fh, indent=2)
    fh.write("\n")

print(f"HTTP benchmark report saved to: {out_file}")
print(json.dumps(report, indent=2))
PY
  exit 0
fi

echo "Unsupported --mode '${MODE}'. Use 'java-pg16' or 'http'." >&2
exit 1
