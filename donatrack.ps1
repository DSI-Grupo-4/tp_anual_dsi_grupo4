# Lanzador unico de DonaTrack: levanta, baja, revisa y prueba cualquier
# componente del sistema en el equipo propio. Equivalente de donatrack.sh.
#
# Todo lo que corre en un equipo de desarrollo esta aca, en cuatro categorias:
#
#   core     los cinco servicios Java del sistema
#   obs      el stack de observabilidad
#   infra    bases, broker, correo e identidad
#   super    el supervisor, que vigila y recupera lo de core e infra
#
# Uso: .\donatrack.ps1 <accion> [objetivo ...] [opciones]
#
#   .\donatrack.ps1 up                    todo
#   .\donatrack.ps1 up core               los cinco servicios
#   .\donatrack.ps1 up grafana mysql      componentes sueltos
#   .\donatrack.ps1 down donaciones       baja a proposito: NO lo recupera nadie
#   .\donatrack.ps1 probar donaciones     lo tira y mide si el supervisor lo levanta
#   .\donatrack.ps1 status                estado de los 20 componentes
#   .\donatrack.ps1 logs grafana          sigue el log
#   .\donatrack.ps1 listar                que objetivos acepta
#
# Opciones: -SinKeycloak  arranca core con la seguridad de las APIs apagada
#           -SinBuild     no compila aunque falten jars
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Accion = "status",

    [Parameter(Position = 1, ValueFromRemainingArguments = $true)]
    [string[]]$Objetivo = @(),

    [switch]$SinKeycloak,
    [switch]$SinBuild
)

$ErrorActionPreference = "Stop"

# Desde PowerShell 7.4 un comando externo que sale con codigo distinto de cero
# se convierte en error terminante cuando ErrorActionPreference es Stop. Varias
# consultas de aca preguntan justamente por algo que puede no existir
# ('docker inspect' de un contenedor ausente), y el codigo de salida se revisa
# a mano, asi que se apaga esa conversion.
if (Test-Path Variable:PSNativeCommandUseErrorActionPreference) {
    $PSNativeCommandUseErrorActionPreference = $false
}

$raiz = $PSScriptRoot
Set-Location -LiteralPath $raiz

$dirPids    = Join-Path $raiz ".pids"
$dirLogs    = Join-Path $raiz "logs"
$envKeycloak = Join-Path $raiz "keycloak\.env"
$composeApp = Join-Path $raiz "docker-compose.integration.yml"
$composeObs = Join-Path $raiz "observabilidad\docker-compose.yml"
$pidSupervisor = Join-Path $dirPids "supervisor.pid"

# ---------------------------------------------------------------------------
# Catalogo de componentes
#
# Una sola fuente de verdad: de aca salen las categorias, la resolucion de
# nombres, el orden de arranque y el de apagado. Agregar un componente es
# agregar una linea. Tiene que coincidir con el de donatrack.sh.
#
# enlace: que abrir en el navegador. "" = http://localhost:<puerto>; una ruta
# (/algo) la cuelga de ese puerto; una URL entera se usa tal cual (sirve cuando
# la consola web no esta en el puerto del servicio); $null = no se atiende por
# navegador y se muestra la direccion de conexion.
# ---------------------------------------------------------------------------
$catalogo = [ordered]@{
    mysql          = @{ cat = "infra"; donde = "compose-app";  puerto = 3306;  deps = @(); enlace = $null }
    mongo          = @{ cat = "infra"; donde = "compose-app";  puerto = 27017; deps = @(); enlace = $null }
    rabbitmq       = @{ cat = "infra"; donde = "compose-app";  puerto = 5672;  deps = @(); enlace = "http://localhost:15672" }
    mailpit        = @{ cat = "infra"; donde = "compose-app";  puerto = 8025;  deps = @(); enlace = "" }
    adminer        = @{ cat = "infra"; donde = "compose-app";  puerto = 8090;  deps = @(); enlace = "" }
    n8n            = @{ cat = "infra"; donde = "compose-app";  puerto = 5678;  deps = @(); enlace = "" }
    keycloak       = @{ cat = "infra"; donde = "compose-auth"; puerto = 8180;  deps = @("mysql"); enlace = "" }
    prometheus     = @{ cat = "obs";   donde = "compose-obs";  puerto = 9090;  deps = @(); enlace = "" }
    alertmanager   = @{ cat = "obs";   donde = "compose-obs";  puerto = 9093;  deps = @(); enlace = "" }
    blackbox       = @{ cat = "obs";   donde = "compose-obs";  puerto = 9115;  deps = @(); enlace = "" }
    loki           = @{ cat = "obs";   donde = "compose-obs";  puerto = 3100;  deps = @(); enlace = $null }
    tempo          = @{ cat = "obs";   donde = "compose-obs";  puerto = 3200;  deps = @(); enlace = $null }
    alloy          = @{ cat = "obs";   donde = "compose-obs";  puerto = $null; deps = @("loki"); enlace = $null }
    grafana        = @{ cat = "obs";   donde = "compose-obs";  puerto = 3000;  deps = @("prometheus", "loki", "tempo"); enlace = "" }
    donaciones     = @{ cat = "core";  donde = "java";         puerto = 8080;  deps = @("mysql", "rabbitmq"); enlace = "/swagger-ui.html" }
    incentivos     = @{ cat = "core";  donde = "java";         puerto = 8081;  deps = @("mysql", "rabbitmq"); enlace = "/swagger-ui.html" }
    notificaciones = @{ cat = "core";  donde = "java";         puerto = 8082;  deps = @("mysql", "rabbitmq", "mailpit"); enlace = "/swagger-ui/index.html" }
    logistica      = @{ cat = "core";  donde = "java";         puerto = 8083;  deps = @("mongo"); enlace = "/swagger-ui/index.html" }
    web            = @{ cat = "core";  donde = "java";         puerto = 8085;  deps = @(); enlace = "" }
    supervisor     = @{ cat = "super"; donde = "java-super";   puerto = $null; deps = @(); enlace = $null }
}

