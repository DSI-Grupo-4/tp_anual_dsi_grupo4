[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [ValidateSet("web", "donaciones", "incentivos", "notificaciones", "logistica")]
    [string[]]$Service = @("web", "donaciones", "incentivos", "notificaciones", "logistica")
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$runDirectory = Join-Path $repoRoot ".servicios"
$composeFile = Join-Path $repoRoot "docker-compose.integration.yml"
$keycloakEnv = Join-Path $repoRoot "keycloak\.env"
# Solo baja la infraestructura (RabbitMQ, MySQL, Mongo, Adminer, n8n, Mailpit y
# Keycloak) si se pidieron todos los servicios --
# si se pasó un subconjunto puntual (-Service donaciones), el resto puede
# seguir dependiendo de ella.
$stopAll = -not $PSBoundParameters.ContainsKey("Service")
$modules = @{
    donaciones = "servicio-donaciones"
    incentivos = "servicio-incentivos"
    notificaciones = "servicio-notificaciones"
    logistica = "servicio-logistica"
    web = "servicio-web"
}
$failed = $false

# Un servicio gobernado por el supervisor (ver supervision/README.md) no se
# detiene matando el PID: el supervisor lo vuelve a levantar en el acto. Hay que
# parar al supervisor, que al salir baja los cinco servicios.
$supervisorPidFile = Join-Path $repoRoot ".pids\supervisor.pid"
if (Test-Path -LiteralPath $supervisorPidFile) {
    $supervisorPid = 0
    $stored = (Get-Content -LiteralPath $supervisorPidFile -Raw).Trim()
    if ([int]::TryParse($stored, [ref]$supervisorPid) -and $supervisorPid -gt 0 -and
        $null -ne (Get-Process -Id $supervisorPid -ErrorAction SilentlyContinue)) {
        Write-Warning "Los servicios los gobierna el supervisor (PID $supervisorPid)."
        Write-Host "Matar los PID aca no serviria: el supervisor los vuelve a levantar."
        Write-Host "Para el supervisor y los cinco servicios bajan con el:"
        Write-Host "  Ctrl+C donde corre, o  Stop-Process -Id $supervisorPid"
        exit 1
    }
}

foreach ($name in $Service) {
    $pidFile = Join-Path $runDirectory ($name + ".pid")
    if (-not (Test-Path -LiteralPath $pidFile)) {
        Write-Host "$name no tiene un proceso registrado."
        continue
    }

    $serviceProcessId = 0
    $storedPid = (Get-Content -LiteralPath $pidFile -Raw).Trim()
    if (-not [int]::TryParse($storedPid, [ref]$serviceProcessId) -or $serviceProcessId -le 0) {
        Write-Warning "PID invalido para $name. No se detuvo ningun proceso."
        $failed = $true
        continue
    }

    $process = Get-CimInstance Win32_Process -Filter "ProcessId = $serviceProcessId"
    if ($null -eq $process) {
        if ($PSCmdlet.ShouldProcess($pidFile, "Eliminar PID de proceso finalizado")) {
            Remove-Item -LiteralPath $pidFile
        }
        Write-Host "$name ya estaba detenido."
        continue
    }

    # Evita detener un programa ajeno si Windows reutilizo un PID antiguo.
    $pomPath = Join-Path $repoRoot ($modules[$name] + "\pom.xml")
    if (-not $process.CommandLine -or
        $process.CommandLine.IndexOf($pomPath, [StringComparison]::OrdinalIgnoreCase) -lt 0 -or
        $process.CommandLine.IndexOf("spring-boot:run", [StringComparison]::OrdinalIgnoreCase) -lt 0) {
        Write-Warning "El PID $serviceProcessId no corresponde al arranque de $name. No se detuvo."
        $failed = $true
        continue
    }

    if ($PSCmdlet.ShouldProcess("$name (PID $serviceProcessId)", "Terminar Maven y sus procesos hijos")) {
        # /T incluye Java; /F permite cerrar los procesos de consola ocultos.
        & taskkill.exe /PID $serviceProcessId /T /F
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "No se pudo detener $name. Se conserva su archivo PID."
            $failed = $true
            continue
        }
        Remove-Item -LiteralPath $pidFile
        Write-Host "$name detenido."
    }
}

if ($stopAll -and $PSCmdlet.ShouldProcess($composeFile, "Bajar infraestructura (RabbitMQ, MySQL, Mongo, Adminer, n8n, Mailpit y Keycloak si está arriba)")) {
    Write-Host "Deteniendo infraestructura (RabbitMQ, MySQL, Mongo, Adminer, n8n, Mailpit y Keycloak si está arriba)..."
    # Con "--profile auth" también baja Keycloak, que guarda sus datos en MySQL.
    # Sin "-v": los volúmenes y los datos se conservan.
    if (Test-Path -LiteralPath $keycloakEnv) {
        docker compose --env-file $keycloakEnv -f $composeFile --profile auth down
    } else {
        docker compose -f $composeFile --profile auth down
    }
}

if ($failed) {
    throw "No se pudieron detener todos los servicios solicitados. Revisa los avisos anteriores."
}
