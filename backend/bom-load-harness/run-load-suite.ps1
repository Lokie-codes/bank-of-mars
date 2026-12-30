param(
    [string]$BaseUrl = "http://host.docker.internal:18080/api/v1",
    [string]$AccessToken = $env:BOM_LOAD_TOKEN,
    [string]$FromAccountId = $env:BOM_FROM_ACCOUNT_ID,
    [string]$ToAccountId = $env:BOM_TO_ACCOUNT_ID,
    [string]$DurationOverride = ""
)

$ErrorActionPreference = "Stop"
$ResultsDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force -Path $ResultsDir | Out-Null
$K6Dir = Join-Path $PSScriptRoot "k6"

function Run-K6Tier {
    param([string]$Tier)
    Write-Host "=== Running Bank of Mars k6 tier: $Tier ===" -ForegroundColor Cyan
    $envArgs = @(
        "-e", "BASE_URL=$BaseUrl",
        "-e", "ACCESS_TOKEN=$AccessToken",
        "-e", "FROM_ACCOUNT_ID=$FromAccountId",
        "-e", "TO_ACCOUNT_ID=$ToAccountId"
    )
    if ($DurationOverride -ne "") {
        $envArgs += @("-e", "DURATION=$DurationOverride")
    }
    docker run --rm `
        -v "${K6Dir}:/scripts:ro" `
        -v "${ResultsDir}:/results" `
        @envArgs `
        grafana/k6:latest run "/scripts/${Tier}.js" --summary-export="/results/${Tier}.json"
}

Run-K6Tier -Tier "normal"
Run-K6Tier -Tier "high"
Run-K6Tier -Tier "intense"

Write-Host "=== Load suite finished. Import results/normal.json, high.json, intense.json into load_performance_dashboard.html ===" -ForegroundColor Green
