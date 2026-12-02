param(
    [ValidateSet('build', 'start', 'stop')]
    [string]$Action = 'start'
)

$ErrorActionPreference = 'Stop'
$frontend = Split-Path -Parent $PSScriptRoot
$deployment = Join-Path (Split-Path -Parent $frontend) 'deploy'

if ($Action -eq 'build') {
    Push-Location -LiteralPath $frontend
    try {
        & npm.cmd ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
        & npm.cmd run build:h5
        if ($LASTEXITCODE -ne 0) { throw 'H5 build failed.' }
    } finally {
        Pop-Location
    }
    return
}

if ($Action -eq 'stop') {
    $compose = Join-Path $deployment 'compose.yaml'
    $settings = Join-Path $deployment '.env'
    & docker compose --env-file $settings -f $compose stop nginx
    if ($LASTEXITCODE -ne 0) { throw 'Nginx did not stop cleanly.' }
    return
}

& (Join-Path $deployment 'start.ps1')
