param(
    [ValidateSet('build', 'start', 'stop')]
    [string]$Action = 'start'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$webRoot = Join-Path $root 'unpackage\dist\build\h5'
$runtime = Join-Path $root 'unpackage\nginx'
$nginx = 'D:\nginx-1.27.5\nginx-1.27.5\nginx.exe'
$address = 'http://127.0.0.1:8088/'
$prefix = $root.Replace('\', '/') + '/'
$config = 'deploy/nginx.conf'

if ($Action -eq 'build') {
    $compiler = 'D:\HBuilderX\plugins\uniapp-cli-vite'
    $env:UNI_HBUILDERX_PLUGINS = 'D:\HBuilderX\plugins'
    $env:HX_Version = '5.34'
    $env:UNI_INPUT_DIR = $root
    $env:UNI_OUTPUT_DIR = $webRoot
    Push-Location -LiteralPath $compiler
    try {
        & 'D:\HBuilderX\plugins\node\node.exe' '.\node_modules\@dcloudio\vite-plugin-uni\bin\uni.js' build -p h5
        if ($LASTEXITCODE -ne 0) { throw 'H5 build failed.' }
    } finally {
        Pop-Location
    }
    return
}

if ($Action -eq 'stop') {
    if (Test-Path -LiteralPath (Join-Path $runtime 'nginx.pid')) {
        & $nginx -e unpackage/nginx/error.log -p $prefix -c $config -s quit
        if ($LASTEXITCODE -ne 0) { throw 'Nginx did not stop cleanly.' }
    }
    return
}

if (-not (Test-Path -LiteralPath (Join-Path $webRoot 'index.html'))) {
    throw 'H5 build missing. Run local.ps1 build first.'
}

[void][IO.Directory]::CreateDirectory($runtime)
& $nginx -e unpackage/nginx/error.log -p $prefix -c $config -t
if ($LASTEXITCODE -ne 0) { throw 'Invalid Nginx configuration.' }

if (Test-Path -LiteralPath (Join-Path $runtime 'nginx.pid')) {
    & curl.exe --noproxy '*' --fail --silent --show-error --max-time 5 --output NUL $address
    if ($LASTEXITCODE -ne 0) { throw 'Nginx PID exists, but the local site is unavailable. Check unpackage/nginx/error.log.' }
    Write-Output $address
    return
}

Write-Output "Starting the local site at $address"
& $nginx -e unpackage/nginx/error.log -p $prefix -c $config -g 'daemon off;'
if ($LASTEXITCODE -ne 0) { throw 'Nginx startup failed. Check unpackage/nginx/error.log.' }
