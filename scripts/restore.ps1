<#
.SYNOPSIS
    Restores a gzip-compressed PostgreSQL backup produced by scripts/backup.ps1.

.EXAMPLE
    .\scripts\restore.ps1 -BackupFile .\backups\fhir-backup-20261227-120000.sql.gz
    .\scripts\restore.ps1 -BackupFile .\backups\fhir-backup-20261227-120000.sql.gz -Force
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$BackupFile,
    [string]$ComposeFile = "",
    [string]$EnvFile = "",
    [string]$DbService = "db",
    [string]$ContainerName = "",
    [string]$DbUser = "",
    [string]$DbName = "",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if (-not $ComposeFile) { $ComposeFile = Join-Path $RepoRoot "docker-compose.prod.yml" }
if (-not $EnvFile)     { $EnvFile     = Join-Path $RepoRoot ".env" }

if (-not (Test-Path $BackupFile)) {
    throw "Backup file not found: $BackupFile"
}
$resolvedBackup = (Resolve-Path $BackupFile).Path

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

if (-not $Force) {
    Write-Host "WARNING: Restoring '$resolvedBackup' will OVERWRITE database '$DbName'." -ForegroundColor Yellow
    $confirm = Read-Host "Type RESTORE to continue"
    if ($confirm -ne "RESTORE") {
        Write-Host "Restore cancelled." -ForegroundColor DarkGray
        exit 1
    }
}

Write-Host "Restoring PostgreSQL database '$DbName' from $resolvedBackup ..." -ForegroundColor Cyan

$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = "docker"
if ($ContainerName) {
    $psi.Arguments = "exec -i $ContainerName sh -c `"gunzip | psql -v ON_ERROR_STOP=1 -U $DbUser -d $DbName`""
} else {
    $psi.Arguments = "compose -f `"$ComposeFile`" --env-file `"$EnvFile`" exec -T $DbService sh -c `"gunzip | psql -v ON_ERROR_STOP=1 -U $DbUser -d $DbName`""
}
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.UseShellExecute = $false
$psi.CreateNoWindow = $true

$proc = New-Object System.Diagnostics.Process
$proc.StartInfo = $psi
[void]$proc.Start()

$outTask = $proc.StandardOutput.ReadToEndAsync()
$errTask = $proc.StandardError.ReadToEndAsync()

$fs = [System.IO.File]::OpenRead($resolvedBackup)
try {
    $fs.CopyTo($proc.StandardInput.BaseStream)
} finally {
    $fs.Close()
    $proc.StandardInput.Close()
}

$proc.WaitForExit()
$stdout = $outTask.Result
$stderr = $errTask.Result

if ($proc.ExitCode -ne 0) {
    throw "PostgreSQL restore failed (exit code $($proc.ExitCode)):`n$stderr`n$stdout"
}

Write-Host "PostgreSQL restore completed successfully for database '$DbName'." -ForegroundColor Green
