$ErrorActionPreference = 'Stop'

# Login with predefined mock user
$loginResponse = Invoke-RestMethod -Uri "http://localhost:8080/api/auth/login" -Method Post -ContentType "application/json" -Body '{"email":"provider@demo.com","password":"Demo123!"}'
$token = $loginResponse.token

# Find patients
$patients = Invoke-RestMethod -Uri "http://localhost:8080/api/patients" -Method Get -Headers @{Authorization="Bearer $token"}
$patientId = $patients.content[0].id

# Try AI Summary
try {
    $aiResponse = Invoke-RestMethod -Uri "http://localhost:8080/api/patients/$patientId/ai/summary" -Method Post -Headers @{Authorization="Bearer $token"} -ContentType "application/json" -Body '{}'
    Write-Host "Success, got response!"
} catch {
    Write-Host "Caught Exception:"
    $ex = $_.Exception
    Write-Host $ex.Message
    $reader = New-Object System.IO.StreamReader($ex.Response.GetResponseStream())
    $errorDetails = $reader.ReadToEnd()
    Write-Host "Error Details: $errorDetails"
}