# Orden de arranque: infra, observabilidad, core, supervisor. Web al final de
# core porque consume las APIs de los otros cuatro.
$ordenUp = @("mysql", "mongo", "rabbitmq", "mailpit", "adminer", "n8n", "keycloak",
             "prometheus", "alertmanager", "blackbox", "loki", "tempo", "alloy", "grafana",
             "donaciones", "incentivos", "notificaciones", "logistica", "web",
             "supervisor")

# ---------------------------------------------------------------------------
# Utilidades del catalogo
# ---------------------------------------------------------------------------
function Existe([string]$n)     { return $catalogo.Contains($n) }
function Categoria([string]$n)  { return $catalogo[$n].cat }
function Donde([string]$n)      { return $catalogo[$n].donde }
function Puerto([string]$n)     { return $catalogo[$n].puerto }
function Deps([string]$n)       { return $catalogo[$n].deps }

# Direccion para abrir en el navegador, ya lista para clickear. Cadena vacia si
# el componente no se atiende por HTTP: ahi no sirve un enlace.
function Enlace([string]$n) {
    $crudo = $catalogo[$n].enlace
    $p = $catalogo[$n].puerto
    if ($null -eq $crudo) { return "" }
    if ($crudo -like "http*") { return $crudo }
    if (-not $p) { return "" }
    return "http://localhost:$p$crudo"
}

# Que mostrar al lado del nombre: el enlace si se puede abrir, y si no la
# direccion de conexion (mysql, mongo) o nada (alloy, supervisor).
function DireccionDe([string]$n) {
    $u = Enlace $n
    if ($u) { return $u }
    $p = $catalogo[$n].puerto
    if ($p) { return "localhost:$p" }
    return ""
}

function DeCategoria([string]$cat) {
    return @($catalogo.Keys | Where-Object { $catalogo[$_].cat -eq $cat })
}

function Resolver([string[]]$pedidos) {
    $elegidos = New-Object System.Collections.Generic.List[string]
    if (-not $pedidos -or $pedidos.Count -eq 0 -or $pedidos -contains "todo") {
        $ordenUp | ForEach-Object { $elegidos.Add($_) }
    } else {
        foreach ($o in $pedidos) {
            if ([string]::IsNullOrWhiteSpace($o)) { continue }
            if ($o -in @("core", "obs", "infra", "super")) {
                DeCategoria $o | ForEach-Object { $elegidos.Add($_) }
            } elseif (Existe $o) {
                $elegidos.Add($o)
            } else {
                throw "No conozco el componente '$o'. Mira: .\donatrack.ps1 listar"
            }
        }
    }
    # Reordena segun $ordenUp y quita duplicados.
    return @($ordenUp | Where-Object { $elegidos -contains $_ })
}

# ---------------------------------------------------------------------------
# Compose
# ---------------------------------------------------------------------------
# Ojo: no usar $args como nombre de variable. Es una variable automatica de
# PowerShell (los argumentos de la funcion) y asignarla rompe el pasaje.
function InvokeCompose([string]$donde, [string[]]$comando) {
    $opciones = @()
    switch ($donde) {
        "compose-app" {
            $opciones += @("-f", $composeApp)
            if (Test-Path -LiteralPath $envKeycloak) { $opciones += @("--env-file", $envKeycloak) }
        }
        "compose-auth" {
            $opciones += @("-f", $composeApp)
            if (Test-Path -LiteralPath $envKeycloak) { $opciones += @("--env-file", $envKeycloak) }
            $opciones += @("--profile", "auth")
        }
        "compose-obs" { $opciones += @("-f", $composeObs) }
    }
    & docker compose @opciones @comando
}

