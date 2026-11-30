param(
    [string]$CheckerUsername = 'checker01',
    [string]$Jar = '',
    [string]$Java = 'java'
)
$ErrorActionPreference = 'Stop'
$moduleRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Jar)) {
    $Jar = Join-Path $moduleRoot 'bin/auth-service-1.2.0.jar'
    if (-not (Test-Path -LiteralPath $Jar)) {
        $Jar = Join-Path $moduleRoot 'auth-service/target/auth-service-1.2.0.jar'
    }
}
if (-not (Test-Path -LiteralPath $Jar)) { throw 'Build the auth-service JAR first.' }
foreach ($key in @('DB_URL', 'DB_USERNAME', 'DB_PASSWORD', 'JWT_SECRET')) {
    if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($key))) {
        throw "Set $key before bootstrapping the shared CHECKER account."
    }
}
if ($env:DB_URL -notmatch '^jdbc:mysql:') { throw 'This helper requires the shared MySQL database, not a private dev H2 database.' }
$prior = @{}
foreach ($key in @('CHECKER_BOOTSTRAP_ENABLED', 'CHECKER_USERNAME', 'CHECKER_PASSWORD')) {
    $prior[$key] = [Environment]::GetEnvironmentVariable($key)
}
try {
    $secret = Read-Host 'Enter the new CHECKER password (8-64 characters, max 72 UTF-8 bytes)' -AsSecureString
    $env:CHECKER_PASSWORD = (New-Object System.Net.NetworkCredential('', $secret)).Password
    $env:CHECKER_USERNAME = $CheckerUsername
    $env:CHECKER_BOOTSTRAP_ENABLED = 'true'
    Write-Host 'Starting auth service with integration profile. Password is not passed on the command line.'
    Write-Host 'Look for checker_bootstrap result=CREATED or EXISTS_UNCHANGED. Existing passwords are never reset.'
    Write-Host 'After the initial run, start normally with bootstrap disabled. Stop this process with Ctrl+C when ready.'
    & $Java -jar $Jar --spring.profiles.active=integration
    if ($LASTEXITCODE -ne 0) { throw 'Auth service failed. Check the startup log.' }
} finally {
    foreach ($key in $prior.Keys) { [Environment]::SetEnvironmentVariable($key, $prior[$key], 'Process') }
    $secret = $null
}
