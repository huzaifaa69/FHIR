<#
.SYNOPSIS
    One-time production bootstrap command that creates the first ADMIN user from
    environment variables (or interactive prompts) and refuses to run if an ADMIN
    account already exists. No default accounts exist in the prod profile.

.EXAMPLE
    $env:BOOTSTRAP_ADMIN_EMAIL="admin@clinic.local"
    $env:BOOTSTRAP_ADMIN_PASSWORD="StrongClinicPassword!2026"
    .\scripts\bootstrap-admin.ps1

.EXAMPLE
    .\scripts\bootstrap-admin.ps1 -ComposeFile docker-compose.prod.yml -EnvFile .env
#>
param(
    [string]$ComposeFile = "",
    [string]$EnvFile = "",
    [string]$FirstName = "",
    [string]$LastName = ""
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if (-not $ComposeFile) { $ComposeFile = Join-Path $RepoRoot "docker-compose.prod.yml" }
if (-not $EnvFile)     { $EnvFile     = Join-Path $RepoRoot ".env" }

if (-not (Test-Path $ComposeFile)) {
    throw "Compose file not found: $ComposeFile"
}
if (-not (Test-Path $EnvFile)) {
    throw "Environment file not found: $EnvFile. Copy .env.example to .env and configure strong secrets first."
}

$email = $env:BOOTSTRAP_ADMIN_EMAIL
if (-not $email) {
    $email = Read-Host "Enter first ADMIN email (e.g., admin@clinic.local)"
}
if (-not $email -or -not $email.Contains("@")) {
    throw "A valid email address is required."
}

$password = $env:BOOTSTRAP_ADMIN_PASSWORD
if (-not $password) {
    $sec = Read-Host "Enter strong ADMIN password (minimum 12 characters)" -AsSecureString
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try {
        $password = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    } finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}
if (-not $password -or $password.Length -lt 12) {
    throw "ADMIN password must be at least 12 characters."
}

$first = if ($FirstName) { $FirstName } elseif ($env:BOOTSTRAP_ADMIN_FIRST_NAME) { $env:BOOTSTRAP_ADMIN_FIRST_NAME } else { "Clinic" }
$last  = if ($LastName)  { $LastName }  elseif ($env:BOOTSTRAP_ADMIN_LAST_NAME)  { $env:BOOTSTRAP_ADMIN_LAST_NAME }  else { "Admin" }

Write-Host "Bootstrapping first ADMIN account ($email) in production database..." -ForegroundColor Cyan

Push-Location $RepoRoot
try {
    & docker compose -f $ComposeFile --env-file $EnvFile run --rm --no-deps `
        -e "BOOTSTRAP_ADMIN_EMAIL=$email" `
        -e "BOOTSTRAP_ADMIN_PASSWORD=$password" `
        -e "BOOTSTRAP_ADMIN_FIRST_NAME=$first" `
        -e "BOOTSTRAP_ADMIN_LAST_NAME=$last" `
        backend `
        java -jar app.jar `
            --spring.profiles.active=prod `
            --spring.main.web-application-type=none `
            --app.bootstrap-admin=true

    if ($LASTEXITCODE -ne 0) {
        throw "Admin bootstrap failed (exit code $LASTEXITCODE). If an ADMIN account already exists, bootstrap is intentionally refused."
    }
} finally {
    Pop-Location
    $password = $null
}

Write-Host "First ADMIN account created successfully for $email." -ForegroundColor Green