# 'docker info' tarda cerca de un segundo. Preguntarlo por cada componente
# haria que un 'status' de 17 componentes tarde casi veinte, asi que se
# responde una sola vez por corrida.
$script:hayDocker = $null
function HayDocker {
    if ($null -ne $script:hayDocker) { return $script:hayDocker }
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        $script:hayDocker = $false
    } else {
        & docker info *> $null
        $script:hayDocker = ($LASTEXITCODE -eq 0)
    }
    return $script:hayDocker
}

# ---------------------------------------------------------------------------
# Estado de un componente
# ---------------------------------------------------------------------------
function SupervisorVivo {
    if (-not (Test-Path -LiteralPath $pidSupervisor)) { return $false }
    $texto = (Get-Content -LiteralPath $pidSupervisor -Raw).Trim()
    $valor = 0
    if (-not [int]::TryParse($texto, [ref]$valor) -or $valor -le 0) { return $false }
    return $null -ne (Get-Process -Id $valor -ErrorAction SilentlyContinue)
}

function MarcaDetenido([string]$n) { return Join-Path $dirPids "servicio-$n.detenido" }
function DetenidoAProposito([string]$n) { return Test-Path -LiteralPath (MarcaDetenido $n) }

function PidDe([string]$n) {
    $archivo = Join-Path $dirPids "servicio-$n.pid"
    if (-not (Test-Path -LiteralPath $archivo)) { return $null }
    $texto = (Get-Content -LiteralPath $archivo -Raw).Trim()
    $valor = 0
    if (-not [int]::TryParse($texto, [ref]$valor) -or $valor -le 0) { return $null }
    if ($null -eq (Get-Process -Id $valor -ErrorAction SilentlyContinue)) { return $null }
    return $valor
}

function NombreContenedor([string]$n) {
    if ($n -eq "n8n") {
        $encontrado = & docker ps -a --filter "name=n8n" --format "{{.Names}}" 2>$null
        if ($encontrado) { return ($encontrado -split "`n")[0].Trim() }
        return $null
    }
    return "donatrack-$n"
}

# Devuelve: arriba | abajo | detenido | enfermo | ausente
function EstadoDe([string]$n) {
    switch (Donde $n) {
        "java" {
            if (DetenidoAProposito $n) { return "detenido" }
            if (PidDe $n) { return "arriba" }
            return "abajo"
        }
        "java-super" { if (SupervisorVivo) { return "arriba" } else { return "abajo" } }
        default {
            if (-not (HayDocker)) { return "ausente" }
            $contenedor = NombreContenedor $n
            if (-not $contenedor) { return "ausente" }
            $estado = & docker inspect -f "{{.State.Status}}" $contenedor 2>$null
            if ($LASTEXITCODE -ne 0 -or -not $estado) { return "ausente" }
            if ($estado.Trim() -ne "running") { return "abajo" }
            $salud = & docker inspect -f "{{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}}" $contenedor 2>$null
            if ($salud -and $salud.Trim() -eq "unhealthy") { return "enfermo" }
            return "arriba"
        }
    }
}

