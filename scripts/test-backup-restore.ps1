<#
.SYNOPSIS
    Automated end-to-end verification test for scripts/backup.ps1 and scripts/restore.ps1
    using a disposable postgres:15-alpine container. Verifies compressed backup creation,
    retention pruning (-KeepLast), data loss recovery, and complete row restoration.

.EXAMPLE
    .\scripts\test-backup-restore.ps1
#>
$ErrorActionPreference = "Stop"

$containerName = "fhir-backup-test-$([guid]::NewGuid().ToString('N').Substring(0, 8))"
$tempBackupDir = Join-Path ([System.IO.Path]::GetTempPath()) "fhir-backup-test-$([guid]::NewGuid().ToString('N').Substring(0, 8))"
$dbUser = "testuser"
$dbName = "testdb"
$dbPass = "TempBackupTestPass!2026"

New-Item -ItemType Directory -Force -Path $tempBackupDir | Out-Null

try {
    Write-Host "[1/5] Starting disposable postgres:15-alpine container ($containerName)..." -ForegroundColor Cyan
    & docker run -d --rm --name $containerName `
        -e "POSTGRES_USER=$dbUser" `
        -e "POSTGRES_DB=$dbName" `
        -e "POSTGRES_PASSWORD=$dbPass" `
        postgres:15-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Failed to start postgres:15-alpine test container." }

    $ready = $false
    for ($i = 0; $i -lt 30; $i++) {
        & docker exec $containerName pg_isready -U $dbUser -d $dbName 2>&1 | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "PostgreSQL test container did not become ready in time." }

    Write-Host "[2/5] Seeding test table and rows..." -ForegroundColor Cyan
    $seedSql = "CREATE TABLE pilot_verify (id INT PRIMARY KEY, label TEXT NOT NULL); INSERT INTO pilot_verify VALUES (1, 'Kulkarni-synthetic'), (2, 'Consent-recorded');"
    & docker exec $containerName psql -v ON_ERROR_STOP=1 -U $dbUser -d $dbName -c $seedSql | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Failed to seed test rows." }

    Write-Host "[3/5] Running scripts/backup.ps1 (testing compression and KeepLast=2 retention)..." -ForegroundColor Cyan
    $b1 = (& (Join-Path $PSScriptRoot "backup.ps1") -BackupDir $tempBackupDir -KeepLast 2 -ContainerName $containerName -DbUser $dbUser -DbName $dbName | Select-Object -Last 1)
    Start-Sleep -Seconds 1
    $b2 = (& (Join-Path $PSScriptRoot "backup.ps1") -BackupDir $tempBackupDir -KeepLast 2 -ContainerName $containerName -DbUser $dbUser -DbName $dbName | Select-Object -Last 1)
    Start-Sleep -Seconds 1
    $b3 = (& (Join-Path $PSScriptRoot "backup.ps1") -BackupDir $tempBackupDir -KeepLast 2 -ContainerName $containerName -DbUser $dbUser -DbName $dbName | Select-Object -Last 1)

    $remaining = @(Get-ChildItem -Path $tempBackupDir -Filter "fhir-backup-*.sql.gz")
    if ($remaining.Count -ne 2) {
        throw "Expected retention KeepLast=2 to keep exactly 2 backups, found $($remaining.Count)."
    }
    Write-Host "      Retention verified: 2 backups kept, latest = $b3" -ForegroundColor Green

    Write-Host "[4/5] Simulating data loss (DROP TABLE pilot_verify) and restoring with scripts/restore.ps1..." -ForegroundColor Cyan
    & docker exec $containerName psql -v ON_ERROR_STOP=1 -U $dbUser -d $dbName -c "DROP TABLE pilot_verify;" | Out-Null
    & (Join-Path $PSScriptRoot "restore.ps1") -BackupFile $b3 -ContainerName $containerName -DbUser $dbUser -DbName $dbName -Force

    Write-Host "[5/5] Verifying restored data..." -ForegroundColor Cyan
    $rows = & docker exec $containerName psql -t -A -U $dbUser -d $dbName -c "SELECT id, label FROM pilot_verify ORDER BY id;"
    $joined = ($rows -join "`n").Trim()
    if ($joined -ne "1|Kulkarni-synthetic`n2|Consent-recorded") {
        throw "Restored rows did not match expected data. Got:`n$joined"
    }

    Write-Host "PASS: Backup, retention pruning, and restore verified end-to-end!" -ForegroundColor Green
} finally {
    & docker rm -f $containerName 2>&1 | Out-Null
    Remove-Item -Path $tempBackupDir -Recurse -Force -ErrorAction SilentlyContinue
}
