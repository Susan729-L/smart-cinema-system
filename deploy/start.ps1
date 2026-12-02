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
    } else {
        $path = Join-Path $PSScriptRoot '.env'
        $current = [IO.File]::ReadAllText($path)
        $orderSecrets = @('REDIS_PASSWORD', 'ORDER_SERVICE_BEARER_TOKEN', 'ORDER_RECONCILE_BEARER_TOKEN')
        $additions = foreach ($name in $orderSecrets) {
            if ($current -notmatch ('(?m)^\s*' + $name + '\s*=')) {
                $name + '=' + (New-LocalSecret)
            }
        }
        if ($additions) {
            [IO.File]::AppendAllText($path, "`n" + ($additions -join "`n") + "`n")
            Write-Host 'Added missing local order credentials to deploy/.env.'
        }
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
