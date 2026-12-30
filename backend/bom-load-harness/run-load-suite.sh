#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://host.docker.internal:18080/api/v1}"
ACCESS_TOKEN="${BOM_LOAD_TOKEN:-}"
FROM_ACCOUNT_ID="${BOM_FROM_ACCOUNT_ID:-}"
TO_ACCOUNT_ID="${BOM_TO_ACCOUNT_ID:-}"
DURATION_OVERRIDE=""

usage() {
  cat <<'EOF'
Usage: run-load-suite.sh [options]

Options:
  --base-url URL              Target Mars Core API base URL (default: http://host.docker.internal:18080/api/v1)
  --access-token TOKEN        Bearer JWT token (default: $BOM_LOAD_TOKEN)
  --from-account-id UUID      Sender account UUID (default: $BOM_FROM_ACCOUNT_ID)
  --to-account-id UUID        Recipient account UUID (default: $BOM_TO_ACCOUNT_ID)
  --duration-override DUR     Override k6 scenario duration (e.g. 30s)
  -h, --help                  Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --base-url)
      BASE_URL="$2"
      shift 2
      ;;
    --access-token)
      ACCESS_TOKEN="$2"
      shift 2
      ;;
    --from-account-id)
      FROM_ACCOUNT_ID="$2"
      shift 2
      ;;
    --to-account-id)
      TO_ACCOUNT_ID="$2"
      shift 2
      ;;
    --duration-override)
      DURATION_OVERRIDE="$2"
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
K6_DIR="${SCRIPT_DIR}/k6"
mkdir -p "${RESULTS_DIR}"

run_k6_tier() {
  local tier="$1"
  echo "=== Running Bank of Mars k6 tier: ${tier} ==="
  local env_args=(
    -e "BASE_URL=${BASE_URL}"
    -e "ACCESS_TOKEN=${ACCESS_TOKEN}"
    -e "FROM_ACCOUNT_ID=${FROM_ACCOUNT_ID}"
    -e "TO_ACCOUNT_ID=${TO_ACCOUNT_ID}"
  )
  if [[ -n "${DURATION_OVERRIDE}" ]]; then
    env_args+=(-e "DURATION=${DURATION_OVERRIDE}")
  fi
  docker run --rm \
    -v "${K6_DIR}:/scripts:ro" \
    -v "${RESULTS_DIR}:/results" \
    "${env_args[@]}" \
    grafana/k6:latest run "/scripts/${tier}.js" --summary-export="/results/${tier}.json"
}

run_k6_tier "normal"
run_k6_tier "high"
run_k6_tier "intense"

echo "=== Load suite finished. Results written to ${RESULTS_DIR}/normal.json, high.json, intense.json ==="
