<#
.SYNOPSIS
Levanta un servicio Java en primer plano, o componentes de observabilidad en Docker.
.EXAMPLE
.\run-servicio.ps1 web
.EXAMPLE
.\run-servicio.ps1 donaciones -SkipInfrastructure
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true, Position=0)]
    [ValidateSet('donaciones','incentivos','notificaciones','logistica','web','observabilidad','grafana','prometheus','logs','trazas')]
    [string]$Service,
    [switch]$SkipInfrastructure,
    [switch]$NoKeycloak
)
$ErrorActionPreference = 'Stop'
$repoRoot = $PSScriptRoot
$keycloakEnv = Join-Path $repoRoot 'keycloak\.env'

# Los componentes de observabilidad no necesitan Maven ni Keycloak.
if ($Service -in @('observabilidad', 'grafana', 'prometheus', 'logs', 'trazas')) {
    if ($SkipInfrastructure -or $NoKeycloak) {
        throw 'Las opciones -SkipInfrastructure y -NoKeycloak solo aplican a los servicios Java.'
    }
    & (Join-Path $repoRoot 'observabilidad\preparar.ps1')
    # observabilidad = todo; grafana = Grafana con sus tres fuentes de datos; logs = Loki + Alloy; trazas = Tempo.
    [string[]]$targets = switch ($Service) {
        'prometheus' { @('prometheus') }
        'logs' { @('loki', 'alloy') }
        'trazas' { @('tempo') }
        default { @('prometheus', 'loki', 'tempo', 'alloy', 'grafana') }
    }
    & docker compose -f (Join-Path $repoRoot 'observabilidad\docker-compose.yml') up -d --wait --wait-timeout 180 @targets
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo iniciar observabilidad.' }
    Write-Host 'Prometheus: http://localhost:9090'
    if ($Service -notin @('prometheus', 'logs', 'trazas')) { Write-Host 'Grafana: http://localhost:3000 (usuario admin; clave en observabilidad/.runtime/grafana-password)' }
    if ($Service -in @('logs', 'grafana', 'observabilidad')) { Write-Host 'Logs: Loki recibe los JSON de observabilidad/.runtime/logs (Alloy). Dashboard: Logs y trazas' }
    if ($Service -in @('trazas', 'grafana', 'observabilidad')) { Write-Host 'Trazas: Tempo recibe OTLP en http://localhost:4318 (los servicios Java lo usan por defecto)' }
    return
}

$module = "servicio-$Service"
$ports = @{donaciones=8080; incentivos=8081; notificaciones=8082; logistica=8083; web=8085}

function Read-ServiceEnv([string]$Path) {
    $values = @{}
    if (-not (Test-Path -LiteralPath $Path)) { return $values }
    foreach ($rawLine in [IO.File]::ReadAllLines($Path)) {
        $line = $rawLine.TrimStart([char]0xFEFF).Trim()
        if (-not $line -or $line.StartsWith('#')) { continue }
        if ($line -notmatch '^([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
            throw "Linea no valida en $Path. Usar CLAVE=VALOR."
        }
        $key = $Matches[1]; $value = $Matches[2].Trim()
        if ($key -in @('HOME','CODEX_HOME','PSHOME')) { throw "Variable reservada en ${Path}: $key" }
        if ($value.Length -ge 2 -and (
            ($value.StartsWith('"') -and $value.EndsWith('"')) -or
            ($value.StartsWith("'") -and $value.EndsWith("'"))
        )) { $value = $value.Substring(1, $value.Length - 2) }
        $values[$key] = $value
    }
    return $values
}
function Invoke-ServiceCompose([string[]]$Arguments) {
    $composeArgs = @()
    if (Test-Path -LiteralPath $keycloakEnv) { $composeArgs += @('--env-file', $keycloakEnv) }
    $composeArgs += @('-f', (Join-Path $repoRoot 'docker-compose.integration.yml'))
    & docker compose @composeArgs @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'Fallo Docker Compose; no se inicia el servicio Java.' }
}

$serviceValues = Read-ServiceEnv (Join-Path $repoRoot "$module\.env")
$keycloakValues = Read-ServiceEnv $keycloakEnv
$authValue = [Environment]::GetEnvironmentVariable('SEGURIDAD_HABILITADA', 'Process')
if ($serviceValues.ContainsKey('SEGURIDAD_HABILITADA')) { $authValue = $serviceValues['SEGURIDAD_HABILITADA'] }
if ([string]::IsNullOrWhiteSpace($authValue)) { $authValue = if (Test-Path -LiteralPath $keycloakEnv) { 'true' } else { 'false' } }
if ($authValue -notin @('true','false')) { throw 'SEGURIDAD_HABILITADA debe ser true o false.' }
if ($NoKeycloak) { $authValue = 'false' }
$authEnabled = $authValue -eq 'true'
# El front sigue necesitando Keycloak para el login aunque no propague tokens.
$startAuth = -not $NoKeycloak -and ($authEnabled -or $Service -eq 'web')
$secretKey = switch ($Service) {
    web { 'KEYCLOAK_WEB_CLIENT_SECRET' }
    donaciones { 'KEYCLOAK_DONACIONES_CLIENT_SECRET' }
    incentivos { 'KEYCLOAK_INCENTIVOS_CLIENT_SECRET' }
    default { $null }
}
$secret = [Environment]::GetEnvironmentVariable('KEYCLOAK_CLIENT_SECRET', 'Process')
if ($secretKey -and $keycloakValues.ContainsKey($secretKey) -and -not $secret) { $secret = $keycloakValues[$secretKey] }
if ($serviceValues.ContainsKey('KEYCLOAK_CLIENT_SECRET')) { $secret = $serviceValues['KEYCLOAK_CLIENT_SECRET'] }
if ($startAuth -and $secretKey -and [string]::IsNullOrWhiteSpace($secret)) {
    throw "Falta KEYCLOAK_CLIENT_SECRET en $module/.env o $secretKey en keycloak/.env."
}
$maven = Get-Command mvn.cmd -ErrorAction SilentlyContinue
if (-not $maven) { $maven = Get-Command mvn -ErrorAction SilentlyContinue }
if (-not $maven) { throw 'No se encontro Maven en PATH.' }