# Un servicio de core esta recuperado cuando ATIENDE, no cuando tiene proceso:
# Spring Boot tarda decenas de segundos en escuchar. Medir el pidfile daria por
# buena una recuperacion que todavia no sirve para nada.
function Atiende([string]$n) {
    if ((EstadoDe $n) -ne "arriba") { return $false }
    if ((Donde $n) -ne "java") { return $true }
    try {
        $r = Invoke-WebRequest -Uri "http://localhost:$(Puerto $n)/actuator/health/liveness" `
            -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
        return $r.StatusCode -eq 200
    } catch { return $false }
}

# ---------------------------------------------------------------------------
# Compilado
# ---------------------------------------------------------------------------
function JarDe([string]$n) {
    $target = Join-Path $raiz "servicio-$n\target"
    if (-not (Test-Path -LiteralPath $target)) { return $null }
    $jar = Get-ChildItem -LiteralPath $target -Filter "*.jar" -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike "*-sources.jar" -and $_.Name -notlike "*.original" } |
        Select-Object -First 1
    if ($jar) { return $jar.FullName }
    return $null
}

function Compilar {
    $mvn = Get-Command "mvn.cmd" -ErrorAction SilentlyContinue
    if (-not $mvn) { $mvn = Get-Command "mvn" -ErrorAction SilentlyContinue }
    # Write-Warning y no Write-Error: con ErrorActionPreference en Stop,
    # Write-Error corta el script y el 'return $false' nunca se ejecuta, asi
    # que quien llama no podria seguir con lo que si se puede levantar.
    if (-not $mvn) { Write-Warning "No se encontro Maven. Verifica que 'mvn -version' funcione."; return $false }
    Write-Host "==> Compilando los modulos (puede tardar)..."
    New-Item -ItemType Directory -Path $dirLogs -Force | Out-Null
    # El destino de una redireccion no puede ser una expresion entre
    # parentesis; tiene que estar en una variable.
    $logBuild = Join-Path $dirLogs "build.log"
    & $mvn.Source "-q" "-DskipTests" "package" *> $logBuild
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "La compilacion fallo. Mira logs\build.log"
        return $false
    }
    Write-Host "    OK"
    return $true
}

# ---------------------------------------------------------------------------
# Entorno de un servicio
#
# Misma politica de filtrado de secretos que prepare_service_env de
# run-servicios.sh y que PROHIBIDAS de supervision\Supervisor.java: las tres
# listas tienen que coincidir.
# ---------------------------------------------------------------------------
function LeerEnv([string]$ruta) {
    $valores = @{}
    if (-not (Test-Path -LiteralPath $ruta)) { return $valores }
    foreach ($linea in Get-Content -LiteralPath $ruta) {
        $l = $linea.TrimStart([char]0xFEFF).Trim()
        if (-not $l -or $l.StartsWith("#")) { continue }
        $i = $l.IndexOf("=")
        if ($i -lt 1) { continue }
        $clave = $l.Substring(0, $i).Trim()
        $valor = $l.Substring($i + 1).Trim()
        if ($valor.Length -ge 2 -and
            (($valor.StartsWith('"') -and $valor.EndsWith('"')) -or
             ($valor.StartsWith("'") -and $valor.EndsWith("'")))) {
            $valor = $valor.Substring(1, $valor.Length - 2)
        }
        $valores[$clave] = $valor
    }
    return $valores
}

function EntornoDe([string]$n) {
    $entorno = @{}
    $conAuth = (-not $SinKeycloak) -and (Test-Path -LiteralPath $envKeycloak)

    foreach ($par in (LeerEnv (Join-Path $raiz "servicio-$n\.env")).GetEnumerator()) {
        $entorno[$par.Key] = $par.Value
    }

    if ($conAuth) {
        $compartidos = LeerEnv $envKeycloak
        foreach ($clave in @("KEYCLOAK_URL", "KEYCLOAK_ISSUER", "DONATRACK_WEB_URL")) {
            if ($compartidos.ContainsKey($clave)) { $entorno[$clave] = $compartidos[$clave] }
        }
        if (-not $entorno.ContainsKey("SEGURIDAD_HABILITADA")) { $entorno["SEGURIDAD_HABILITADA"] = "true" }
        $secreto = $null
        if     ($n -eq "web")        { $secreto = "KEYCLOAK_WEB_CLIENT_SECRET" }
        elseif ($n -eq "donaciones") { $secreto = "KEYCLOAK_DONACIONES_CLIENT_SECRET" }
        elseif ($n -eq "incentivos") { $secreto = "KEYCLOAK_INCENTIVOS_CLIENT_SECRET" }
        if ($secreto -and $compartidos.ContainsKey($secreto)) {
            $entorno["KEYCLOAK_CLIENT_SECRET"] = $compartidos[$secreto]
        }
    } else {
        $entorno["SEGURIDAD_HABILITADA"] = "false"
        $entorno.Remove("KEYCLOAK_CLIENT_SECRET") | Out-Null
    }

    # No entregarle al proceso Java las credenciales que solo necesita Compose.
    foreach ($prohibida in @(
        "KEYCLOAK_ADMIN_USERNAME", "KEYCLOAK_ADMIN_PASSWORD", "KEYCLOAK_ADMIN_PASSWORD_PREVIOUS",
        "KEYCLOAK_DB_PASSWORD", "KEYCLOAK_DB_ROOT_PASSWORD",
        "KEYCLOAK_WEB_CLIENT_SECRET", "KEYCLOAK_DONACIONES_CLIENT_SECRET",
        "KEYCLOAK_INCENTIVOS_CLIENT_SECRET", "GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET")) {
        $entorno.Remove($prohibida) | Out-Null
    }
    # Mismo archivo JSON que consume Alloy y que utiliza el supervisor al reiniciar.
    $logsObservabilidad = Join-Path $raiz "observabilidad\.runtime\logs"
    New-Item -ItemType Directory -Path $logsObservabilidad -Force | Out-Null
    $entorno["DONATRACK_LOG_FILE"] = Join-Path $logsObservabilidad "servicio-$n.log"
    return $entorno
}

# ---------------------------------------------------------------------------
# Arranque
# ---------------------------------------------------------------------------
# Ojo con la salida: lo que una funcion de PowerShell no consume se convierte
# en su valor de retorno. Si la salida de 'docker compose' no se mandara al
# host con Out-Host, se mezclaria con el booleano y 'if (-not (Levantar $c))'
# daria exito siempre, porque un arreglo no vacio es verdadero.
function Levantar([string]$n) {
    switch (Donde $n) {
        "compose-app" {
            if ($n -eq "n8n") {
                # n8n entra por el include del compose de la aplicacion y
                # necesita que exista el archivo de credenciales, aunque vacio.
                New-Item -ItemType File -Path (Join-Path $raiz "servicio-incentivos\credentials.env") -Force | Out-Null
            }
            Write-Host "==> Levantando $n..."
            InvokeCompose "compose-app" @("up", "-d", "--wait", "--wait-timeout", "180", $n) | Out-Host
            return ($LASTEXITCODE -eq 0)
        }
        "compose-auth" {
            if (-not (Test-Path -LiteralPath $envKeycloak)) {
                Write-Warning "Falta keycloak\.env; no se levanta $n."
                return $false
            }
            Write-Host "==> Levantando $n y aplicando el realm..."
            InvokeCompose "compose-auth" @("up", "-d", "--wait", "--wait-timeout", "240", $n) | Out-Host
            if ($LASTEXITCODE -ne 0) { return $false }
            InvokeCompose "compose-auth" @("run", "--rm", "--no-deps", "keycloak-config") | Out-Host
            return ($LASTEXITCODE -eq 0)
        }
        "compose-obs" {
            # Genera .runtime/metrics-token y .runtime/grafana-password si
            # faltan. Es idempotente: conserva los secretos que ya existen.
            & (Join-Path $raiz "observabilidad\preparar.ps1") | Out-Host
            Write-Host "==> Levantando $n..."
            InvokeCompose "compose-obs" @("up", "-d", "--wait", "--wait-timeout", "180", $n) | Out-Host
            return ($LASTEXITCODE -eq 0)
        }
        "java"       { return (LevantarServicio $n) }
        "java-super" { return (LevantarSupervisor) }
    }
    return $false
}

function LevantarServicio([string]$n) {
    $nombre = "servicio-$n"

    # Quitar la marca es parte de levantarlo: es la contraparte exacta de down.
    Remove-Item -LiteralPath (MarcaDetenido $n) -ErrorAction SilentlyContinue

    $existente = PidDe $n
    if ($existente) {
        Write-Host "==> $nombre ya esta corriendo (PID $existente) $(DireccionDe $n)"
        return $true
    }

    # Con el supervisor vivo, el dueno del proceso es el supervisor: arrancarlo
    # desde aca dejaria dos duenos sobre el mismo proceso.
    if (SupervisorVivo) {
        Write-Host "==> $nombre lo arranca el supervisor (ya se le quito la marca)."
        return (EsperarQueAtienda $n 180)
    }

    $jar = JarDe $n
    if (-not $jar) {
        if ($SinBuild) { Write-Warning "No hay jar de $nombre y se pidio -SinBuild."; return $false }
        if (-not (Compilar)) { return $false }
        $jar = JarDe $n
        if (-not $jar) { Write-Warning "Sigue sin haber jar de $nombre."; return $false }
    }

    Write-Host "==> Levantando $nombre en $(DireccionDe $n)..."
    New-Item -ItemType Directory -Path $dirPids -Force | Out-Null
    New-Item -ItemType Directory -Path $dirLogs -Force | Out-Null

    $entorno = EntornoDe $n
    $previos = @{}
    foreach ($par in $entorno.GetEnumerator()) {
        $previos[$par.Key] = [Environment]::GetEnvironmentVariable($par.Key)
        [Environment]::SetEnvironmentVariable($par.Key, $par.Value)
    }
    try {
        $log = Join-Path $dirLogs "$nombre.log"
        $proceso = Start-Process -FilePath "java" `
            -ArgumentList @("-jar", $jar, "--server.port=$(Puerto $n)") `
            -WorkingDirectory $raiz -PassThru -NoNewWindow `
            -RedirectStandardOutput $log -RedirectStandardError "$log.err"
        Set-Content -LiteralPath (Join-Path $dirPids "$nombre.pid") -Value $proceso.Id -NoNewline
    } finally {
        # El entorno de esta terminal vuelve como estaba: los secretos no quedan
        # dando vueltas en la sesion de quien corrio el script.
        foreach ($par in $previos.GetEnumerator()) {
            [Environment]::SetEnvironmentVariable($par.Key, $par.Value)
        }
    }
    return (EsperarQueAtienda $n 180)
}

