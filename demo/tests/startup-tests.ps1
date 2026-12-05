#requires -Version 5.1
param([string]$Output)
$ErrorActionPreference='Stop'
$sourceRoot=Split-Path -Parent $PSScriptRoot
$testRoot=Join-Path ([IO.Path]::GetTempPath()) ('cinema-startup-test-'+[Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($testRoot) | Out-Null
$results=New-Object System.Collections.Generic.List[object]
function Assert-Check([string]$Name,[bool]$Ok) {
 $results.Add(@{case=$Name;passed=$Ok})
 if (-not $Ok) { throw $Name }
}
function docker {
 $global:LASTEXITCODE=0
 if ($args[0] -eq 'info') { return 'linux' }
 if ($global:cinemaStartupTestFailStop) { $global:LASTEXITCODE=9 }
}
function Invoke-WebRequest { throw 'TEST_STOP_AFTER_COMPOSE_CONFIG' }
try {
 foreach ($pair in @(@('start-showcase.ps1','start-demo.ps1'),@('stop-showcase.ps1','stop-demo.ps1'))) {
  Copy-Item -LiteralPath (Join-Path $sourceRoot $pair[0]) -Destination (Join-Path $testRoot $pair[1])
 }
 [IO.File]::WriteAllText((Join-Path $testRoot 'compose.yaml'),'services: {}')
 $startScript=Join-Path $testRoot 'start-demo.ps1'
 try { & $startScript -Port 0 -NoOpen;throw 'Expected rejection' } catch {
  Assert-Check 'port-zero-rejected-before-startup' ($_.FullyQualifiedErrorId -like '*Validation*')
 }
 try { & $startScript -Port 8096 -MetricsPort 8096 -NoOpen;throw 'Expected rejection' } catch {
  Assert-Check 'duplicate-published-ports-rejected' ($_.Exception.Message -like '*65535*')
 }
 Assert-Check 'invalid-port-config-not-persisted' (-not (Test-Path -LiteralPath (Join-Path $testRoot '.env')))
 try { & $startScript -Project 'cinema-isolated-test' -Port 8096 -MetricsPort 9196 -NoOpen } catch {
  if ($_.Exception.Message -ne 'TEST_STOP_AFTER_COMPOSE_CONFIG') { throw }
 }
 $first=[IO.File]::ReadAllText((Join-Path $testRoot '.env'))
 Assert-Check 'explicit-project-and-ports-saved' ($first -match '(?m)^GATEWAY_PORT=8096\r?$' -and $first -match '(?m)^PROMETHEUS_PORT=9196\r?$' -and $first -match '(?m)^COMPOSE_PROJECT_NAME=cinema-isolated-test\r?$')
 try { & $startScript -NoOpen } catch {
  if ($_.Exception.Message -ne 'TEST_STOP_AFTER_COMPOSE_CONFIG') { throw }
 }
 Assert-Check 'restart-retains-custom-ports-project-and-secrets' ($first -eq [IO.File]::ReadAllText((Join-Path $testRoot '.env')))
 try { & $startScript -Project 'wrong-project' -NoOpen;throw 'Expected rejection' } catch {
  Assert-Check 'existing-directory-cannot-switch-project-silently' ($_.Exception.Message -like '*Compose*')
 }
 $global:cinemaStartupTestFailStop=$true
 try { & (Join-Path $testRoot 'stop-demo.ps1');throw 'Expected rejection' } catch {
  Assert-Check 'native-docker-stop-failure-is-reported' ($_.Exception.Message -like '*Docker Desktop*')
 }
 $json=@{environment='Windows PowerShell 5.1; isolated temporary directory and mocked Docker/HTTP; no actual containers started or stopped';checks=@($results.ToArray())} | ConvertTo-Json -Depth 6
 if ($Output) { [IO.File]::WriteAllText($Output,$json,[Text.UTF8Encoding]::new($false)) }
 Write-Host ('Startup script regression: '+$results.Count+' passed')
} finally {
 Remove-Variable -Name cinemaStartupTestFailStop -Scope Global -ErrorAction SilentlyContinue
 # Only the exact random test directory created above can be recursively removed.
 $resolved=[IO.Path]::GetFullPath($testRoot)
 $tempPrefix=[IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')+'\cinema-startup-test-'
 if (-not $resolved.StartsWith($tempPrefix,[StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe test cleanup path' }
 Remove-Item -LiteralPath $resolved -Recurse -Force
}
