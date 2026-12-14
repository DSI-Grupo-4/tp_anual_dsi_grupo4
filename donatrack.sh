#!/usr/bin/env bash
#
# Lanzador unico de DonaTrack: levanta, baja, revisa y prueba cualquier
# componente del sistema en el equipo propio.
#
# Todo lo que corre en un equipo de desarrollo esta aca, en cuatro categorias:
#
#   core     los cuatro servicios Java del sistema
#   obs      el stack de observabilidad
#   infra    bases, broker, correo e identidad
#   super    el supervisor, que vigila y recupera lo de core e infra
#
# Uso: ./donatrack.sh <accion> [objetivo ...] [opciones]
#
#   ./donatrack.sh up                    todo
#   ./donatrack.sh up core               los cuatro servicios
#   ./donatrack.sh up grafana mysql      componentes sueltos
#   ./donatrack.sh down donaciones       baja a proposito: NO lo recupera nadie
#   ./donatrack.sh probar donaciones     lo tira y mide si el supervisor lo levanta
#   ./donatrack.sh status                estado de los 18 componentes
#   ./donatrack.sh logs grafana          sigue el log
#   ./donatrack.sh listar                que objetivos acepta
#
# Opciones: --sin-keycloak  arranca core con la seguridad de las APIs apagada
#           --sin-build     no compila aunque falten jars
#           --con-sudo      permite usar sudo al probar la caida de un contenedor
set -uo pipefail

RAIZ="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
cd -- "$RAIZ"

DIR_PIDS="$RAIZ/.pids"
DIR_LOGS="$RAIZ/logs"
ENV_KEYCLOAK="$RAIZ/keycloak/.env"
COMPOSE_APP="$RAIZ/docker-compose.integration.yml"
COMPOSE_OBS="$RAIZ/observabilidad/docker-compose.yml"
COMPOSE_PROXY="$RAIZ/proxy/docker-compose.yml"
ENV_PROXY="$RAIZ/proxy/.env"
PID_SUPERVISOR="$DIR_PIDS/supervisor.pid"

# ---------------------------------------------------------------------------
# Catalogo de componentes
#
# Una sola fuente de verdad: de aca salen las categorias, la resolucion de
# nombres, el orden de arranque y el de apagado. Agregar un componente es
# agregar una linea.
#
# Formato: nombre | categoria | donde vive | puerto | dependencias | enlace
#   core:  el puerto es el del servicio; las dependencias son de infra
#   obs:   componentes del proyecto Compose de observabilidad
#   infra: componentes del proyecto Compose de la aplicacion
#   El proxy inverso vive en su propio Compose y solo participa si existe
#   proxy/.env: sin dominio que servir no hay nada que publicar, asi que en
#   una maquina de desarrollo se omite en vez de fallar.
#   enlace: que abrir en el navegador. Vacio = http://localhost:<puerto>;
#           una ruta (/algo) la cuelga de ese puerto; una URL entera se usa tal
#           cual (sirve cuando la consola web no esta en el puerto del servicio);
#           un guion = no se atiende por navegador y se muestra la direccion.
# ---------------------------------------------------------------------------
CATALOGO=(
  "mysql|infra|compose-app|3306||-"
  "rabbitmq|infra|compose-app|5672||http://localhost:15672"
  "mailpit|infra|compose-app|8025||"
  "adminer|infra|compose-app|8090||"
  "n8n|infra|compose-app|5678||"
  "keycloak|infra|compose-auth|8180|mysql|"
  "proxy|infra|compose-proxy|443||-"
  "prometheus|obs|compose-obs|9090||"
  "alertmanager|obs|compose-obs|9093||"
  "blackbox|obs|compose-obs|9115||"
  "loki|obs|compose-obs|3100||-"
  "tempo|obs|compose-obs|3200||-"
  "alloy|obs|compose-obs||loki|-"
  "grafana|obs|compose-obs|3000|prometheus loki tempo|"
  "donaciones|core|java|8080|mysql rabbitmq|/swagger-ui.html"
  "incentivos|core|java|8081|mysql rabbitmq|/swagger-ui.html"
  "notificaciones|core|java|8082|mysql rabbitmq mailpit|/swagger-ui/index.html"
  "web|core|java|8085||"
  "supervisor|super|java-super|||-"
)

# El orden de arranque: infra, observabilidad, core, supervisor y, al final, el
# proxy, para que al abrirse al publico ya tenga todo detras. Dentro de core,
# web al final porque consume las APIs de los otros cuatro.
ORDEN_UP=(mysql rabbitmq mailpit adminer n8n keycloak
          prometheus alertmanager blackbox loki tempo alloy grafana
          donaciones incentivos notificaciones web
          supervisor proxy)

