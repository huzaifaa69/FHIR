<#
.SYNOPSIS
    Generates a self-signed TLS certificate and private key (certs/server.crt and certs/server.key)
    with Subject Alternative Names (SANs) for localhost and the clinic machine's LAN hostname/IP.
    Output files are written to the gitignored certs/ folder and mounted read-only into Nginx.

.EXAMPLE
    .\scripts\make-selfsigned-cert.ps1
    .\scripts\make-selfsigned-cert.ps1 -HostName "clinic-opd-pc" -LanIp "192.168.1.50"
#>
param(
    [string]$HostName = $env:COMPUTERNAME,
    [string]$LanIp = "",
    [int]$DaysValid = 825,
    [string]$OutputDir = "",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if (-not $OutputDir) {
    $OutputDir = Join-Path $RepoRoot "certs"
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

$certPath = Join-Path $OutputDir "server.crt"
$keyPath  = Join-Path $OutputDir "server.key"
$cfgPath  = Join-Path $OutputDir "openssl-san.cnf"

if ((Test-Path $certPath) -and (Test-Path $keyPath) -and -not $Force) {
    Write-Host "Certificate already exists at $certPath. Pass -Force to regenerate." -ForegroundColor Yellow
    exit 0
}

# Auto-detect primary private IPv4 LAN address if not provided
if (-not $LanIp) {
    try {
        $detected = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
            Where-Object {
                $_.IPAddress -notlike "127.*" -and
                $_.IPAddress -notlike "169.254.*" -and
                $_.PrefixOrigin -ne "WellKnown"
            } |
            Sort-Object InterfaceMetric |
            Select-Object -First 1 -ExpandProperty IPAddress
        if ($detected) { $LanIp = $detected }
    } catch {}
}

$sanEntries = New-Object System.Collections.Generic.List[string]
$sanEntries.Add("DNS.1 = localhost")
$dnsIdx = 2
if ($HostName -and $HostName -ne "localhost") {
    $sanEntries.Add("DNS.$dnsIdx = $HostName")
    $dnsIdx++
    $sanEntries.Add("DNS.$dnsIdx = $HostName.local")
}
$sanEntries.Add("IP.1 = 127.0.0.1")
if ($LanIp -and $LanIp -ne "127.0.0.1") {
    $sanEntries.Add("IP.2 = $LanIp")
}

$opensslCfg = @"
[req]
default_bits       = 2048
prompt             = no
default_md         = sha256
distinguished_name = dn
x509_extensions    = v3_req

[dn]
CN = $(if ($HostName) { $HostName } else { "localhost" })
O  = Clinic Pilot (Local LAN)

[v3_req]
basicConstraints = CA:TRUE
keyUsage = critical, digitalSignature, keyEncipherment, keyCertSign
extendedKeyUsage = serverAuth
subjectAltName = @alt_names

[alt_names]
$($sanEntries -join "`n")
"@

Set-Content -Path $cfgPath -Value $opensslCfg -Encoding ASCII

# Locate OpenSSL (PATH or Git for Windows bundled openssl.exe), falling back to Docker alpine/openssl
$opensslExe = $null
$cmd = Get-Command openssl -ErrorAction SilentlyContinue
if ($cmd) {
    $opensslExe = $cmd.Source
} else {
    $gitOpenSsl = @(
        "C:\Program Files\Git\usr\bin\openssl.exe",
        "C:\Program Files (x86)\Git\usr\bin\openssl.exe"
    ) | Where-Object { Test-Path $_ } | Select-Object -First 1
    if ($gitOpenSsl) {
        $opensslExe = $gitOpenSsl
    }
}

try {
    if ($opensslExe) {
        Write-Host "Generating $DaysValid-day LAN TLS certificate using $opensslExe..." -ForegroundColor Cyan
        & $opensslExe req -x509 -nodes -days $DaysValid -newkey rsa:2048 `
            -keyout $keyPath `
            -out $certPath `
            -config $cfgPath
        if ($LASTEXITCODE -ne 0) {
            throw "OpenSSL failed with exit code $LASTEXITCODE."
        }
    } elseif (Get-Command docker -ErrorAction SilentlyContinue) {
        Write-Host "OpenSSL not found locally; generating certificate via Docker alpine/openssl..." -ForegroundColor Cyan
        $resolvedOut = (Resolve-Path $OutputDir).Path
        & docker run --rm -v "${resolvedOut}:/certs" alpine/openssl req -x509 -nodes -days $DaysValid -newkey rsa:2048 `
            -keyout /certs/server.key `
            -out /certs/server.crt `
            -config /certs/openssl-san.cnf
        if ($LASTEXITCODE -ne 0) {
            throw "Docker openssl failed with exit code $LASTEXITCODE."
        }
    } else {
        throw "Neither openssl nor Docker was found. Install Git for Windows (includes OpenSSL) or Docker Desktop."
    }
} finally {
    Remove-Item -Path $cfgPath -Force -ErrorAction SilentlyContinue
}

Write-Host ""
Write-Host "Generated LAN TLS certificate successfully:" -ForegroundColor Green
Write-Host "  Certificate : $certPath"
Write-Host "  Private Key : $keyPath (keep private — gitignored)"
Write-Host "  SANs        : $($sanEntries -join ', ')"
Write-Host ""
Write-Host "To trust this certificate on the clinic Windows PC (run PowerShell as Administrator):" -ForegroundColor Yellow
Write-Host "  Import-Certificate -FilePath `"$certPath`" -CertStoreLocation Cert:\LocalMachine\Root"
Write-Host ""