function EsperarQueAtienda([string]$n, [int]$limite) {
    $nombre = "servicio-$n"
    Write-Host -NoNewline "    esperando"
    for ($i = 1; $i -le $limite; $i++) {
        Start-Sleep -Seconds 1
        if (Atiende $n) {
            Write-Host ""
            Write-Host "    $nombre arriba y atendiendo (PID $(PidDe $n))."
            return $true
        }
        if ($i % 5 -eq 0) { Write-Host -NoNewline "." }
    }
    Write-Host ""
    Write-Warning "$nombre no llego a atender en ${limite}s; mira logs\$nombre.log"
    return $false
}

function LevantarSupervisor {
    if (SupervisorVivo) {
        Write-Host "==> El supervisor ya esta corriendo."
        return $true
    }
    if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
        Write-Error "No hay java en el PATH."
        return $false
    }
    New-Item -ItemType Directory -Path $dirLogs -Force | Out-Null
    Write-Host "==> Levantando el supervisor en segundo plano..."
    $argumentos = @((Join-Path $raiz "supervision\Supervisor.java"))
    if ($SinKeycloak) { $argumentos += "--sin-keycloak" }
    $salida = Join-Path $dirLogs "supervisor-salida.log"
    Start-Process -FilePath "java" -ArgumentList $argumentos -WorkingDirectory $raiz `
        -WindowStyle Hidden -RedirectStandardOutput $salida -RedirectStandardError "$salida.err" | Out-Null
    for ($i = 1; $i -le 30; $i++) {
        if (SupervisorVivo) {
            Write-Host "    Supervisando. Bitacora: logs\supervisor.log"
            return $true
        }
        Start-Sleep -Seconds 1
    }
    Write-Warning "El supervisor no arranco. Mira logs\supervisor-salida.log"
    return $false
}

# ---------------------------------------------------------------------------
# Apagado
#
# Bajar es deliberado: lo que se baja con esto NO lo vuelve a levantar nadie,
# ni el supervisor ni la politica de reinicio de Docker. Para probar la
# recuperacion esta la accion 'probar'.
# ---------------------------------------------------------------------------
function Bajar([string]$n) {
    switch (Donde $n) {
        "java"       { BajarServicio $n }
        "java-super" { BajarSupervisor }
        default {
            Write-Host "==> Bajando $n..."
            InvokeCompose (Donde $n) @("stop", $n)
        }
    }
}

function BajarServicio([string]$n) {
    $nombre = "servicio-$n"

    # La marca va PRIMERO. Si fuera despues, el supervisor podria ver el proceso
    # muerto antes de la marca y volver a levantarlo.
    New-Item -ItemType Directory -Path $dirPids -Force | Out-Null
    New-Item -ItemType File -Path (MarcaDetenido $n) -Force | Out-Null

    $procesoId = PidDe $n
    if (-not $procesoId) {
        Write-Host "==> $nombre ya estaba abajo (queda marcado como detenido a proposito)."
        return
    }

    if (SupervisorVivo) {
        # Hasta 60s: el supervisor sondea cada 10s y despues le da al proceso
        # hasta 30s para cerrar ordenado antes de forzarlo.
        Write-Host "==> $nombre marcado como detenido; lo baja el supervisor en su proxima pasada."
        for ($i = 1; $i -le 60; $i++) {
            if (-not (PidDe $n)) { Write-Host "    $nombre detenido."; return }
            Start-Sleep -Seconds 1
        }
        Write-Warning "$nombre sigue arriba despues de 60s; mira logs\supervisor.log"
        return
    }

    Write-Host "==> Bajando $nombre (PID $procesoId)..."
    # /T incluye a la JVM si hubiera procesos hijos; /F cierra las consolas ocultas.
    & taskkill.exe /PID $procesoId /T /F *> $null
    for ($i = 1; $i -le 30; $i++) {
        if (-not (PidDe $n)) { break }
        Start-Sleep -Seconds 1
    }
    Remove-Item -LiteralPath (Join-Path $dirPids "$nombre.pid") -ErrorAction SilentlyContinue
    Write-Host "    $nombre detenido."
}

function BajarSupervisor {
    if (-not (SupervisorVivo)) {
        Write-Host "==> El supervisor no estaba corriendo."
        return
    }
    $procesoId = [int]((Get-Content -LiteralPath $pidSupervisor -Raw).Trim())
    Write-Host "==> Bajando el supervisor (PID $procesoId); al salir baja los servicios que gobierna..."
    # Sin /F: el supervisor atiende el cierre y para sus hijos antes de salir.
    & taskkill.exe /PID $procesoId /T *> $null
    for ($i = 1; $i -le 60; $i++) {
        if (-not (SupervisorVivo)) { Write-Host "    Supervisor detenido."; return }
        Start-Sleep -Seconds 1
    }
    Write-Warning "El supervisor sigue vivo despues de 60s; se fuerza."
    & taskkill.exe /PID $procesoId /T /F *> $null
}

# ---------------------------------------------------------------------------
# Acciones
# ---------------------------------------------------------------------------
function AccionUp([string[]]$pedidos) {
    $objetivos = @(Resolver $pedidos)
    if ($objetivos.Count -eq 0) { Write-Error "Nada que levantar."; return }

    # Dependencias: si alguien pide 'up donaciones' sin mysql arriba, el servicio
    # arranca y queda degradado. Se levantan solas y se dice que se hizo.
    $faltan = New-Object System.Collections.Generic.List[string]
    foreach ($c in $objetivos) {
        foreach ($d in (Deps $c)) {
            if ($objetivos -contains $d) { continue }
            if ((EstadoDe $d) -eq "arriba") { continue }
            if ($faltan -contains $d) { continue }
            $faltan.Add($d)
        }
    }
    if ($faltan.Count -gt 0) {
        Write-Host "==> Dependencias que faltan y se levantan primero: $($faltan -join ' ')"
        $objetivos = @(Resolver (@($faltan) + @($objetivos)))
    }

    # Un solo compilado para todos los servicios Java que haga falta.
    if (-not $SinBuild) {
        foreach ($c in $objetivos) {
            if ((Donde $c) -eq "java" -and -not (JarDe $c)) {
                if (-not (Compilar)) { Write-Host "==> Sigo con lo que si compilo." }
                break
            }
        }
    }

    $fallaron = New-Object System.Collections.Generic.List[string]
    foreach ($c in $objetivos) {
        if (-not (Levantar $c)) { $fallaron.Add($c) }
    }

    Write-Host ""
    AccionStatus $objetivos
    if ($fallaron.Count -gt 0) {
        Write-Host ""
        Write-Warning "No se pudieron levantar: $($fallaron -join ' ')"
    }
}

function AccionDown([string[]]$pedidos) {
    $objetivos = @(Resolver $pedidos)
    # Al reves que al levantar: primero el supervisor, despues core, al final
    # infra. Bajar una base con los servicios arriba los deja degradados.
    $invertido = @($objetivos)
    [array]::Reverse($invertido)
    foreach ($c in $invertido) { Bajar $c }
    Write-Host ""
    AccionStatus $objetivos
}

function AccionStatus([string[]]$pedidos) {
    $objetivos = @(Resolver $pedidos)
    $titulos = @{ infra = "Infraestructura"; obs = "Observabilidad"; core = "Servicios DonaTrack"; super = "Supervision" }
    foreach ($cat in @("infra", "obs", "core", "super")) {
        $delGrupo = @($objetivos | Where-Object { (Categoria $_) -eq $cat })
        if ($delGrupo.Count -eq 0) { continue }
        Write-Host "$($titulos[$cat]):"
        foreach ($c in $delGrupo) {
            $etiqueta = "[?]       "
            switch (EstadoDe $c) {
                "arriba"   { $etiqueta = "[ARRIBA]  " }
                "abajo"    { $etiqueta = "[abajo]   " }
                "detenido" { $etiqueta = "[DETENIDO]" }
                "enfermo"  { $etiqueta = "[ENFERMO] " }
            }
            Write-Host ("  {0} {1,-16} {2}" -f $etiqueta, $c, (DireccionDe $c))
        }
    }
    if ((SupervisorVivo) -and ($objetivos -contains "supervisor")) {
        Write-Host ""
        Write-Host "  Detalle de sondas y reinicios: java supervision\Supervisor.java estado"
    }
}

function Primero([string[]]$pedidos) {
    if ($pedidos -and $pedidos.Count -gt 0) { return $pedidos[0] }
    return $null
}

function AccionLogs([string[]]$pedidos) {
    $c = Primero $pedidos
    if (-not $c) { Write-Warning "Uso: .\donatrack.ps1 logs <componente>"; return }
    if (-not (Existe $c)) { Write-Warning "No conozco '$c'. Mira: .\donatrack.ps1 listar"; return }
    switch (Donde $c) {
        "java"       { Get-Content -LiteralPath (Join-Path $dirLogs "servicio-$c.log") -Wait -Tail 50 }
        "java-super" { Get-Content -LiteralPath (Join-Path $dirLogs "supervisor.log") -Wait -Tail 50 }
        default      { InvokeCompose (Donde $c) @("logs", "-f", $c) }
    }
}

# ---------------------------------------------------------------------------
# probar: inyeccion de fallas
#
# Lo contrario de 'down'. Mata el componente SIN marcarlo, que es justo lo que
# autoriza al supervisor a recuperarlo, y despues mide cuanto tardo.
# ---------------------------------------------------------------------------
function AccionProbar([string[]]$pedidos) {
    $c = Primero $pedidos
    if (-not $c) { Write-Warning "Uso: .\donatrack.ps1 probar <servicio-core>"; return }
    if (-not (Existe $c)) { Write-Warning "No conozco '$c'. Mira: .\donatrack.ps1 listar"; return }

    if (-not (SupervisorVivo)) {
        Write-Warning "El supervisor no esta corriendo: nadie va a recuperar nada."
        Write-Host "   Levantalo primero:  .\donatrack.ps1 up supervisor"
        return
    }

    $bitacora = Join-Path $dirLogs "supervisor.log"
    $lineasAntes = 0
    if (Test-Path -LiteralPath $bitacora) { $lineasAntes = (Get-Content -LiteralPath $bitacora).Count }

    switch (Donde $c) {
        "java" {
            if (DetenidoAProposito $c) {
                Write-Warning "$c esta marcado como detenido a proposito, asi que no se va a recuperar."
                Write-Host "   Levantalo primero:  .\donatrack.ps1 up $c"
                return
            }
            $procesoId = PidDe $c
            if (-not $procesoId) { Write-Warning "servicio-$c no esta corriendo; no hay nada que tirar."; return }
            Write-Host "==> Tirando servicio-$c (PID $procesoId) a la fuerza, sin marcarlo."
            Write-Host "    El supervisor deberia detectarlo y levantarlo solo."
            Stop-Process -Id $procesoId -Force
            EsperarRecuperacion $c $lineasAntes 180
        }
        default {
            # Tirar un contenedor de verdad es mas sutil de lo que parece:
            # 'docker kill' y 'docker stop' cuentan como parada manual y eso
            # DESACTIVA la politica de reinicio, asi que no la prueban, la
            # evitan. Lo unico que Docker lee como caida real es que el proceso
            # principal muera visto desde afuera del contenedor, y en Windows
            # ese proceso vive dentro de la maquina virtual de Docker Desktop.
            Write-Warning "En Windows no se puede simular la caida de un contenedor desde aca."
            Write-Host "   El proceso principal vive dentro de la VM de Docker Desktop, y"
            Write-Host "   'docker kill' no sirve: Docker lo toma como parada manual y"
            Write-Host "   desactiva justamente la politica de reinicio que se quiere probar."
            Write-Host ""
            Write-Host "   Lo que si se puede probar en Windows:"
            Write-Host "     .\donatrack.ps1 probar donaciones    recuperacion de un servicio"
            Write-Host "     .\donatrack.ps1 down $c              dependencia caida: los"
            Write-Host "                                          servicios quedan degradados"
            Write-Host "                                          y NO se reinician"
        }
    }
}

function EsperarRecuperacion([string]$c, [int]$lineasAntes, [int]$limite) {
    $inicio = Get-Date
    $bitacora = Join-Path $dirLogs "supervisor.log"
    Write-Host ""
    Write-Host -NoNewline "    esperando"
    for ($i = 0; $i -lt $limite; $i++) {
        Start-Sleep -Seconds 1
        if (Atiende $c) {
            $transcurrido = [int]((Get-Date) - $inicio).TotalSeconds
            Write-Host ""
            Write-Host ""
            Write-Host "    RECUPERADO en ${transcurrido}s (liveness responde)."
            if (Test-Path -LiteralPath $bitacora) {
                Write-Host ""
                Write-Host "    Lo que hizo el supervisor:"
                Get-Content -LiteralPath $bitacora | Select-Object -Skip $lineasAntes |
                    ForEach-Object { Write-Host "      $_" }
            }
            return
        }
        if ($i % 5 -eq 0) { Write-Host -NoNewline "." }
    }
    Write-Host ""
    Write-Host ""
    Write-Warning "NO se recupero en ${limite}s."
    if (Test-Path -LiteralPath $bitacora) {
        Write-Host "    Bitacora del supervisor:"
        Get-Content -LiteralPath $bitacora | Select-Object -Skip $lineasAntes |
            ForEach-Object { Write-Host "      $_" }
    }
}

function AccionListar {
    Write-Host "Objetivos que acepta .\donatrack.ps1:"
    Write-Host ""
    Write-Host ("  {0,-25} los {1} componentes" -f "todo", $catalogo.Count)
    foreach ($cat in @("infra", "obs", "core", "super")) {
        Write-Host ("  {0,-25} {1}" -f $cat, ((DeCategoria $cat) -join " "))
    }
    Write-Host ""
    Write-Host "  o cualquier componente por su nombre."
}

function Uso {
    # Imprime la cabecera del propio archivo, asi la ayuda y el comentario de
    # arriba no se pueden desincronizar. Corta en la primera linea que no sea
    # comentario, en vez de un rango fijo que se desfasa al editar.
    foreach ($linea in Get-Content -LiteralPath $PSCommandPath) {
        if ($linea -notmatch '^\s*#') { break }
        $linea -replace '^#\s?', ''
    }
}

# ---------------------------------------------------------------------------
# La ayuda va como accion ('ayuda', 'help') y no como -h: con CmdletBinding,
# PowerShell rechaza un parametro que no esta declarado antes de que corra
# nada de este archivo, asi que un -h nunca llegaria hasta aca.
#
# El try/catch no es decorativo: sin el, un objetivo mal escrito vuelca un
# volcado de excepcion de varias lineas Y ademas sale con codigo 0, asi que un
# tipeo pasaria por exito.
try {
    switch ($Accion) {
        "up"      { AccionUp $Objetivo }
        "down"    { AccionDown $Objetivo }
        "restart" { AccionDown $Objetivo; Write-Host ""; AccionUp $Objetivo }
        "status"  { AccionStatus $Objetivo }
        "logs"    { AccionLogs $Objetivo }
        "probar"  { AccionProbar $Objetivo }
        "listar"  { AccionListar }
        "ayuda"   { Uso }
        "help"    { Uso }
        default {
            Write-Host "Accion desconocida: $Accion" -ForegroundColor Yellow
            Write-Host ""
            Write-Host "Acciones: up, down, restart, status, logs, probar, listar, ayuda"
            exit 1
        }
    }
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Yellow
    exit 1
}
