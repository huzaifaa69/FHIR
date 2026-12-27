<#
.SYNOPSIS
    Starts the FHIR Patient Insights demo stack on Windows in one command:
      (a) Verifies Ollama is running and llama3.1:8b is pulled
      (b) Builds (if needed) and starts the Spring Boot backend in dev profile with mock FHIR data
      (c) Installs frontend dependencies (if missing) and starts the Vite frontend
      (d) Waits until both backend and frontend are healthy
      (e) Logs in as admin@demo.com and calls /api/admin/ai/summaries/prewarm
      (f) Prints the app URL, demo logins, and stop instructions

.EXAMPLE
    .\scripts\start-demo.ps1
    .\scripts\start-demo.ps1 -WaitForPrewarm
    .\scripts\start-demo.ps1 -SkipBuild
#>
param(
    [string]$OllamaUrl = "http://localhost:11434",
    [string]$OllamaModel = "llama3.1:8b",
    [int]$BackendPort = 8080,
    [int]$FrontendPort = 5173,
    [switch]$WaitForPrewarm,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$BackendDir = Join-Path $RepoRoot "backend"
$FrontendDir = Join-Path $RepoRoot "frontend"
$RuntimeDir = Join-Path $RepoRoot ".demo-runtime"
$PidFile = Join-Path $RuntimeDir "pids.json"
$BackendLog = Join-Path $RuntimeDir "backend.log"
$BackendErrLog = Join-Path $RuntimeDir "backend.err.log"
$FrontendLog = Join-Path $RuntimeDir "frontend.log"
$FrontendErrLog = Join-Path $RuntimeDir "frontend.err.log"

New-Item -ItemType Directory -Force -Path $RuntimeDir | Out-Null

function Test-PortInUse([int]$Port) {
    try {
        $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
        return $null -ne $conn
    } catch {
        return $false
    }
}

function Get-OllamaTags([string]$BaseUrl) {
    $trimmed = $BaseUrl.TrimEnd("/")
    return Invoke-RestMethod -Uri "$trimmed/api/tags" -Method Get -TimeoutSec 5
}

Write-Host ""
Write-Host "=== FHIR Patient Insights Platform — Demo Launcher ===" -ForegroundColor Cyan

# Check core CLI prerequisites
if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    throw "Java 21 is required but 'java' was not found on PATH. Install JDK 21 and retry."
}
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) {
    throw "Node.js 22+ (npm) is required but 'npm' was not found on PATH. Install Node.js and retry."
}

# Stop any previous demo processes started by this script
if (Test-Path $PidFile) {
    Write-Host "[0/6] Stopping previously running demo processes..." -ForegroundColor DarkGray
    & (Join-Path $PSScriptRoot "stop-demo.ps1") -Quiet
}

if (Test-PortInUse $BackendPort) {
    throw "Port $BackendPort is already in use by another process. Free port $BackendPort or pass -BackendPort <port>."
}
if (Test-PortInUse $FrontendPort) {
    throw "Port $FrontendPort is already in use by another process. Free port $FrontendPort or pass -FrontendPort <port>."
}

# ------------------------------------------------------------------
# (a) Check Ollama is running and required model is pulled
# ------------------------------------------------------------------
Write-Host "[1/6] Checking Ollama ($OllamaUrl) and model '$OllamaModel'..." -ForegroundColor Cyan
$tags = $null
try {
    $tags = Get-OllamaTags $OllamaUrl
} catch {
    $ollamaCmd = Get-Command ollama -ErrorAction SilentlyContinue
    if ($ollamaCmd) {
        Write-Host "      Ollama is not responding; attempting to start 'ollama serve'..." -ForegroundColor Yellow
        Start-Process -FilePath $ollamaCmd.Source -ArgumentList "serve" -WindowStyle Hidden `
            -RedirectStandardOutput (Join-Path $RuntimeDir "ollama.log") `
            -RedirectStandardError (Join-Path $RuntimeDir "ollama.err.log") | Out-Null
        for ($i = 0; $i -lt 15; $i++) {
            Start-Sleep -Seconds 1
            try {
                $tags = Get-OllamaTags $OllamaUrl
                break
            } catch {}
        }
    }
    if ($null -eq $tags) {
        throw "Ollama is not reachable at $OllamaUrl. Install/start Ollama (https://ollama.com), run 'ollama serve', and re-run .\scripts\start-demo.ps1."
    }
}