sin_keycloak=0
sin_build=0
con_sudo=0

# ---------------------------------------------------------------------------
# Utilidades del catalogo
# ---------------------------------------------------------------------------
campo() { # campo <nombre> <1=categoria 2=donde 3=puerto 4=deps 5=enlace>
  local nombre="$1" n="$2" fila
  for fila in "${CATALOGO[@]}"; do
    if [[ "${fila%%|*}" == "$nombre" ]]; then
      IFS='|' read -r _ cat donde puerto deps crudo <<< "$fila"
      case "$n" in
        1) echo "$cat" ;; 2) echo "$donde" ;; 3) echo "$puerto" ;; 4) echo "$deps" ;;
        5) echo "$crudo" ;;
      esac
      return 0
    fi
  done
  return 1
}

existe()    { campo "$1" 1 >/dev/null 2>&1; }
categoria() { campo "$1" 1; }
donde()     { campo "$1" 2; }
puerto()    { campo "$1" 3; }
deps()      { campo "$1" 4; }

# Direccion para abrir en el navegador, ya lista para copiar o clickear. Vacio
# si el componente no se atiende por HTTP: ahi no sirve un enlace y se muestra
# la direccion de conexion (ver direccion_de).
enlace() {
  local c="$1" crudo p
  crudo="$(campo "$c" 5)" || return 1
  p="$(puerto "$c")"
  case "$crudo" in
    -)      echo "" ;;
    http*)  echo "$crudo" ;;
    /*)     [[ -n "$p" ]] && echo "http://localhost:$p$crudo" ;;
    "")     [[ -n "$p" ]] && echo "http://localhost:$p" ;;
  esac
  return 0
}

# Que mostrar al lado del nombre: el enlace si se puede abrir, y si no la
# direccion de conexion (mysql) o nada (alloy, supervisor).
direccion_de() {
  local c="$1" u p
  u="$(enlace "$c")"
  if [[ -n "$u" ]]; then echo "$u"; return 0; fi
  p="$(puerto "$c")"
  [[ -n "$p" ]] && echo "localhost:$p"
  return 0
}

de_categoria() {
  local cat="$1" fila
  for fila in "${CATALOGO[@]}"; do
    IFS='|' read -r nombre c _ _ _ <<< "$fila"
    [[ "$c" == "$cat" ]] && echo "$nombre"
  done
}

# Traduce los objetivos de la linea de comandos a una lista de componentes,
# en el orden de arranque del catalogo y sin repetidos.
# mapfile con sustitucion de proceso NO propaga el codigo de salida del comando
# de adentro: 'mapfile < <(resolver ...) || return 1' siempre da exito, asi que
# un objetivo mal escrito pasaria por bueno. Por eso la salida se captura aparte.
resolver_en() {
  local -n __destino="$1"; shift
  local __salida
  __salida="$(resolver "$@")" || return 1
  __destino=()
  [[ -n "$__salida" ]] && mapfile -t __destino <<< "$__salida"
  return 0
}

resolver() {
  local pedidos=("$@") elegidos=() o
  if [[ ${#pedidos[@]} -eq 0 || " ${pedidos[*]} " == *" todo "* ]]; then
    elegidos=("${ORDEN_UP[@]}")
  else
    for o in "${pedidos[@]}"; do
      [[ -z "$o" ]] && continue
      case "$o" in
        core|obs|infra|super) while read -r c; do elegidos+=("$c"); done < <(de_categoria "$o") ;;
        *)
          if existe "$o"; then
            elegidos+=("$o")
          else
            echo "No conozco el componente '$o'. Mira: $0 listar" >&2
            return 1
          fi
          ;;
      esac
    done
  fi
  # Reordena segun ORDEN_UP y quita duplicados.
  local c salida=()
  for c in "${ORDEN_UP[@]}"; do
    [[ " ${elegidos[*]} " == *" $c "* ]] && salida+=("$c")
  done
  printf '%s\n' "${salida[@]}"
}

# ---------------------------------------------------------------------------
# Compose
# ---------------------------------------------------------------------------
compose_app() {
  local args=(-f "$COMPOSE_APP")
  [[ -f "$ENV_KEYCLOAK" ]] && args+=(--env-file "$ENV_KEYCLOAK")
  docker compose "${args[@]}" "$@"
}

compose_auth() {
  local args=(-f "$COMPOSE_APP")
  [[ -f "$ENV_KEYCLOAK" ]] && args+=(--env-file "$ENV_KEYCLOAK")
  docker compose "${args[@]}" --profile auth "$@"
}

compose_obs() { docker compose -f "$COMPOSE_OBS" "$@"; }

compose_proxy() { docker compose -f "$COMPOSE_PROXY" "$@"; }

compose_de() {
  case "$(donde "$1")" in
    compose-app)  echo compose_app ;;
    compose-auth) echo compose_auth ;;
    compose-obs)  echo compose_obs ;;
    compose-proxy) echo compose_proxy ;;
  esac
}

hay_docker() { command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; }

# ---------------------------------------------------------------------------
# Estado de un componente
# ---------------------------------------------------------------------------
supervisor_vivo() {
  [[ -f "$PID_SUPERVISOR" ]] || return 1
  local pid; pid="$(tr -dc '0-9' < "$PID_SUPERVISOR" 2>/dev/null)"
  [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null
}

marca_detenido() { echo "$DIR_PIDS/$1.detenido"; }
detenido_a_proposito() { [[ -f "$(marca_detenido "$1")" ]]; }

pid_de() {
  local f="$DIR_PIDS/servicio-$1.pid"
  [[ -f "$f" ]] || return 1
  local pid; pid="$(tr -dc '0-9' < "$f" 2>/dev/null)"
  [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null && echo "$pid"
}

# Devuelve: arriba | abajo | detenido | enfermo | ausente
estado_de() {
  local c="$1"
  case "$(donde "$c")" in
    java)
      detenido_a_proposito "servicio-$c" && { echo detenido; return; }
      pid_de "$c" >/dev/null && echo arriba || echo abajo
      ;;
    java-super)
      supervisor_vivo && echo arriba || echo abajo
      ;;
    compose-*)
      hay_docker || { echo ausente; return; }
      local nombre="donatrack-$c" estado salud
      [[ "$c" == n8n ]] && nombre="$(docker ps -a --filter "name=n8n" --format '{{.Names}}' | head -n1)"
      [[ -z "$nombre" ]] && { echo ausente; return; }
      estado="$(docker inspect -f '{{.State.Status}}' "$nombre" 2>/dev/null)" || { echo ausente; return; }
      [[ "$estado" != running ]] && { echo abajo; return; }
      salud="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}}' "$nombre" 2>/dev/null)"
      [[ "$salud" == unhealthy ]] && { echo enfermo; return; }
      echo arriba
      ;;
  esac
}

# Un servicio de core esta recuperado cuando ATIENDE, no cuando tiene proceso:
# Spring Boot tarda decenas de segundos en escuchar. Medir el pidfile daria por
# buena una recuperacion que todavia no sirve para nada.
atiende() {
  local c="$1"
  [[ "$(estado_de "$c")" == arriba ]] || return 1
  [[ "$(donde "$c")" == java ]] || return 0
  curl -sf -o /dev/null --max-time 3 \
    "http://localhost:$(puerto "$c")/actuator/health/liveness"
}

# ---------------------------------------------------------------------------
# Compilado
# ---------------------------------------------------------------------------
jar_de() {
  find "$RAIZ/servicio-$1/target" -maxdepth 1 -name "*.jar" \
    ! -name "*-sources.jar" ! -name "*.original" 2>/dev/null | head -n1
}

compilar() {
  echo "==> Compilando los modulos (puede tardar)..."
  mkdir -p "$DIR_LOGS"
  if mvn -q -DskipTests package > "$DIR_LOGS/build.log" 2>&1; then
    echo "    OK"
    return 0
  fi
  echo "    FALLO. Mira $DIR_LOGS/build.log" >&2
  return 1
}

# ---------------------------------------------------------------------------
# Arranque
# ---------------------------------------------------------------------------
levantar() {
  local c="$1"
  case "$(donde "$c")" in
    compose-app)
      if [[ "$c" == n8n ]]; then
        # n8n entra por el include del compose de la aplicacion y necesita que
        # exista el archivo de credenciales, aunque este vacio.
        touch "$RAIZ/servicio-incentivos/credentials.env"
      fi
      echo "==> Levantando $c..."
      compose_app up -d --wait --wait-timeout 180 "$c"
      ;;
    compose-auth)
      [[ -f "$ENV_KEYCLOAK" ]] || { echo "!! Falta keycloak/.env; no se levanta $c." >&2; return 1; }
      echo "==> Levantando $c y aplicando el realm..."
      compose_auth up -d --wait --wait-timeout 240 "$c" || return 1
      compose_auth run --rm --no-deps keycloak-config
      ;;
    compose-obs)
      bash "$RAIZ/observabilidad/preparar.sh" >/dev/null || return 1
      echo "==> Levantando $c..."
      compose_obs up -d --wait --wait-timeout 180 "$c"
      ;;
    compose-proxy)
      [[ -f "$ENV_PROXY" ]] || { echo "    Sin proxy/.env: no hay dominio que publicar, omito el proxy."; return 0; }
      echo "==> Levantando $c..."
      compose_proxy up -d "$c"
      ;;
    java)      levantar_servicio "$c" ;;
    java-super) levantar_supervisor ;;
  esac
}

levantar_servicio() {
  local c="$1" nombre="servicio-$1"

  # Quitar la marca es parte de levantarlo: es la contraparte exacta de down.
  rm -f "$(marca_detenido "$nombre")"

  if pid_de "$c" >/dev/null; then
    echo "==> $nombre ya esta corriendo (PID $(pid_de "$c")) $(direccion_de "$c")"
    return 0
  fi

  # Con el supervisor vivo, el dueno del proceso es el supervisor: arrancarlo
  # desde aca dejaria dos duenos sobre el mismo proceso.
  if supervisor_vivo; then
    echo "==> $nombre lo arranca el supervisor (ya se le quito la marca)."
    printf "    esperando"
    local i
    for i in $(seq 1 180); do
      sleep 1
      if atiende "$c"; then
        echo
        echo "    $nombre arriba y atendiendo (PID $(pid_de "$c"))."
        return 0
      fi
      (( i % 5 == 0 )) && printf "."
    done
    echo
    echo "    No llego a atender en 180s; mira logs/$nombre.log" >&2
    return 1
  fi

  local jar; jar="$(jar_de "$c")"
  if [[ -z "$jar" ]]; then
    if [[ "$sin_build" -eq 1 ]]; then
      echo "!! No hay jar de $nombre y se pidio --sin-build." >&2
      return 1
    fi
    compilar || return 1
    jar="$(jar_de "$c")"
    [[ -n "$jar" ]] || { echo "!! Sigue sin haber jar de $nombre." >&2; return 1; }
  fi

  echo "==> Levantando $nombre en $(direccion_de "$c")..."
  mkdir -p "$DIR_PIDS" "$DIR_LOGS"
  (
    entorno_de "$c"
    exec java -jar "$jar" --server.port="$(puerto "$c")" \
      >> "$DIR_LOGS/$nombre.log" 2>&1
  ) &
  # El exec reemplaza la subshell por la JVM conservando el PID, asi que el
  # pidfile apunta al proceso Java real.
  echo $! > "$DIR_PIDS/$nombre.pid"

  printf "    esperando"
  local i
  for i in $(seq 1 180); do
    sleep 1
    if atiende "$c"; then
      echo
      echo "    $nombre arriba y atendiendo (PID $(pid_de "$c"))."
      return 0
    fi
    pid_de "$c" >/dev/null || { echo; echo "    $nombre murio al arrancar; mira logs/$nombre.log" >&2; return 1; }
    (( i % 5 == 0 )) && printf "."
  done
  echo
  echo "    No llego a atender en 180s; mira logs/$nombre.log" >&2
  return 1
}

# Arma el entorno del servicio y filtra los secretos que no debe recibir.
# Misma politica que prepare_service_env de run-servicios.sh y que PROHIBIDAS
# de supervision/Supervisor.java: las tres listas tienen que coincidir.
entorno_de() {
  local c="$1" con_auth=0
  [[ "$sin_keycloak" -eq 0 && -f "$ENV_KEYCLOAK" ]] && con_auth=1

  cargar_env "$RAIZ/servicio-$c/.env"
  if [[ "$con_auth" -eq 1 ]]; then
    cargar_env "$ENV_KEYCLOAK"
    [[ -z "${SEGURIDAD_HABILITADA:-}" ]] && export SEGURIDAD_HABILITADA=true
    case "$c" in
      web)        [[ -n "${KEYCLOAK_WEB_CLIENT_SECRET:-}" ]] && export KEYCLOAK_CLIENT_SECRET="$KEYCLOAK_WEB_CLIENT_SECRET" ;;
      donaciones) [[ -n "${KEYCLOAK_DONACIONES_CLIENT_SECRET:-}" ]] && export KEYCLOAK_CLIENT_SECRET="$KEYCLOAK_DONACIONES_CLIENT_SECRET" ;;
      incentivos) [[ -n "${KEYCLOAK_INCENTIVOS_CLIENT_SECRET:-}" ]] && export KEYCLOAK_CLIENT_SECRET="$KEYCLOAK_INCENTIVOS_CLIENT_SECRET" ;;
      *)          unset KEYCLOAK_CLIENT_SECRET ;;
    esac
    unset KEYCLOAK_ADMIN_USERNAME KEYCLOAK_ADMIN_PASSWORD KEYCLOAK_ADMIN_PASSWORD_PREVIOUS
    unset KEYCLOAK_DB_PASSWORD KEYCLOAK_DB_ROOT_PASSWORD
    unset KEYCLOAK_WEB_CLIENT_SECRET KEYCLOAK_DONACIONES_CLIENT_SECRET KEYCLOAK_INCENTIVOS_CLIENT_SECRET
    unset GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET
  else
    export SEGURIDAD_HABILITADA=false
    unset KEYCLOAK_CLIENT_SECRET
  fi
  # Mismo archivo JSON que consume Alloy y que utiliza el supervisor al reiniciar.
  mkdir -p "$RAIZ/observabilidad/.runtime/logs"
  export DONATRACK_LOG_FILE="$RAIZ/observabilidad/.runtime/logs/servicio-$c.log"
}

# Lee CLAVE=VALOR sin evaluar el archivo como codigo de shell.
cargar_env() {
  local archivo="$1" linea clave valor
  [[ -f "$archivo" ]] || return 0
  while IFS= read -r linea || [[ -n "$linea" ]]; do
    linea="${linea#$'\xef\xbb\xbf'}"; linea="${linea%$'\r'}"
    [[ "$linea" =~ ^[[:space:]]*# || -z "${linea//[[:space:]]/}" ]] && continue
    [[ "$linea" =~ ^[[:space:]]*([A-Za-z_][A-Za-z0-9_]*)[[:space:]]*=(.*)$ ]] || continue
    clave="${BASH_REMATCH[1]}"; valor="${BASH_REMATCH[2]}"
    valor="${valor#"${valor%%[![:space:]]*}"}"; valor="${valor%"${valor##*[![:space:]]}"}"
    if [[ ${#valor} -ge 2 ]] && { [[ "${valor:0:1}" == '"' && "${valor: -1}" == '"' ]] \
       || [[ "${valor:0:1}" == "'" && "${valor: -1}" == "'" ]]; }; then
      valor="${valor:1:${#valor}-2}"
    fi
    export "$clave=$valor"
  done < "$archivo"
}

levantar_supervisor() {
  if supervisor_vivo; then
    echo "==> El supervisor ya esta corriendo (PID $(tr -dc '0-9' < "$PID_SUPERVISOR"))."
    return 0
  fi
  command -v java >/dev/null 2>&1 || { echo "!! No hay java en el PATH." >&2; return 1; }
  mkdir -p "$DIR_LOGS"
  echo "==> Levantando el supervisor en segundo plano..."
  local flags=()
  [[ "$sin_keycloak" -eq 1 ]] && flags+=(--sin-keycloak)
  nohup java "$RAIZ/supervision/Supervisor.java" "${flags[@]}" \
    >> "$DIR_LOGS/supervisor-salida.log" 2>&1 &
  disown
  # El supervisor escribe su propio pidfile al arrancar.
  local i
  for i in $(seq 1 30); do
    supervisor_vivo && { echo "    Supervisando. Bitacora: logs/supervisor.log"; return 0; }
    sleep 1
  done
  echo "!! El supervisor no arranco. Mira $DIR_LOGS/supervisor-salida.log" >&2
  return 1
}

# ---------------------------------------------------------------------------
# Apagado
#
# Bajar es deliberado: lo que se baja con esto NO lo vuelve a levantar nadie,
# ni el supervisor ni la politica de reinicio de Docker. Para probar la
# recuperacion esta la accion 'probar'.
# ---------------------------------------------------------------------------
bajar() {
  local c="$1"
  case "$(donde "$c")" in
    compose-app)  echo "==> Bajando $c..."; compose_app stop "$c" ;;
    compose-auth) echo "==> Bajando $c..."; compose_auth stop "$c" ;;
    compose-obs)  echo "==> Bajando $c..."; compose_obs stop "$c" ;;
    compose-proxy) echo "==> Bajando $c..."; compose_proxy stop "$c" ;;
    java)         bajar_servicio "$c" ;;
    java-super)   bajar_supervisor ;;
  esac
}

bajar_servicio() {
  local c="$1" nombre="servicio-$1" pid

  # La marca va PRIMERO. Si fuera despues, el supervisor podria ver el proceso
  # muerto antes de la marca y volver a levantarlo.
  mkdir -p "$DIR_PIDS"
  : > "$(marca_detenido "$nombre")"

  if ! pid="$(pid_de "$c")"; then
    echo "==> $nombre ya estaba abajo (queda marcado como detenido a proposito)."
    return 0
  fi

  if supervisor_vivo; then
    # Hasta 60s: el supervisor sondea cada 10s y despues le da al proceso
    # hasta 30s para cerrar ordenado antes de forzarlo.
    echo "==> $nombre marcado como detenido; lo baja el supervisor en su proxima pasada."
    local i
    for i in $(seq 1 60); do
      pid_de "$c" >/dev/null || { echo "    $nombre detenido." ; return 0; }
      sleep 1
    done
    echo "    Sigue arriba despues de 60s; mira logs/supervisor.log" >&2
    return 1
  fi

  echo "==> Bajando $nombre (PID $pid)..."
  kill "$pid" 2>/dev/null
  local i
  for i in $(seq 1 30); do
    kill -0 "$pid" 2>/dev/null || break
    sleep 1
  done
  if kill -0 "$pid" 2>/dev/null; then
    echo "    No respondio a SIGTERM; se fuerza."
    kill -9 "$pid" 2>/dev/null
  fi
  rm -f "$DIR_PIDS/$nombre.pid"
  echo "    $nombre detenido."
}

bajar_supervisor() {
  if ! supervisor_vivo; then
    echo "==> El supervisor no estaba corriendo."
    return 0
  fi
  local pid; pid="$(tr -dc '0-9' < "$PID_SUPERVISOR")"
  echo "==> Bajando el supervisor (PID $pid); al salir baja los servicios que gobierna..."
  kill "$pid" 2>/dev/null
  local i
  for i in $(seq 1 60); do
    supervisor_vivo || { echo "    Supervisor detenido."; return 0; }
    sleep 1
  done
  echo "    Sigue vivo despues de 60s." >&2
  return 1
}

# ---------------------------------------------------------------------------
# Acciones
# ---------------------------------------------------------------------------
accion_up() {
  local objetivos; resolver_en objetivos "$@" || return 1
  [[ ${#objetivos[@]} -eq 0 ]] && { echo "Nada que levantar." >&2; return 1; }

  # Dependencias: si alguien pide 'up donaciones' sin mysql arriba, el servicio
  # arranca y queda degradado. Se levantan solas y se dice que se hizo.
  local c d faltan=()
  for c in "${objetivos[@]}"; do
    for d in $(deps "$c"); do
      [[ " ${objetivos[*]} " == *" $d "* ]] && continue
      [[ "$(estado_de "$d")" == arriba ]] && continue
      [[ " ${faltan[*]+${faltan[*]}} " == *" $d "* ]] && continue
      faltan+=("$d")
    done
  done
  if [[ ${#faltan[@]} -gt 0 ]]; then
    echo "==> Dependencias que faltan y se levantan primero: ${faltan[*]}"
    local extra; resolver_en extra "${faltan[@]}" "${objetivos[@]}" || return 1
    objetivos=("${extra[@]}")
  fi

  # Un solo compilado para todos los servicios Java que haga falta, en vez de
  # uno por servicio.
  if [[ "$sin_build" -eq 0 ]]; then
    for c in "${objetivos[@]}"; do
      if [[ "$(donde "$c")" == java && -z "$(jar_de "$c")" ]]; then
        compilar || echo "==> Sigo con lo que si compilo."
        break
      fi
    done
  fi

  local fallaron=()
  for c in "${objetivos[@]}"; do
    levantar "$c" || fallaron+=("$c")
  done

  echo
  accion_status "${objetivos[@]}"
  if [[ ${#fallaron[@]} -gt 0 ]]; then
    echo
    echo "!! No se pudieron levantar: ${fallaron[*]}" >&2
    return 1
  fi
}

accion_down() {
  local objetivos; resolver_en objetivos "$@" || return 1
  # Al reves que al levantar: primero el supervisor, despues core, al final
  # infra. Bajar una base con los servicios arriba los deja degradados.
  local invertido=() i
  for (( i=${#objetivos[@]}-1; i>=0; i-- )); do invertido+=("${objetivos[i]}"); done
  for c in "${invertido[@]}"; do bajar "$c"; done
  echo
  accion_status "${objetivos[@]}"
}

accion_status() {
  local objetivos; resolver_en objetivos "$@" || return 1
  local cat_actual="" c est etiqueta
  for cat_actual in infra obs core super; do
    local primeros=1
    for c in "${objetivos[@]}"; do
      [[ "$(categoria "$c")" == "$cat_actual" ]] || continue
      if [[ "$primeros" -eq 1 ]]; then
        echo "$(titulo "$cat_actual"):"
        primeros=0
      fi
      est="$(estado_de "$c")"
      case "$est" in
        arriba)   etiqueta="[ARRIBA]  " ;;
        abajo)    etiqueta="[abajo]   " ;;
        detenido) etiqueta="[DETENIDO]" ;;
        enfermo)  etiqueta="[ENFERMO] " ;;
        ausente)  etiqueta="[?]       " ;;
      esac
      printf "  %s %-16s %s\n" "$etiqueta" "$c" "$(direccion_de "$c")"
    done
  done
  if supervisor_vivo && [[ " ${objetivos[*]} " == *" supervisor "* ]]; then
    echo
    echo "  Detalle de sondas y reinicios: java supervision/Supervisor.java estado"
  fi
}

titulo() {
  case "$1" in
    infra) echo "Infraestructura" ;;
    obs)   echo "Observabilidad" ;;
    core)  echo "Servicios DonaTrack" ;;
    super) echo "Supervision" ;;
  esac
}

accion_logs() {
  local c="${1:-}"
  [[ -n "$c" ]] || { echo "Uso: $0 logs <componente>" >&2; return 1; }
  existe "$c" || { echo "No conozco '$c'. Mira: $0 listar" >&2; return 1; }
  case "$(donde "$c")" in
    compose-app)  compose_app logs -f "$c" ;;
    compose-auth) compose_auth logs -f "$c" ;;
    compose-obs)  compose_obs logs -f "$c" ;;
    compose-proxy) compose_proxy logs -f "$c" ;;
    java)         tail -f "$DIR_LOGS/servicio-$c.log" ;;
    java-super)   tail -f "$DIR_LOGS/supervisor.log" ;;
  esac
}

# ---------------------------------------------------------------------------
# probar: inyeccion de fallas
#
# Lo contrario de 'down'. Mata el componente SIN marcarlo, que es justo lo que
# autoriza al supervisor a recuperarlo, y despues mide cuanto tardo. Es la
# prueba de que la recuperacion automatica funciona.
# ---------------------------------------------------------------------------
accion_probar() {
  local c="${1:-}"
  [[ -n "$c" ]] || { echo "Uso: $0 probar <servicio-core|mysql|rabbitmq|keycloak>" >&2; return 1; }
  existe "$c" || { echo "No conozco '$c'. Mira: $0 listar" >&2; return 1; }

  supervisor_vivo || {
    echo "!! El supervisor no esta corriendo: nadie va a recuperar nada." >&2
    echo "   Levantalo primero:  $0 up supervisor" >&2
    return 1
  }
  detenido_a_proposito "servicio-$c" && {
    echo "!! $c esta marcado como detenido a proposito, asi que no se va a recuperar." >&2
    echo "   Levantalo primero:  $0 up $c" >&2
    return 1
  }

  local bitacora="$DIR_LOGS/supervisor.log"
  local lineas_antes=0
  [[ -f "$bitacora" ]] && lineas_antes="$(wc -l < "$bitacora")"

  case "$(donde "$c")" in
    java)
      local pid; pid="$(pid_de "$c")" || {
        echo "!! servicio-$c no esta corriendo; no hay nada que tirar." >&2; return 1; }
      echo "==> Tirando servicio-$c (PID $pid) con SIGKILL, sin marcarlo."
      echo "    El supervisor deberia detectarlo y levantarlo solo."
      kill -9 "$pid"
      esperar_recuperacion "$c" "$lineas_antes" 180
      ;;
    compose-app|compose-auth)
      probar_contenedor "$c" "$lineas_antes" || return 1
      ;;
    *)
      echo "!! 'probar' aplica a los servicios de core y a los contenedores con healthcheck." >&2
      return 1
      ;;
  esac
}

# Tirar un contenedor de verdad es mas sutil de lo que parece. Los dos caminos
# obvios NO prueban nada:
#
#   docker kill / docker stop  cuentan como parada manual, y eso DESACTIVA la
#                              politica de reinicio: unless-stopped y always no
#                              vuelven a levantar lo que alguien paro a mano.
#                              O sea que no prueban la politica, la evitan.
#   kill -9 1 adentro          el kernel protege al PID 1 de su propio namespace
#                              de las senales que no tiene manejadas, SIGKILL
#                              incluida. No pasa nada.
#
# Lo unico que Docker lee como caida real es que el proceso principal muera
# visto desde el host. Ese proceso no es del usuario, asi que hace falta root:
# no se asume, se pide.
probar_contenedor() {
  local c="$1" lineas_antes="$2" nombre="donatrack-$1"
  local pid; pid="$(docker inspect -f '{{.State.Pid}}' "$nombre" 2>/dev/null)"
  [[ -n "$pid" && "$pid" != 0 ]] || { echo "!! $nombre no esta corriendo." >&2; return 1; }

  local matar=()
  if kill -0 "$pid" 2>/dev/null; then
    matar=(kill -9 "$pid")
  elif [[ "$con_sudo" -eq 1 ]]; then
    matar=(sudo kill -9 "$pid")
  else
    echo "!! El proceso principal de $nombre (PID $pid en el host) es de otro usuario." >&2
    echo "   Para simular una caida de verdad hace falta root. Dos opciones:" >&2
    echo >&2
    echo "     $0 probar $c --con-sudo" >&2
    echo "     sudo kill -9 $pid" >&2
    echo >&2
    echo "   Con 'docker kill' no alcanza: Docker lo toma como parada manual y" >&2
    echo "   justamente desactiva la politica de reinicio que se quiere probar." >&2
    return 1
  fi

  echo "==> Matando el proceso principal de $nombre (PID $pid en el host)."
  echo "    Lo deberia recuperar la politica de reinicio de Docker."
  local reinicios_antes; reinicios_antes="$(docker inspect -f '{{.RestartCount}}' "$nombre")"
  "${matar[@]}" || { echo "!! No se pudo matar el proceso." >&2; return 1; }

  esperar_recuperacion "$c" "$lineas_antes" 240 || return 1
  local reinicios_despues; reinicios_despues="$(docker inspect -f '{{.RestartCount}}' "$nombre")"
  echo "    Reinicios del contenedor: $reinicios_antes -> $reinicios_despues"
}

esperar_recuperacion() {
  local c="$1" lineas_antes="$2" limite="$3"
  local inicio; inicio="$(date +%s)"
  local bitacora="$DIR_LOGS/supervisor.log"

  echo
  printf "    esperando"
  local i transcurrido
  for (( i=0; i<limite; i++ )); do
    sleep 1
    if atiende "$c"; then
      transcurrido=$(( $(date +%s) - inicio ))
      echo
      echo
      echo "    RECUPERADO en ${transcurrido}s."
      if [[ -f "$bitacora" ]]; then
        echo
        echo "    Lo que hizo el supervisor:"
        tail -n +$(( lineas_antes + 1 )) "$bitacora" | sed 's/^/      /'
      fi
      return 0
    fi
    (( i % 5 == 0 )) && printf "."
  done
  echo
  echo
  echo "    NO se recupero en ${limite}s." >&2
  if [[ -f "$bitacora" ]]; then
    echo "    Bitacora del supervisor:" >&2
    tail -n +$(( lineas_antes + 1 )) "$bitacora" | sed 's/^/      /' >&2
  fi
  return 1
}

accion_listar() {
  echo "Objetivos que acepta $0:"
  echo
  echo "  todo                      los $(( ${#CATALOGO[@]} )) componentes"
  local cat
  for cat in infra obs core super; do
    printf "  %-25s %s\n" "$cat" "$(de_categoria "$cat" | tr '\n' ' ')"
  done
  echo
  echo "  o cualquier componente por su nombre."
}

# Imprime la cabecera del propio archivo, asi la ayuda y el comentario de
# arriba no se pueden desincronizar. Corta en la primera linea que no sea
# comentario, en vez de un rango fijo que se desfasa al editar la cabecera.
uso() {
  awk 'NR==1 && /^#!/ { next }
       /^#/ { sub(/^# ?/, ""); print; next }
       { exit }' "${BASH_SOURCE[0]}"
}

# ---------------------------------------------------------------------------
main() {
  local accion="${1:-status}"
  [[ $# -gt 0 ]] && shift

  local objetivos=()
  local a
  for a in "$@"; do
    case "$a" in
      --sin-keycloak) sin_keycloak=1 ;;
      --sin-build)    sin_build=1 ;;
      --con-sudo)     con_sudo=1 ;;
      -*) echo "Opcion desconocida: $a" >&2; return 1 ;;
      *)  objetivos+=("$a") ;;
    esac
  done

  # ${a[@]+"${a[@]}"} no agrega nada cuando el arreglo esta vacio; "${a[@]-}"
  # en cambio pasaria una cadena vacia como argumento.
  set -- ${objetivos[@]+"${objetivos[@]}"}

  case "$accion" in
    up)      accion_up "$@" ;;
    down)    accion_down "$@" ;;
    restart) accion_down "$@" && echo && accion_up "$@" ;;
    status)  accion_status "$@" ;;
    logs)    accion_logs "$@" ;;
    probar)  accion_probar "$@" ;;
    listar)  accion_listar ;;
    -h|--help|ayuda) uso ;;
    *) echo "Accion desconocida: $accion" >&2; echo >&2; uso >&2; return 1 ;;
  esac
}

main "$@"
