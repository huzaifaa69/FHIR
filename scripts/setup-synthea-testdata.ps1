<#
.SYNOPSIS
    Repeatable setup script to generate 20 Synthea FHIR R4 patients (seed 42, ages 40-85),
    load Patient/Encounter/Observation/MedicationRequest/Appointment resources into a local
    HAPI FHIR server (Docker Compose profile "testdata"), sync them into the app as admin,
    and assign 20 patients to provider@demo.com and 10 to staff@demo.com (dev/demo only).

.EXAMPLE
    .\scripts\setup-synthea-testdata.ps1
    .\scripts\setup-synthea-testdata.ps1 -SkipGenerate
    .\scripts\setup-synthea-testdata.ps1 -ResetHapi -AppBaseUrl "http://localhost:8080"
#>
param(
    [int]$PatientCount = 20,
    [int]$Seed = 42,
    [string]$AgeRange = "40-85",
    [string]$HapiBaseUrl = "http://localhost:8090/fhir",
    [string]$AppBaseUrl = "http://localhost:8080",
    [switch]$SkipDownload,
    [switch]$SkipGenerate,
    [switch]$ResetHapi,
    [switch]$SkipAppSync
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$TestDataDir = Join-Path $RepoRoot "testdata"
$SyntheaJar = Join-Path $TestDataDir "synthea-with-dependencies.jar"
$SyntheaOut = Join-Path $TestDataDir "output"
$FhirDir = Join-Path $SyntheaOut "fhir"
$AllowedTypes = @("Patient", "Encounter", "Observation", "MedicationRequest", "Appointment")

New-Item -ItemType Directory -Force -Path $TestDataDir | Out-Null

# ------------------------------------------------------------------
# 1. Download latest Synthea release jar
# ------------------------------------------------------------------
if (-not $SkipDownload -and -not (Test-Path $SyntheaJar)) {
    Write-Host "[1/5] Downloading latest Synthea release jar..." -ForegroundColor Cyan
    $rel = Invoke-RestMethod -Uri "https://api.github.com/repos/synthetichealth/synthea/releases/latest" -Headers @{ "User-Agent" = "fhir-patient-insights" }
    $asset = $rel.assets | Where-Object { $_.name -like "*synthea-with-dependencies.jar" } | Select-Object -First 1
    if (-not $asset) {
        throw "Could not find synthea-with-dependencies.jar in latest Synthea release."
    }
    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $SyntheaJar -UseBasicParsing
    Write-Host "      Downloaded $($asset.name) ($([math]::Round((Get-Item $SyntheaJar).Length / 1MB, 1)) MB)"
} else {
    Write-Host "[1/5] Using existing Synthea jar: $SyntheaJar" -ForegroundColor Cyan
}

# ------------------------------------------------------------------
# 2. Generate synthetic FHIR R4 patients
# ------------------------------------------------------------------
if (-not $SkipGenerate) {
    Write-Host "[2/5] Generating $PatientCount Synthea FHIR R4 patients (seed=$Seed, ages=$AgeRange)..." -ForegroundColor Cyan
    if (Test-Path $SyntheaOut) {
        Remove-Item -Recurse -Force $SyntheaOut
    }
    & java -jar $SyntheaJar `
        -p $PatientCount `
        -s $Seed `
        -a $AgeRange `
        --generate.only_alive_patients=true `
        --exporter.fhir.export=true `
        --exporter.ccda.export=false `
        --exporter.csv.export=false `
        --exporter.hospital.fhir.export=true `
        --exporter.practitioner.fhir.export=true `
        --exporter.baseDirectory="$SyntheaOut"
    if ($LASTEXITCODE -ne 0) {
        throw "Synthea generation failed with exit code $LASTEXITCODE"
    }
} else {
    Write-Host "[2/5] Skipping Synthea generation (using $FhirDir)" -ForegroundColor Cyan
}

$patientBundles = Get-ChildItem $FhirDir -Filter "*.json" |
    Where-Object { $_.Name -notlike "hospitalInformation*" -and $_.Name -notlike "practitionerInformation*" } |
    Sort-Object Name

Write-Host "      Found $($patientBundles.Count) patient bundle files."

# ------------------------------------------------------------------
# 3. Start local HAPI FHIR server (Docker Compose profile: testdata)
# ------------------------------------------------------------------
Write-Host "[3/5] Starting local HAPI FHIR server (docker compose --profile testdata)..." -ForegroundColor Cyan
Push-Location $RepoRoot
try {
    if (-not $env:DB_PASSWORD) { $env:DB_PASSWORD = "testdata_only_placeholder_pw" }
    if (-not $env:JWT_SECRET) { $env:JWT_SECRET = "testdata-only-placeholder-jwt-secret-32-chars" }
    if ($ResetHapi) {
        docker compose --profile testdata rm -sf hapi-fhir | Out-Null
    }
    docker compose --profile testdata up -d hapi-fhir | Out-Null
} finally {
    Pop-Location
}

Write-Host "      Waiting for HAPI FHIR metadata endpoint at $HapiBaseUrl/metadata ..."
$hapiReady = $false
for ($i = 0; $i -lt 60; $i++) {
    try {
        $resp = Invoke-WebRequest -Uri "$HapiBaseUrl/metadata" -UseBasicParsing -TimeoutSec 5
        if ($resp.StatusCode -eq 200) {
            $hapiReady = $true
            break
        }
    } catch {
        Start-Sleep -Seconds 3
    }
}
if (-not $hapiReady) {
    throw "Timed out waiting for HAPI FHIR at $HapiBaseUrl/metadata"
}
Write-Host "      HAPI FHIR is ready."

# ------------------------------------------------------------------
# 4. Filter and POST bundles to HAPI FHIR
# ------------------------------------------------------------------
$existingSummary = Invoke-RestMethod -Uri "$HapiBaseUrl/Patient?_summary=count"
$existingCount = [int]$existingSummary.total

if ($existingCount -ge $PatientCount -and -not $ResetHapi) {
    Write-Host "[4/5] HAPI FHIR already contains $existingCount patients (pass -ResetHapi to reload)." -ForegroundColor Cyan
} else {
    Write-Host "[4/5] Loading Patient/Encounter/Observation/MedicationRequest/Appointment resources into HAPI FHIR..." -ForegroundColor Cyan

    # Strip optional reference properties that point to non-loaded Synthea resource types
    $stripRefFields = @(
        "serviceProvider", "location", "participant", "requester", "reasonReference",
        "performer", "managingOrganization", "basedOn", "partOf", "recorder",
        "asserter", "generalPractitioner", "supportingInformation", "hasMember",
        "derivedFrom", "specimen", "focus", "device"
    )

    $loadedBundles = 0
    $failedBundles = @()

    foreach ($file in $patientBundles) {
        try {
            $bundle = Get-Content $file.FullName -Raw | ConvertFrom-Json
            $medCodeByUrl = @{}
            foreach ($entry in $bundle.entry) {
                if ($entry.resource -and $entry.resource.resourceType -eq "Medication" -and $entry.fullUrl -and $entry.resource.code) {
                    $medCodeByUrl[$entry.fullUrl] = $entry.resource.code
                }
            }

            $keptEntries = @()
            $keptUrls = [System.Collections.Generic.HashSet[string]]::new()

            foreach ($entry in $bundle.entry) {
                if ($entry.resource -and ($AllowedTypes -contains $entry.resource.resourceType)) {
                    if ($entry.fullUrl) {
                        [void]$keptUrls.Add($entry.fullUrl)
                    }
                    $keptEntries += $entry
                }
            }

            foreach ($entry in $keptEntries) {
                $res = $entry.resource
                # Inline Medication.code into MedicationRequest.medicationCodeableConcept when referenced by urn:uuid
                if ($res.resourceType -eq "MedicationRequest" -and $res.PSObject.Properties["medicationReference"] -and $res.medicationReference.reference) {
                    $medRef = $res.medicationReference.reference
                    if ($medCodeByUrl.ContainsKey($medRef)) {
                        $res.PSObject.Properties.Remove("medicationReference")
                        $res | Add-Member -NotePropertyName "medicationCodeableConcept" -NotePropertyValue $medCodeByUrl[$medRef] -Force
                    }
                }
                foreach ($field in $stripRefFields) {
                    if ($res.PSObject.Properties[$field]) {
                        $res.PSObject.Properties.Remove($field)
                    }
                }
                # Ensure encounter reference points to an entry kept in the bundle
                if ($res.PSObject.Properties["encounter"] -and $res.encounter.reference) {
                    if (-not $keptUrls.Contains($res.encounter.reference)) {
                        $res.PSObject.Properties.Remove("encounter")
                    }
                }
            }

            $filteredBundle = [ordered]@{
                resourceType = "Bundle"
                type         = "transaction"
                entry        = $keptEntries
            }

            $jsonPayload = $filteredBundle | ConvertTo-Json -Depth 20 -Compress
            $bytes = [System.Text.Encoding]::UTF8.GetBytes($jsonPayload)
            Invoke-RestMethod -Uri $HapiBaseUrl -Method Post -ContentType "application/fhir+json; charset=utf-8" -Body $bytes -TimeoutSec 180 | Out-Null
            $loadedBundles++
            Write-Host ("      [{0}/{1}] Loaded {2} ({3} entries)" -f $loadedBundles, $patientBundles.Count, $file.Name, $keptEntries.Count)
        } catch {
            $errMsg = $_.Exception.Message
            if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
                $errMsg = "$errMsg :: $($_.ErrorDetails.Message.Substring(0, [Math]::Min(300, $_.ErrorDetails.Message.Length)))"
            }
            Write-Warning "      Failed to load $($file.Name): $errMsg"
            $failedBundles += [pscustomobject]@{ File = $file.Name; Error = $errMsg }
        }
    }

    $hapiPatients = (Invoke-RestMethod -Uri "$HapiBaseUrl/Patient?_summary=count").total
    $hapiEnc = (Invoke-RestMethod -Uri "$HapiBaseUrl/Encounter?_summary=count").total
    $hapiObs = (Invoke-RestMethod -Uri "$HapiBaseUrl/Observation?_summary=count").total
    $hapiMed = (Invoke-RestMethod -Uri "$HapiBaseUrl/MedicationRequest?_summary=count").total
    $hapiAppt = (Invoke-RestMethod -Uri "$HapiBaseUrl/Appointment?_summary=count").total

    Write-Host "      HAPI FHIR totals: Patient=$hapiPatients, Encounter=$hapiEnc, Observation=$hapiObs, MedicationRequest=$hapiMed, Appointment=$hapiAppt" -ForegroundColor Green
    if ($failedBundles.Count -gt 0) {
        Write-Warning "      Failed bundles: $($failedBundles.Count)"
    }
}

