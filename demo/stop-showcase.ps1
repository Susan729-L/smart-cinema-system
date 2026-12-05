#requires -Version 5.1
$ErrorActionPreference='Stop'
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
 foreach ($candidate in @((Join-Path $env:LOCALAPPDATA 'Programs/DockerDesktop/resources/bin'), 'C:\Program Files\Docker\Docker\resources\bin')) {
  if (Test-Path -LiteralPath (Join-Path $candidate 'docker.exe')) { $env:PATH=$candidate+';'+$env:PATH;break }
 }
}
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker Desktop is not available.' }
$root=$PSScriptRoot
$project='cinema-showcase'
if (-not (Test-Path -LiteralPath (Join-Path $root '.env'))) { throw '请先运行start-demo.bat初始化本目录。' }
if(Test-Path -LiteralPath (Join-Path $root '.env')) {
 foreach($line in [IO.File]::ReadAllLines((Join-Path $root '.env'),[Text.Encoding]::UTF8)) { if($line.StartsWith('COMPOSE_PROJECT_NAME=')){$project=$line.Substring(21)} }
}
Push-Location -LiteralPath $root
try {
 & docker compose --env-file .env -p $project -f compose.yaml stop
 if ($LASTEXITCODE -ne 0) { throw '停止失败，请检查Docker Desktop和本目录配置。数据卷未删除。' }
} finally {Pop-Location}