$installedModels = @()
if ($tags.models) {
    $installedModels = @($tags.models | ForEach-Object { $_.name })
}
$hasModel = $installedModels | Where-Object { $_ -eq $OllamaModel -or $_ -like "$OllamaModel*" } | Select-Object -First 1
if (-not $hasModel) {
    $availableList = if ($installedModels.Count -gt 0) { $installedModels -join ", " } else { "(none)" }
    throw "Required Ollama model '$OllamaModel' is not pulled. Installed models: $availableList. Run: ollama pull $OllamaModel"
}
Write-Host "      Ollama OK — model '$hasModel' is ready." -ForegroundColor Green

# ------------------------------------------------------------------
# (b) Build & start backend (dev profile + mock FHIR provider)
# ------------------------------------------------------------------
Write-Host "[2/6] Preparing and starting backend (profile=dev, fhir.provider=mock, port=$BackendPort)..." -ForegroundColor Cyan
$libsDir = Join-Path $BackendDir "build\libs"
$existingJar = if (Test-Path $libsDir) {
    Get-ChildItem -Path $libsDir -Filter "*.jar" | Where-Object { $_.Name -notlike "*-plain.jar" } | Select-Object -First 1
} else {
    $null
}

if (-not $SkipBuild -or $null -eq $existingJar) {
    Push-Location $BackendDir
    try {
        & .\gradlew.bat bootJar -x test --no-daemon | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Backend build (.\gradlew.bat bootJar -x test) failed with exit code $LASTEXITCODE."
        }
    } finally {
        Pop-Location
    }
    $existingJar = Get-ChildItem -Path $libsDir -Filter "*.jar" | Where-Object { $_.Name -notlike "*-plain.jar" } | Select-Object -First 1
}

if ($null -eq $existingJar) {
    throw "Could not find executable Spring Boot JAR in $libsDir."
}

