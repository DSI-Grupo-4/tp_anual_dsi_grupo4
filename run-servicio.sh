#!/usr/bin/env bash
# Un servicio en primer plano; compatible con main, sin importar .env desde Spring.
set -euo pipefail
usage() {
  echo "Uso: bash run-servicio.sh {donaciones|incentivos|notificaciones|logistica|web|observabilidad|grafana|prometheus|logs|trazas} [--skip-infrastructure] [--sin-keycloak]"
}
[[ ${1:-} == --help || ${1:-} == -h ]] && { usage; exit 0; }
[[ $# -gt 0 ]] || { usage >&2; exit 1; }
service=$1; shift
# Mongo vive detras de un perfil de Compose: no se levanta en un arranque
# normal, pero si alguien pide Logistica explicitamente hay que encenderlo.
dependencies_profile=""
case "$service" in
  donaciones) port=8080; dependencies=(mysql rabbitmq); secret_key=KEYCLOAK_DONACIONES_CLIENT_SECRET ;;
  incentivos) port=8081; dependencies=(mysql rabbitmq); secret_key=KEYCLOAK_INCENTIVOS_CLIENT_SECRET ;;
  notificaciones) port=8082; dependencies=(mysql rabbitmq mailpit); secret_key='' ;;
  # El sistema la consume desde Render y los lanzadores masivos no la inician.
  # Pedirla por nombre sigue levantandola: sirve para probarla aislada.
  logistica) port=8083; dependencies=(mongo); dependencies_profile=logistica-local; secret_key='' ;;
  web) port=8085; dependencies=(); secret_key=KEYCLOAK_WEB_CLIENT_SECRET ;;
  observabilidad|grafana|prometheus|logs|trazas) ;;
  *) usage >&2; exit 1 ;;
esac
skip_infrastructure=false; no_keycloak=false
for option in "$@"; do
  case "$option" in
    --skip-infrastructure) skip_infrastructure=true ;;
    --sin-keycloak) no_keycloak=true ;;
    *) usage >&2; exit 1 ;;
  esac
done
repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# Observabilidad no requiere Maven, archivos de los servicios ni Keycloak.
case "$service" in
  observabilidad|grafana|prometheus|logs|trazas)
    if $skip_infrastructure || $no_keycloak; then
      echo 'Las opciones de infraestructura/Keycloak solo aplican a servicios Java.' >&2; exit 1
    fi
    bash "$repo_root/observabilidad/preparar.sh"
    # observabilidad = todo; grafana = Grafana con sus tres fuentes de datos; logs = Loki + Alloy; trazas = Tempo.
    case "$service" in
      prometheus) targets=(prometheus) ;;
      logs) targets=(loki alloy) ;;
      trazas) targets=(tempo) ;;
      grafana) targets=(prometheus loki tempo alloy grafana) ;;
      *) targets=(prometheus loki tempo alloy grafana) ;;
    esac
    docker compose -f "$repo_root/observabilidad/docker-compose.yml" up -d --wait --wait-timeout 180 "${targets[@]}"
    echo 'Prometheus: http://localhost:9090'
    [[ "$service" == prometheus || "$service" == logs || "$service" == trazas ]] || echo 'Grafana: http://localhost:3000 (admin; clave en observabilidad/.runtime/grafana-password)'
    [[ "$service" == logs || "$service" == grafana || "$service" == observabilidad ]] && echo 'Logs: Loki recibe los JSON de observabilidad/.runtime/logs (Alloy). Dashboard: Logs y trazas'
    [[ "$service" == trazas || "$service" == grafana || "$service" == observabilidad ]] && echo 'Trazas: Tempo recibe OTLP en http://localhost:4318 (los servicios Java lo usan por defecto)'
    exit 0
    ;;
