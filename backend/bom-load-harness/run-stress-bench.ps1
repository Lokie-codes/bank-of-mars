param(
    [string]$Mode = "java-pg16",
    [string]$BaseUrl = "http://localhost:18080/api/v1",
    [string]$AccessToken = $env:BOM_LOAD_TOKEN,
    [int]$Requests = 200,
    [int]$Concurrency = 16
)

$ErrorActionPreference = "Stop"
$ResultsDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force -Path $ResultsDir | Out-Null

function Get-Percentile {
    param([double[]]$Sorted, [int]$P)
    if ($Sorted.Count -eq 0) { return 0.0 }
    $idx = [Math]::Ceiling(($P / 100.0) * $Sorted.Count) - 1
    $idx = [Math]::Max(0, [Math]::Min($Sorted.Count - 1, $idx))
    return [Math]::Round($Sorted[$idx], 2)
}

if ($Mode -eq "java-pg16") {
    Write-Host "=== Running Java 21 + PostgreSQL 16 Testcontainer Stress Benchmark ===" -ForegroundColor Cyan
    $BackendDir = Split-Path -Parent $PSScriptRoot
    Push-Location $BackendDir
    try {
        mvn verify -Pit -pl bom-mars-core -am "-Dtest=skip" "-Dit.test=StressBenchmarkHarnessIT" -B
        if ($LASTEXITCODE -ne 0) { throw "StressBenchmarkHarnessIT failed with exit code $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
    $OutFile = Join-Path $ResultsDir "java-bench-measured.json"
    if (Test-Path $OutFile) {
        Write-Host "`nMeasured report saved to: $OutFile" -ForegroundColor Green
        Get-Content $OutFile
    }
    exit 0
}

if ($Mode -eq "http") {
    Write-Host "=== Running Concurrent PowerShell HTTP Benchmark against $BaseUrl ===" -ForegroundColor Cyan
    $Endpoints = @(
        @{ Name = "status"; Path = "/status"; Auth = $false },
        @{ Name = "time_now"; Path = "/time/now"; Auth = $false },
        @{ Name = "earth_link"; Path = "/earth-link/status"; Auth = $false }
    )
    if ($AccessToken) {
        $Endpoints += @{ Name = "analytics_overview"; Path = "/analytics/overview"; Auth = $true }
        $Endpoints += @{ Name = "logs"; Path = "/logs?limit=50"; Auth = $true }
        $Endpoints += @{ Name = "audit"; Path = "/audit?limit=50"; Auth = $true }
    }

    $Summary = @{}
    $RunspacePool = [runspacefactory]::CreateRunspacePool(1, $Concurrency)
    $RunspacePool.Open()

    try {
        foreach ($ep in $Endpoints) {
            $Url = "$BaseUrl$($ep.Path)"
            $Headers = @{}
            if ($ep.Auth -and $AccessToken) {
                $Headers["Authorization"] = "Bearer $AccessToken"
            }

            $SwTotal = [System.Diagnostics.Stopwatch]::StartNew()
            $Jobs = @()
            for ($i = 0; $i -lt $Requests; $i++) {
                $Ps = [powershell]::Create()
                $Ps.RunspacePool = $RunspacePool
                [void]$Ps.AddScript({
                    param($u, $h)
                    $sw = [System.Diagnostics.Stopwatch]::StartNew()
                    try {
                        $resp = Invoke-WebRequest -Uri $u -Headers $h -Method Get -UseBasicParsing -TimeoutSec 10
                        $sw.Stop()
                        return @{ Ok = ($resp.StatusCode -ge 200 -and $resp.StatusCode -lt 300); Status = $resp.StatusCode; Ms = $sw.Elapsed.TotalMilliseconds }
                    } catch {
                        $sw.Stop()
                        return @{ Ok = $false; Status = 0; Ms = $sw.Elapsed.TotalMilliseconds; Err = $_.Exception.Message }
                    }
                }).AddArgument($Url).AddArgument($Headers)
                $Jobs += @{ Pipe = $Ps; Handle = $Ps.BeginInvoke() }
            }

            $Latencies = New-Object System.Collections.Generic.List[double]
            $Errors = 0
            foreach ($j in $Jobs) {
                $res = $j.Pipe.EndInvoke($j.Handle)
                $j.Pipe.Dispose()
                if ($res.Ok) { $Latencies.Add([double]$res.Ms) } else { $Errors++ }
            }
            $SwTotal.Stop()

            $Sorted = $Latencies.ToArray() | Sort-Object
            $ElapsedSec = [Math]::Max(0.001, $SwTotal.Elapsed.TotalSeconds)
            $Summary[$ep.Name] = [ordered]@{
                requests = $Requests
                errors = $Errors
                errorRatePct = [Math]::Round(($Errors / [double]$Requests) * 100.0, 2)
                throughputRps = [Math]::Round($Requests / $ElapsedSec, 2)
                p50Ms = Get-Percentile -Sorted $Sorted -P 50
                p95Ms = Get-Percentile -Sorted $Sorted -P 95
                p99Ms = Get-Percentile -Sorted $Sorted -P 99
            }
        }
    } finally {
        $RunspacePool.Close()
        $RunspacePool.Dispose()
    }

    $Report = [ordered]@{
        generatedAt = (Get-Date).ToUniversalTime().ToString("o")
        baseUrl = $BaseUrl
        concurrency = $Concurrency
        endpoints = $Summary
    }
    $OutFile = Join-Path $ResultsDir "http-bench-measured.json"
    $Report | ConvertTo-Json -Depth 6 | Set-Content -Path $OutFile -Encoding UTF8
    Write-Host "HTTP benchmark report saved to: $OutFile" -ForegroundColor Green
    Get-Content $OutFile
    exit 0
}

throw "Unsupported -Mode '$Mode'. Use 'java-pg16' or 'http'."