if ($SkipAppSync) {
    Write-Host "[5/5] Skipping app sync (-SkipAppSync)." -ForegroundColor Yellow
    exit 0
}

# ------------------------------------------------------------------
# 5. Bulk-sync into app as demo admin, sync clinical data, and assign patients
# ------------------------------------------------------------------
Write-Host "[5/5] Syncing patients & clinical records into app at $AppBaseUrl..." -ForegroundColor Cyan

try {
    $health = Invoke-RestMethod -Uri "$AppBaseUrl/actuator/health" -TimeoutSec 5
    if ($health.status -ne "UP") {
        throw "App health status is $($health.status)"
    }
} catch {
    Write-Warning "App is not reachable at $AppBaseUrl. Start the backend first with:"
    Write-Host '  cd backend; $env:FHIR_PROVIDER="remote"; $env:FHIR_REMOTE_BASE_URL="http://localhost:8090/fhir"; .\gradlew.bat bootRun --args="--spring.profiles.active=dev"'
    exit 1
}

function Get-CsrfHeaders([Microsoft.PowerShell.Commands.WebRequestSession]$Session) {
    $cookie = $Session.Cookies.GetCookies([Uri]$AppBaseUrl)["XSRF-TOKEN"]
    if ($cookie -and $cookie.Value) {
        return @{ "X-XSRF-TOKEN" = $cookie.Value }
    }
    return @{}
}

