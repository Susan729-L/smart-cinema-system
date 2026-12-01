#requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string]$Image,

    [Parameter(Mandatory)]
    [ValidateRange(1, 65535)]
    [int]$ContainerPort,

    [Parameter(Mandatory)]
    [ValidatePattern('^/[^\r\n]*$')]
    [string]$ReadinessPath,

    [Parameter(Mandatory)]
    [ValidatePattern('^/[^\r\n]*$')]
    [string]$LivenessPath,

    [ValidatePattern('^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$')]
    [string]$ConfigMapName,

    [ValidatePattern('^[a-z0-9]([-a-z0-9.]*[a-z0-9])?$')]
    [string]$SecretName
)

$ErrorActionPreference = 'Stop'
$sources = @()
if ($ConfigMapName) {
    $sources += '            - configMapRef:'
    $sources += "                name: $ConfigMapName"
}
if ($SecretName) {
    $sources += '            - secretRef:'
    $sources += "                name: $SecretName"
}
$environment = ''
if ($sources.Count) {
    $environment = (@('          envFrom:') + $sources) -join "`n"
}

$values = @{
    IMAGE = ConvertTo-Json -InputObject $Image -Compress
    CONTAINER_PORT = [string]$ContainerPort
    READINESS_PATH = ConvertTo-Json -InputObject $ReadinessPath -Compress
    LIVENESS_PATH = ConvertTo-Json -InputObject $LivenessPath -Compress
    ENVIRONMENT = $environment
}
$template = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'order-service.yaml.tmpl') -Raw
[regex]::Replace($template, '\{\{([A-Z_]+)\}\}', {
    param($match)
    return $values[$match.Groups[1].Value]
})
