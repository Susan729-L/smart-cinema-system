#requires -Version 5.1
$ErrorActionPreference = 'Stop'

function New-LocalSecret {
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $bytes = New-Object byte[] 24
        $random.GetBytes($bytes)
        return 'Aa1!' + [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
    } finally {
        $random.Dispose()
    }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw 'Docker with the Compose plugin is required.'
    }
    & docker compose version --short
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose is unavailable.' }

    if (-not (Test-Path -LiteralPath '.env' -PathType Leaf)) {
        $settings = Get-Content -LiteralPath '.env.example' | ForEach-Object {
            if ($_ -match '^[A-Z_]+=$') { $_ + (New-LocalSecret) } else { $_ }
        }
        $path = Join-Path $PSScriptRoot '.env'
        $file = [IO.File]::Open($path, [IO.FileMode]::CreateNew)
        try {
            $writer = [IO.StreamWriter]::new($file)
            try { $writer.WriteLine($settings -join "`n") } finally { $writer.Dispose() }
        } finally {
            $file.Dispose()
        }
        Write-Host 'Created deploy/.env with local credentials.'
    }

    & docker compose --env-file .env -f compose.yaml config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Compose configuration validation failed.' }

    & docker compose --env-file .env -f compose.yaml up -d --build --wait --wait-timeout 300
    if ($LASTEXITCODE -ne 0) { throw 'Compose startup failed. Inspect docker compose ps and docker compose logs.' }

    & docker compose --env-file .env -f compose.yaml ps
    if ($LASTEXITCODE -ne 0) { throw 'Could not read Compose service status.' }
} finally {
    Pop-Location
}