function Login-DemoUser([string]$Email) {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    Invoke-RestMethod -Uri "$AppBaseUrl/api/auth/csrf" -Method Get -WebSession $session | Out-Null
    $body = @{ email = $Email; password = "Demo123!" } | ConvertTo-Json
    $resp = Invoke-RestMethod -Uri "$AppBaseUrl/api/auth/login" -Method Post -WebSession $session -Headers (Get-CsrfHeaders $session) -ContentType "application/json" -Body $body
    return [pscustomobject]@{
        user    = $resp.user
        session = $session
    }
}

$adminAuth = Login-DemoUser "admin@demo.com"
$providerAuth = Login-DemoUser "provider@demo.com"
$staffAuth = Login-DemoUser "staff@demo.com"

# Bulk MPI sync as ADMIN
$syncResp = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/sync" -Method Post -WebSession $adminAuth.session -Headers (Get-CsrfHeaders $adminAuth.session) -TimeoutSec 120
Write-Host "      Bulk MPI sync response: synced=$($syncResp.synced)"

# Retrieve all synced patients
$patientsPage = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients?page=0&size=100" -WebSession $adminAuth.session
$patients = @($patientsPage.content | Sort-Object lastName, firstName)
Write-Host "      Patients in app DB: $($patients.Count)"