if (-not $SkipInfrastructure) {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'No se encontro Docker; usar -SkipInfrastructure para infraestructura externa.' }
    # Compose incluye n8n y exige que exista este archivo aun sin iniciarlo.
    $credentialsEnv = Join-Path $repoRoot 'servicio-incentivos\credentials.env'
    if (-not (Test-Path -LiteralPath $credentialsEnv)) {
        [IO.File]::WriteAllText($credentialsEnv, '')
        Write-Host 'Se creo credentials.env vacio para Compose; no se inicia n8n.'
    }
    $dependencies = switch ($Service) {
        donaciones { @('mysql','rabbitmq') }
        incentivos { @('mysql','rabbitmq') }
        notificaciones { @('mysql','rabbitmq','mailpit') }
        # El sistema consume Logistica desde Render y los lanzadores masivos no
        # la inician. Pedirla por nombre sigue levantandola, con su Mongo, que
        # vive detras de un perfil de Compose.
        logistica { @('mongo') }
        web { @() }
    }
    $dependenciesProfile = if ($Service -eq 'logistica') { @('--profile','logistica-local') } else { @() }
    if ($dependencies.Count -gt 0) {
        Invoke-ServiceCompose -Arguments ($dependenciesProfile + @('up','-d','--wait','--wait-timeout','180') + $dependencies)
    }
    if ($startAuth) {
        if (-not (Test-Path -LiteralPath $keycloakEnv)) { throw 'Falta keycloak/.env. Para Keycloak externo usar -SkipInfrastructure.' }
        Invoke-ServiceCompose -Arguments @('--profile','auth','up','-d','--wait','--wait-timeout','180','keycloak','mailpit')
        Invoke-ServiceCompose -Arguments @('--profile','auth','run','--rm','--no-deps','keycloak-config')
    }
}

# Restaurar el entorno de la terminal incluso si Maven falla o se interrumpe.
$privateKeys = @('KEYCLOAK_ADMIN_USERNAME','KEYCLOAK_ADMIN_PASSWORD','KEYCLOAK_ADMIN_PASSWORD_PREVIOUS',
    'KEYCLOAK_DB_PASSWORD','KEYCLOAK_DB_ROOT_PASSWORD','KEYCLOAK_WEB_CLIENT_SECRET',
    'KEYCLOAK_DONACIONES_CLIENT_SECRET','KEYCLOAK_INCENTIVOS_CLIENT_SECRET','GOOGLE_CLIENT_ID','GOOGLE_CLIENT_SECRET')
$updates = @{}
foreach ($key in @('KEYCLOAK_URL','KEYCLOAK_ISSUER','DONATRACK_WEB_URL')) {
    if ($keycloakValues.ContainsKey($key) -and -not [Environment]::GetEnvironmentVariable($key,'Process')) { $updates[$key] = $keycloakValues[$key] }
}
foreach ($key in $serviceValues.Keys) { $updates[$key] = $serviceValues[$key] }
foreach ($key in $privateKeys) { $updates[$key] = $null }
$updates['SEGURIDAD_HABILITADA'] = $authValue
# Logs JSON para Loki (Entrega 7, persona 2): el archivo lo lee Alloy desde observabilidad/.runtime/logs.
New-Item -ItemType Directory -Force (Join-Path $repoRoot 'observabilidad\.runtime\logs') | Out-Null
$updates['DONATRACK_LOG_FILE'] = Join-Path $repoRoot "observabilidad\.runtime\logs\$module.log"
$updates['KEYCLOAK_CLIENT_SECRET'] = if ($startAuth -and $secretKey) { $secret } else { $null }
$previous = @{}
try {
    foreach ($key in $updates.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
        [Environment]::SetEnvironmentVariable($key,$updates[$key],'Process')
    }
    Push-Location -LiteralPath $repoRoot
    try {
        Write-Host "Iniciando $module en http://localhost:$($ports[$Service]). Ctrl+C para detenerlo."
        if ($NoKeycloak -and $Service -eq 'web') { Write-Warning 'Sin Keycloak el front solo permite probar las paginas publicas; el login sigue existiendo.' }
        & $maven.Source '-pl' $module 'spring-boot:run' "-Dspring-boot.run.arguments=--server.port=$($ports[$Service])"
        if ($LASTEXITCODE -ne 0) { throw "Maven termino con codigo $LASTEXITCODE." }
    } finally { Pop-Location }
} finally {
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
}
