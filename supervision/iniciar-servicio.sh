#!/usr/bin/env bash
#
# Envoltorio de arranque para las unidades de usuario de systemd.
# Lo invoca el ExecStart de donatrack@<servicio>.service.
#
# No duplica la lógica de arranque: carga run-servicios.sh con 'source' (ese
# script no ejecuta ningún comando cuando se lo carga así) y reutiliza
# prepare_service_env, find_jar y la tabla de puertos. El motivo es el filtrado
# de secretos: prepare_service_env borra del entorno las credenciales de
# administrador, de la base de Keycloak y de Google antes de entregarle el
# proceso a la JVM. Reimplementar eso acá sería duplicar el único lugar donde
# ese filtrado está decidido.
#
# Uso: iniciar-servicio.sh <servicio>

set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

name="${1:-}"
if [[ -z "$name" ]]; then
  echo "Uso: $0 <servicio>" >&2
  exit 64
fi

# shellcheck source=../run-servicios.sh
source "$ROOT_DIR/run-servicios.sh"

if [[ -z "${PORTS[$name]:-}" ]]; then
  echo "Servicio desconocido: $name. Conocidos: ${SERVICE_ORDER[*]}" >&2
  exit 64
fi
port="${PORTS[$name]}"

# El jar lleva la versión en el nombre, así que no se puede fijar en la unidad:
# hay que resolverlo en cada arranque.
jar="$(find_jar "$name")"
if [[ -z "$jar" ]]; then
  echo "No se encontró el jar de $name. Corré './run-servicios.sh build' primero." >&2
  exit 69
fi

# Misma regla que usa 'run-servicios.sh up' para decidir si hay autenticación.
# DONATRACK_SIN_KEYCLOAK=1 permite replicar el modo --sin-keycloak desde la
# unidad, con un override de systemd, sin editar este script.
with_auth=0
if [[ "${DONATRACK_SIN_KEYCLOAK:-0}" != "1" && -f "$KEYCLOAK_ENV" ]]; then
  with_auth=1
fi

prepare_service_env "$name" "$with_auth"

# El pidfile se mantiene para que 'run-servicios.sh status' y las herramientas
# del equipo sigan funcionando igual. $$ es correcto porque el 'exec' de abajo
# reemplaza este shell por la JVM conservando el PID.
mkdir -p "$PID_DIR" "$LOG_DIR"
echo $$ > "$PID_DIR/$name.pid"

# Sin redirecciones: la unidad ya manda stdout y stderr a logs/<servicio>.log.
# El puerto va siempre explícito porque donaciones y logística declaran los dos
# el 8080 en sus propiedades; lo asigna el supervisor, no el servicio.
exec java -jar "$jar" --server.port="$port"