$report = @()
$syncFailures = @()
$index = 0

foreach ($p in $patients) {
    $index++
    try {
        Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$($p.id)/clinical/sync" -Method Post -WebSession $adminAuth.session -Headers (Get-CsrfHeaders $adminAuth.session) -TimeoutSec 180 | Out-Null

        # Assign all patients to provider@demo.com and first 10 to staff@demo.com
        Invoke-RestMethod -Uri "$AppBaseUrl/api/admin/users/$($providerAuth.user.id)/patients/$($p.id)" -Method Post -WebSession $adminAuth.session -Headers (Get-CsrfHeaders $adminAuth.session) | Out-Null
        if ($index -le 10) {
            Invoke-RestMethod -Uri "$AppBaseUrl/api/admin/users/$($staffAuth.user.id)/patients/$($p.id)" -Method Post -WebSession $adminAuth.session -Headers (Get-CsrfHeaders $adminAuth.session) | Out-Null
        }

        $encsRaw = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$($p.id)/clinical/encounters" -WebSession $adminAuth.session
        $obsRaw  = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$($p.id)/clinical/observations" -WebSession $adminAuth.session
        $medsRaw = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$($p.id)/clinical/medications" -WebSession $adminAuth.session
        $apptRaw = Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$($p.id)/clinical/appointments" -WebSession $adminAuth.session

        $encsCount = if ($null -eq $encsRaw) { 0 } else { @($encsRaw).Count }
        $obsCount  = if ($null -eq $obsRaw)  { 0 } else { @($obsRaw).Count }
        $medsCount = if ($null -eq $medsRaw) { 0 } else { @($medsRaw).Count }
        $apptCount = if ($null -eq $apptRaw) { 0 } else { @($apptRaw).Count }

        $report += [pscustomobject]@{
            "#"            = $index
            Patient        = "$($p.lastName), $($p.firstName)"
            DOB            = $p.birthDate
            FhirId         = $p.fhirId
            Encounters     = $encsCount
            Observations   = $obsCount
            Medications    = $medsCount
            Appointments   = $apptCount
            StaffAssigned  = ($index -le 10)
        }
    } catch {
        $msg = $_.Exception.Message
        if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $msg = "$msg :: $($_.ErrorDetails.Message)" }
        Write-Warning "      Clinical sync failed for $($p.lastName), $($p.firstName) ($($p.fhirId)): $msg"
        $syncFailures += [pscustomobject]@{ Patient = "$($p.lastName), $($p.firstName)"; FhirId = $p.fhirId; Error = $msg }
    }
}

Write-Host "`n=== Synced Record Counts per Patient ===" -ForegroundColor Green
$report | Format-Table -AutoSize

$totalEnc  = ($report | Measure-Object -Property Encounters -Sum).Sum
$totalObs  = ($report | Measure-Object -Property Observations -Sum).Sum
$totalMeds = ($report | Measure-Object -Property Medications -Sum).Sum
$totalAppt = ($report | Measure-Object -Property Appointments -Sum).Sum
Write-Host "TOTALS: Patients=$($report.Count), Encounters=$totalEnc, Observations=$totalObs, Medications=$totalMeds, Appointments=$totalAppt" -ForegroundColor Green

# Verify access control counts
$providerVisible = (Invoke-RestMethod -Uri "$AppBaseUrl/api/patients?page=0&size=100" -WebSession $providerAuth.session).totalElements
$staffVisible = (Invoke-RestMethod -Uri "$AppBaseUrl/api/patients?page=0&size=100" -WebSession $staffAuth.session).totalElements
Write-Host "Access Control Check: provider@demo.com sees $providerVisible patients; staff@demo.com sees $staffVisible patients." -ForegroundColor Cyan

if ($patients.Count -gt 10) {
    $unassignedId = $patients[10].id
    try {
        Invoke-RestMethod -Uri "$AppBaseUrl/api/patients/$unassignedId" -WebSession $staffAuth.session | Out-Null
        Write-Warning "UNEXPECTED: staff@demo.com was able to read unassigned patient $unassignedId!"
    } catch {
        $code = $_.Exception.Response.StatusCode.value__
        Write-Host "Access Control Check: staff@demo.com reading 11th (unassigned) patient returned HTTP $code (expected 403)." -ForegroundColor Green
    }
}

if ($syncFailures.Count -gt 0) {
    Write-Warning "`nSync failures ($($syncFailures.Count)):"
    $syncFailures | Format-Table -AutoSize
}
