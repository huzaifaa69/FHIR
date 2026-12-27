<#
.SYNOPSIS
    Dumps the PostgreSQL database to a dated, gzip-compressed SQL file in a configurable folder
    and prunes older backups to keep the last N backups.

.EXAMPLE
    .\scripts\backup.ps1
    .\scripts\backup.ps1 -BackupDir "E:\ClinicBackups" -KeepLast 30
    .\scripts\backup.ps1 -ContainerName "fhir-pilot-postgres" -DbUser "fhirplatform" -DbName "fhirplatform"
#>
param(
    [string]$BackupDir = "",
    [int]$KeepLast = 14,
    [string]$ComposeFile = "",
    [string]$EnvFile = "",
    [string]$DbService = "db",
    [string]$ContainerName = "",
    [string]$DbUser = "",
    [string]$DbName = ""
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if (-not $ComposeFile) { $ComposeFile = Join-Path $RepoRoot "docker-compose.prod.yml" }
if (-not $EnvFile)     { $EnvFile     = Join-Path $RepoRoot ".env" }
if (-not $BackupDir) {
    $BackupDir = if ($env:BACKUP_DIR) { $env:BACKUP_DIR } else { Join-Path $RepoRoot "backups" }
}
if ($KeepLast -lt 1) {
    throw "KeepLast must be at least 1."
}

function Read-DotEnv([string]$Path) {
    $map = @{}
    if (-not (Test-Path $Path)) { return $map }
    foreach ($line in Get-Content $Path) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith("#")) { continue }
        $idx = $trimmed.IndexOf("=")
        if ($idx -gt 0) {
            $k = $trimmed.Substring(0, $idx).Trim()
            $v = $trimmed.Substring($idx + 1).Trim().Trim('"').Trim("'")
            $map[$k] = $v
        }
    }
    return $map
}

$envMap = Read-DotEnv $EnvFile
if (-not $DbUser) {
    $DbUser = if ($env:DB_USERNAME) { $env:DB_USERNAME } elseif ($envMap.ContainsKey("DB_USERNAME")) { $envMap["DB_USERNAME"] } else { "fhirplatform" }
}
if (-not $DbName) {
    $DbName = if ($env:DB_NAME) { $env:DB_NAME } elseif ($envMap.ContainsKey("DB_NAME")) { $envMap["DB_NAME"] } else { "fhirplatform" }
}

New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backupFile = Join-Path $BackupDir "fhir-backup-$timestamp.sql.gz"
$tempFile = "$backupFile.tmp"

Write-Host "Creating compressed PostgreSQL backup -> $backupFile ..." -ForegroundColor Cyan

# Run pg_dump + gzip inside the Postgres container and capture binary bytes cleanly
$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = "docker"
if ($ContainerName) {
    $psi.Arguments = "exec $ContainerName sh -c `"pg_dump --clean --if-exists --no-owner --no-privileges -U $DbUser -d $DbName | gzip -9`""
} else {
    $psi.Arguments = "compose -f `"$ComposeFile`" --env-file `"$EnvFile`" exec -T $DbService sh -c `"pg_dump --clean --if-exists --no-owner --no-privileges -U $DbUser -d $DbName | gzip -9`""
}
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.UseShellExecute = $false
$psi.CreateNoWindow = $true

$proc = New-Object System.Diagnostics.Process
$proc.StartInfo = $psi
[void]$proc.Start()

$errTask = $proc.StandardError.ReadToEndAsync()
$fs = [System.IO.File]::Create($tempFile)
try {
    $proc.StandardOutput.BaseStream.CopyTo($fs)
} finally {
    $fs.Close()
}
$proc.WaitForExit()
$stderr = $errTask.Result

if ($proc.ExitCode -ne 0) {
    Remove-Item -Path $tempFile -Force -ErrorAction SilentlyContinue
    throw "PostgreSQL backup failed (exit code $($proc.ExitCode)): $stderr"
}

$item = Get-Item $tempFile
if ($item.Length -lt 20) {
    Remove-Item -Path $tempFile -Force -ErrorAction SilentlyContinue
    throw "PostgreSQL backup produced an unexpectedly empty file ($($item.Length) bytes): $stderr"
}

Move-Item -Path $tempFile -Destination $backupFile -Force

# Prune older backups, keeping the last $KeepLast files
$allBackups = @(Get-ChildItem -Path $BackupDir -Filter "fhir-backup-*.sql.gz" | Sort-Object LastWriteTimeUtc, Name -Descending)
$removed = 0
if ($allBackups.Count -gt $KeepLast) {
    $toRemove = $allBackups | Select-Object -Skip $KeepLast
    foreach ($old in $toRemove) {
        Remove-Item -Path $old.FullName -Force
        $removed++
    }
}

$finalItem = Get-Item $backupFile
$sha256 = (Get-FileHash -Path $backupFile -Algorithm SHA256).Hash
Write-Host "Backup complete: $($finalItem.FullName) ($([math]::Round($finalItem.Length / 1KB, 1)) KB, SHA256=$sha256)" -ForegroundColor Green
Write-Host "Retention: keeping $([math]::Min($allBackups.Count, $KeepLast)) of max $KeepLast backups (pruned $removed older)."
Write-Output $finalItem.FullName