$javaArgs = @(
    "-jar", "`"$($existingJar.FullName)`"",
    "--server.port=$BackendPort",
    "--spring.profiles.active=dev",
    "--fhir.provider=mock",
    "--ollama.base-url=$OllamaUrl",
    "--ollama.model=$OllamaModel",
    "--ollama.read-timeout-seconds=600"
)

$backendProc = Start-Process -FilePath "java" `
    -ArgumentList $javaArgs `
    -WorkingDirectory $BackendDir `
    -WindowStyle Hidden `
    -PassThru `
    -RedirectStandardOutput $BackendLog `
    -RedirectStandardError $BackendErrLog

Write-Host "      Backend process started (PID $($backendProc.Id))."

# ------------------------------------------------------------------
# (c) Ensure frontend dependencies and start frontend
# ------------------------------------------------------------------
Write-Host "[3/6] Starting frontend (port=$FrontendPort)..." -ForegroundColor Cyan
$nodeModulesDir = Join-Path $FrontendDir "node_modules"
if (-not (Test-Path $nodeModulesDir)) {
    Write-Host "      Installing frontend packages (npm ci)..." -ForegroundColor Yellow
    Push-Location $FrontendDir
    try {
        & npm ci
        if ($LASTEXITCODE -ne 0) {
            throw "Frontend 'npm ci' failed with exit code $LASTEXITCODE."
        }
    } finally {
        Pop-Location
    }
}

$frontendCmd = "set VITE_API_URL=http://localhost:$BackendPort&& npm run dev -- --host 0.0.0.0 --port $FrontendPort"
$frontendProc = Start-Process -FilePath "cmd.exe" `
    -ArgumentList "/c", $frontendCmd `
    -WorkingDirectory $FrontendDir `
    -WindowStyle Hidden `
    -PassThru `
    -RedirectStandardOutput $FrontendLog `
    -RedirectStandardError $FrontendErrLog

Write-Host "      Frontend process started (PID $($frontendProc.Id))."

# Persist PIDs immediately so stop-demo.ps1 can always clean up
@{
    backendPid   = $backendProc.Id
    frontendPid  = $frontendProc.Id
    backendPort  = $BackendPort
    frontendPort = $FrontendPort
    startedAt    = (Get-Date).ToString("o")
} | ConvertTo-Json | Set-Content -Path $PidFile -Encoding UTF8

# ------------------------------------------------------------------
# (d) Wait until both backend and frontend are healthy
# ------------------------------------------------------------------
Write-Host "[4/6] Waiting for backend and frontend health checks..." -ForegroundColor Cyan
$backendBaseUrl = "http://localhost:$BackendPort"
$frontendBaseUrl = "http://localhost:$FrontendPort"

$backendReady = $false
for ($i = 0; $i -lt 90; $i++) {
    if ($backendProc.HasExited) {
        Write-Host "Backend exited unexpectedly. Last log lines:" -ForegroundColor Red
        if (Test-Path $BackendLog) { Get-Content $BackendLog -Tail 30 }
        if (Test-Path $BackendErrLog) { Get-Content $BackendErrLog -Tail 30 }
        throw "Backend failed to start (exit code $($backendProc.ExitCode))."
    }
    try {
        $health = Invoke-RestMethod -Uri "$backendBaseUrl/actuator/health" -Method Get -TimeoutSec 3
        if ($health.status -eq "UP") {
            $backendReady = $true
            break
        }
    } catch {}
    Start-Sleep -Seconds 1
}
if (-not $backendReady) {
    throw "Timed out waiting for backend at $backendBaseUrl/actuator/health. Check $BackendLog."
}

$info = Invoke-RestMethod -Uri "$backendBaseUrl/actuator/info" -Method Get -TimeoutSec 5
$demoFlag = $info.environment.demoMode
Write-Host "      Backend UP at $backendBaseUrl (demoMode=$demoFlag, profiles=$($info.environment.profiles -join ','))" -ForegroundColor Green

$frontendReady = $false
for ($i = 0; $i -lt 60; $i++) {
    if ($frontendProc.HasExited) {
        Write-Host "Frontend exited unexpectedly. Last log lines:" -ForegroundColor Red
        if (Test-Path $FrontendLog) { Get-Content $FrontendLog -Tail 30 }
        if (Test-Path $FrontendErrLog) { Get-Content $FrontendErrLog -Tail 30 }
        throw "Frontend failed to start (exit code $($frontendProc.ExitCode))."
    }
    try {
        $resp = Invoke-WebRequest -Uri $frontendBaseUrl -UseBasicParsing -TimeoutSec 3
        if ($resp.StatusCode -eq 200) {
            $frontendReady = $true
            break
        }
    } catch {}
    Start-Sleep -Seconds 1
}
if (-not $frontendReady) {
    throw "Timed out waiting for frontend at $frontendBaseUrl. Check $FrontendLog."
}
Write-Host "      Frontend UP at $frontendBaseUrl" -ForegroundColor Green

# ------------------------------------------------------------------
# (e) Log in as admin (HttpOnly cookies + CSRF) and call prewarm
# ------------------------------------------------------------------
Write-Host "[5/6] Logging in as admin@demo.com and prewarming AI summaries..." -ForegroundColor Cyan
$adminSession = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Invoke-RestMethod -Uri "$backendBaseUrl/api/auth/csrf" -Method Get -WebSession $adminSession -TimeoutSec 10 | Out-Null
$xsrfCookie = $adminSession.Cookies.GetCookies([Uri]$backendBaseUrl)["XSRF-TOKEN"]
$csrfHeaders = if ($xsrfCookie) { @{ "X-XSRF-TOKEN" = $xsrfCookie.Value } } else { @{} }

$loginBody = @{ email = "admin@demo.com"; password = "Demo123!" } | ConvertTo-Json
Invoke-RestMethod -Uri "$backendBaseUrl/api/auth/login" `
    -Method Post `
    -WebSession $adminSession `
    -Headers $csrfHeaders `
    -ContentType "application/json" `
    -Body $loginBody `
    -TimeoutSec 15 | Out-Null

# Refresh CSRF header from session cookie jar after login
$xsrfCookie = $adminSession.Cookies.GetCookies([Uri]$backendBaseUrl)["XSRF-TOKEN"]
$csrfHeaders = if ($xsrfCookie) { @{ "X-XSRF-TOKEN" = $xsrfCookie.Value } } else { @{} }

# Prioritize key demo walkthrough patients at the front of the single-worker FIFO queue
$patientsResp = Invoke-RestMethod -Uri "$backendBaseUrl/api/patients?page=0&size=50" `
    -Method Get `
    -WebSession $adminSession `
    -TimeoutSec 15
$allPatients = @($patientsResp.content)

$priorityFhirIds = @("opd-patient-1", "opd-patient-6", "opd-patient-2")
$orderedUuids = @()
foreach ($fid in $priorityFhirIds) {
    $match = $allPatients | Where-Object { $_.fhirId -eq $fid } | Select-Object -First 1
    if ($match) {
        $orderedUuids += $match.id
    }
}
foreach ($p in $allPatients) {
    if ($orderedUuids -notcontains $p.id) {
        $orderedUuids += $p.id
    }
}

$prewarmBody = if ($orderedUuids.Count -gt 0) {
    @{ patientIds = $orderedUuids } | ConvertTo-Json
} else {
    "{}"
}
$allPrewarmRes = Invoke-RestMethod -Uri "$backendBaseUrl/api/admin/ai/summaries/prewarm" `
    -Method Post `
    -WebSession $adminSession `
    -Headers $csrfHeaders `
    -ContentType "application/json" `
    -Body $prewarmBody `
    -TimeoutSec 15

Write-Host "      Prewarm queued: $($allPrewarmRes.queued) patient summaries (already cached: $($allPrewarmRes.alreadyCached); priority first: opd-patient-1, opd-patient-6, opd-patient-2; total: $($allPrewarmRes.totalRequested))." -ForegroundColor Green

if ($WaitForPrewarm -and $allPatients.Count -gt 0) {
    Write-Host "      -WaitForPrewarm enabled: waiting for all $($allPatients.Count) summaries to cache..." -ForegroundColor Yellow
    while ($true) {
        $readyCount = 0
        $failedCount = 0
        foreach ($p in $allPatients) {
            $st = Invoke-RestMethod -Uri "$backendBaseUrl/api/patients/$($p.id)/ai/summary/status" `
                -Method Get -WebSession $adminSession -TimeoutSec 10
            if ($st.status -eq "ready") { $readyCount++ }
            elseif ($st.status -eq "failed") { $failedCount++ }
        }
        Write-Host "      Prewarm progress: $readyCount/$($allPatients.Count) ready (failed: $failedCount)"
        if (($readyCount + $failedCount) -ge $allPatients.Count) {
            break
        }
        Start-Sleep -Seconds 5
    }
} else {
    Write-Host "      Summaries are warming in the background (single worker). Pass -WaitForPrewarm before a live presentation to wait until all are cached." -ForegroundColor DarkGray
}

# ------------------------------------------------------------------
# (f) Print URL and demo logins
# ------------------------------------------------------------------
Write-Host ""
Write-Host "[6/6] Demo environment is ready!" -ForegroundColor Green
Write-Host "--------------------------------------------------------------" -ForegroundColor DarkCyan
Write-Host "  App URL      : $frontendBaseUrl" -ForegroundColor White
Write-Host "  Backend API  : $backendBaseUrl" -ForegroundColor White
Write-Host "  Swagger UI   : $backendBaseUrl/swagger-ui.html" -ForegroundColor White
Write-Host "  Health / Info: $backendBaseUrl/actuator/info" -ForegroundColor White
Write-Host "--------------------------------------------------------------" -ForegroundColor DarkCyan
Write-Host "  Demo Accounts (password for all: Demo123!):" -ForegroundColor Yellow
Write-Host "    provider@demo.com  (PROVIDER) - All 8 Hyderabad OPD patients + mock-patient-1,2"
Write-Host "    staff@demo.com     (STAFF)    - opd-patient-1..4 + mock-patient-1 (403 on opd-5..8)"
Write-Host "    user@demo.com      (USER)     - No clinical access (403)"
Write-Host "    admin@demo.com     (ADMIN)    - All patients + Assign User / Bulk Sync / Prewarm"
Write-Host "--------------------------------------------------------------" -ForegroundColor DarkCyan
Write-Host "  Key Demo Patients:" -ForegroundColor Yellow
Write-Host "    opd-patient-1  Kulkarni, Rameshwar  (T2DM + HTN, Penicillin high allergy, HbA1c/FBS/PPBS/BP trends)"
Write-Host "    opd-patient-2  Nallamothu, Kavitha  (Hypothyroidism, TSH trend, zero allergy records)"
Write-Host "    opd-patient-5  Bollam, Venkateshwarlu (CKD 3 + T2DM, Creatinine/eGFR trends, unassigned to staff)"
Write-Host "    opd-patient-6  Chintala, Ananya     (Sparse data -> 'Not in the record')"
Write-Host "--------------------------------------------------------------" -ForegroundColor DarkCyan
Write-Host "  Walkthrough  : docs\DEMO.md"
Write-Host "  Logs         : $RuntimeDir"
Write-Host "  Stop Demo    : .\scripts\stop-demo.ps1" -ForegroundColor Cyan
Write-Host ""
