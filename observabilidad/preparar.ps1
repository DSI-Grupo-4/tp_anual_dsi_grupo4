$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
$runtime = Join-Path $PSScriptRoot '.runtime'
New-Item -ItemType Directory -Force $runtime | Out-Null
# Logs JSON de los servicios Java; los lee Alloy (Compose) y los manda a Loki.
New-Item -ItemType Directory -Force (Join-Path $runtime 'logs') | Out-Null
function New-Secret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}
$utf8 = New-Object Text.UTF8Encoding($false)
if (-not (Test-Path '.env')) {
    [IO.File]::WriteAllText((Join-Path $PSScriptRoot '.env'), "OBS_METRICS_TOKEN=$(New-Secret)`n", $utf8)
}
$line = Get-Content '.env' | Where-Object { $_ -match '^OBS_METRICS_TOKEN=[a-f0-9]{64}$' }
if (@($line).Count -ne 1) { throw 'El .env debe contener OBS_METRICS_TOKEN con 64 caracteres hexadecimales sin comillas.' }
[IO.File]::WriteAllText((Join-Path $runtime 'metrics-token'), $line.Substring(18).Trim(), $utf8)
if (-not (Test-Path '.runtime/grafana-password')) {
    [IO.File]::WriteAllText((Join-Path $runtime 'grafana-password'), (New-Secret), $utf8)
}
Write-Host 'Configuracion preparada. Los secretos existentes se conservaron.'

} finally { Pop-Location }
