<#
.SYNOPSIS
    Cleanly stops the backend and frontend processes launched by scripts/start-demo.ps1.

.EXAMPLE
    .\scripts\stop-demo.ps1
#>
param(
    [switch]$Quiet
)

$ErrorActionPreference = "SilentlyContinue"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$RuntimeDir = Join-Path $RepoRoot ".demo-runtime"
$PidFile = Join-Path $RuntimeDir "pids.json"

function Stop-ProcessTree([int]$ProcessId, [string]$Label) {
    if ($ProcessId -le 0) { return }
    $proc = Get-Process -Id $ProcessId -ErrorAction SilentlyContinue
    if ($null -ne $proc) {
        & taskkill /PID $ProcessId /T /F 2>&1 | Out-Null
        if (-not $Quiet) {
            Write-Host "Stopped $Label (PID $ProcessId)." -ForegroundColor Green
        }
    } elseif (-not $Quiet) {
        Write-Host "$Label (PID $ProcessId) is already stopped." -ForegroundColor DarkGray
    }
}

function Stop-PortListener([int]$Port, [string]$Label) {
    if ($Port -le 0) { return }
    $conns = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    foreach ($c in $conns) {
        if ($c.OwningProcess -gt 0) {
            & taskkill /PID $c.OwningProcess /T /F 2>&1 | Out-Null
            if (-not $Quiet) {
                Write-Host "Stopped remaining listener on port $Port ($Label, PID $($c.OwningProcess))." -ForegroundColor Green
            }
        }
    }
}

if (-not (Test-Path $PidFile)) {
    if (-not $Quiet) {
        Write-Host "No active demo PID file found ($PidFile)." -ForegroundColor Yellow
    }
    exit 0
}

$pids = Get-Content -Path $PidFile -Raw | ConvertFrom-Json

if ($pids.frontendPid) { Stop-ProcessTree -ProcessId ([int]$pids.frontendPid) -Label "Frontend" }
if ($pids.backendPid)  { Stop-ProcessTree -ProcessId ([int]$pids.backendPid)  -Label "Backend" }

Start-Sleep -Milliseconds 500

# Ensure child Vite/Java processes bound to the demo ports are also cleaned up
if ($pids.frontendPort) { Stop-PortListener -Port ([int]$pids.frontendPort) -Label "Frontend" }
if ($pids.backendPort)  { Stop-PortListener -Port ([int]$pids.backendPort)  -Label "Backend" }

Remove-Item -Path $PidFile -Force -ErrorAction SilentlyContinue

if (-not $Quiet) {
    Write-Host "Demo stack stopped cleanly." -ForegroundColor Cyan
}