esac
module="servicio-$service"
keycloak_env="$repo_root/keycloak/.env"
declare -A shared_values=() service_values=()
read_env() {
  local file=$1 destination=$2 line key value
  [[ -f "$file" ]] || return 0
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line#$'\xef\xbb\xbf'}"; line="${line%$'\r'}"
    [[ "$line" =~ ^[[:space:]]*$ || "$line" =~ ^[[:space:]]*# ]] && continue
    if [[ ! "$line" =~ ^[[:space:]]*([A-Za-z_][A-Za-z0-9_]*)[[:space:]]*=(.*)$ ]]; then
      echo "Linea no valida en $file; usar CLAVE=VALOR." >&2; return 1
    fi
    key=${BASH_REMATCH[1]}; value=${BASH_REMATCH[2]}
    case "$key" in HOME|CODEX_HOME|BASHOPTS|SHELLOPTS) echo "Variable reservada en $file: $key" >&2; return 1 ;; esac
    value="${value#"${value%%[![:space:]]*}"}"
    value="${value%"${value##*[![:space:]]}"}"
    if [[ ${#value} -ge 2 && ( ( ${value:0:1} == '"' && ${value: -1} == '"' ) || ( ${value:0:1} == "'" && ${value: -1} == "'" ) ) ]]; then
      value=${value:1:${#value}-2}
    fi
    # AsignaciÃƒÂ³n literal: nunca source/eval del archivo.
    if [[ $destination == shared ]]; then shared_values["$key"]=$value; else service_values["$key"]=$value; fi
  done < "$file"
}
read_env "$keycloak_env" shared
read_env "$repo_root/$module/.env" service
auth_value=${service_values[SEGURIDAD_HABILITADA]-${SEGURIDAD_HABILITADA:-}}
if [[ -z "$auth_value" ]]; then
  if [[ -f "$keycloak_env" ]]; then auth_value=true; else auth_value=false; fi
fi
case "$auth_value" in true|false) ;; *) echo 'SEGURIDAD_HABILITADA debe ser true o false.' >&2; exit 1 ;; esac
$no_keycloak && auth_value=false
start_auth=false
if ! $no_keycloak && { [[ $auth_value == true ]] || [[ $service == web ]]; }; then start_auth=true; fi
secret=${KEYCLOAK_CLIENT_SECRET:-}
if [[ -n "$secret_key" && -z "$secret" ]]; then secret=${shared_values[$secret_key]:-}; fi
secret=${service_values[KEYCLOAK_CLIENT_SECRET]-$secret}
if $start_auth && [[ -n "$secret_key" && -z "$secret" ]]; then
  echo "Falta KEYCLOAK_CLIENT_SECRET en $module/.env o $secret_key en keycloak/.env." >&2; exit 1
fi
command -v mvn >/dev/null || { echo 'No se encontro Maven en PATH.' >&2; exit 1; }
compose() {
  local args=()
  [[ -f "$keycloak_env" ]] && args+=(--env-file "$keycloak_env")
  docker compose "${args[@]}" -f "$repo_root/docker-compose.integration.yml" "$@"
}
if ! $skip_infrastructure; then
  command -v docker >/dev/null || { echo 'No se encontro Docker; usar --skip-infrastructure para infraestructura externa.' >&2; exit 1; }
  # Compose incluye n8n: necesita el archivo aunque no iniciemos ese servicio.
  if [[ ! -f "$repo_root/servicio-incentivos/credentials.env" ]]; then
    touch "$repo_root/servicio-incentivos/credentials.env"
    echo "Se creo credentials.env vacio para Compose; no se inicia n8n."
  fi
  if [[ ${#dependencies[@]} -gt 0 ]]; then
    if [[ -n "$dependencies_profile" ]]; then
      compose --profile "$dependencies_profile" up -d --wait --wait-timeout 180 "${dependencies[@]}"
    else
      compose up -d --wait --wait-timeout 180 "${dependencies[@]}"
    fi
  fi
  if $start_auth; then
    [[ -f "$keycloak_env" ]] || { echo 'Falta keycloak/.env; para Keycloak externo usar --skip-infrastructure.' >&2; exit 1; }
    compose --profile auth up -d --wait --wait-timeout 180 keycloak mailpit
    compose --profile auth run --rm --no-deps keycloak-config
  fi
fi
for key in KEYCLOAK_URL KEYCLOAK_ISSUER DONATRACK_WEB_URL; do
  if [[ -z ${!key:-} && -n ${shared_values[$key]:-} ]]; then export "$key=${shared_values[$key]}"; fi
done
for key in "${!service_values[@]}"; do export "$key=${service_values[$key]}"; done
unset KEYCLOAK_ADMIN_USERNAME KEYCLOAK_ADMIN_PASSWORD KEYCLOAK_ADMIN_PASSWORD_PREVIOUS
unset KEYCLOAK_DB_PASSWORD KEYCLOAK_DB_ROOT_PASSWORD KEYCLOAK_WEB_CLIENT_SECRET
unset KEYCLOAK_DONACIONES_CLIENT_SECRET KEYCLOAK_INCENTIVOS_CLIENT_SECRET GOOGLE_CLIENT_ID GOOGLE_CLIENT_SECRET
export SEGURIDAD_HABILITADA="$auth_value"
if $start_auth && [[ -n "$secret_key" ]]; then export KEYCLOAK_CLIENT_SECRET="$secret"; else unset KEYCLOAK_CLIENT_SECRET; fi
cd -- "$repo_root"
# Logs JSON para Loki (Entrega 7, persona 2). Ruta relativa a la carpeta del módulo, que es donde
# corre spring-boot:run; así funciona igual en Linux y en Git Bash de Windows.
mkdir -p "$repo_root/observabilidad/.runtime/logs"
export DONATRACK_LOG_FILE="../observabilidad/.runtime/logs/$module.log"
echo "Iniciando $module en http://localhost:$port. Ctrl+C para detenerlo."
if $no_keycloak && [[ $service == web ]]; then echo 'Sin Keycloak: solo paginas publicas; el login sigue existiendo.'; fi
exec mvn -pl "$module" spring-boot:run "-Dspring-boot.run.arguments=--server.port=$port"
