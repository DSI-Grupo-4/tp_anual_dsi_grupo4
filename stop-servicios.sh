#!/usr/bin/env bash
#
# Detiene los servicios Java levantados por run-servicios.sh (equivalente en
# bash/Linux de stop-servicios.ps1). Lee los PID de .pids/<servicio>.pid y
# valida, antes de matar, que el proceso todavía corresponda a ese servicio
# -- para no tocar un proceso ajeno si el sistema reusó el PID. Sin argumentos
# detiene los 5 servicios y baja la infraestructura de docker-compose.integration.yml.
#
# Uso: ./stop-servicios.sh [servicio ...]
#   (sin argumentos detiene todos los servicios, incluido servicio-web, + la infra)

set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_DIR="$ROOT_DIR/.pids"
COMPOSE_FILE="$ROOT_DIR/docker-compose.integration.yml"
SERVICE_ORDER=(servicio-web servicio-donaciones servicio-logistica servicio-incentivos servicio-notificaciones)

# Solo baja la infraestructura (RabbitMQ, MySQL, Mongo, Adminer, n8n, Mailpit,
# Keycloak) si se pidieron todos los
# servicios -- si se pasó un subconjunto puntual (ej. "stop-servicios.sh
# servicio-incentivos"), el resto puede seguir dependiendo de ella.
stop_all=0
[[ $# -eq 0 ]] && stop_all=1

targets=("$@")
[[ ${#targets[@]} -eq 0 ]] && targets=("${SERVICE_ORDER[@]}")

failed=0

# Un servicio gobernado por el supervisor (ver supervision/README.md) no se
# detiene matando el PID: el supervisor lo volvería a levantar en el acto. Hay
# que parar al supervisor, que al salir baja los cinco servicios.
PID_SUPERVISOR="$PID_DIR/supervisor.pid"

supervisor_activo() {
  [[ -f "$PID_SUPERVISOR" ]] || return 1
  local pid
  pid="$(tr -dc '0-9' < "$PID_SUPERVISOR")"
  [[ -n "$pid" ]] || return 1
  kill -0 "$pid" 2>/dev/null
}

if supervisor_activo; then
  pid_sup="$(tr -dc '0-9' < "$PID_SUPERVISOR")"
  echo "!! Los servicios los gobierna el supervisor (PID $pid_sup)." >&2
  echo "   Matar los PID acá no serviría: el supervisor los vuelve a levantar." >&2
  echo "   Pará el supervisor y los cinco servicios bajan con él:" >&2
  echo "     Ctrl+C donde corre, o  kill $pid_sup" >&2
  echo "   Si lo arranca systemd:  systemctl --user stop donatrack-supervisor.service" >&2
  exit 1
fi

for name in "${targets[@]}"; do
  pid_file="$PID_DIR/$name.pid"

  if [[ ! -f "$pid_file" ]]; then
    echo "$name no tiene un proceso registrado."
    continue
  fi

  pid="$(cat "$pid_file")"
  if ! [[ "$pid" =~ ^[0-9]+$ ]]; then
    echo "PID inválido para $name en $pid_file. No se detuvo ningún proceso." >&2
    failed=1
    continue
  fi

  # /proc/<pid> es la única forma confiable de distinguir "no existe" de
  # "existe pero no tengo permiso" -- kill -0 devuelve error en ambos casos
  # (ESRCH vs EPERM) y tratarlos igual borra el PID file de un proceso que
  # en realidad sigue corriendo (confirmado: pasó en la primera versión de
  # este script contra los procesos root de Matías).
  if [[ ! -d "/proc/$pid" ]]; then
    echo "$name ya estaba detenido."
    rm -f "$pid_file"
    continue
  fi

  cmdline="$(tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null || true)"
  if [[ -n "$cmdline" && "$cmdline" != *"$name"* ]]; then
    echo "El PID $pid no corresponde al arranque de $name (el sistema reusó el PID). No se detuvo." >&2
    failed=1
    continue
  fi

  echo "==> Deteniendo $name (PID $pid)..."
  if ! kill "$pid" 2>/dev/null; then
    owner="$(stat -c '%U' "/proc/$pid" 2>/dev/null || echo "desconocido")"
    echo "    No se pudo enviar SIGTERM a $pid -- pertenece a otro usuario ($owner). Probá: sudo kill $pid" >&2
    failed=1
    continue
  fi

  for _ in $(seq 1 10); do
    kill -0 "$pid" 2>/dev/null || break
    sleep 0.5
  done

  if kill -0 "$pid" 2>/dev/null; then
    echo "    $name no respondió a SIGTERM, forzando con SIGKILL..."
    kill -9 "$pid" 2>/dev/null || {
      echo "    No se pudo forzar la detención de $pid (¿proceso de otro usuario?)." >&2
      failed=1
      continue
    }
  fi

  rm -f "$pid_file"
  echo "    $name detenido."
done

if [[ "$stop_all" -eq 1 ]]; then
  echo "==> Deteniendo infraestructura (RabbitMQ, MySQL, Mongo, n8n, Mailpit y Keycloak si está arriba)..."
  # Con "--profile auth" también baja Keycloak, que guarda sus datos en MySQL.
  # Sin "-v": los volúmenes y los datos se conservan.
  if [[ -f "$ROOT_DIR/keycloak/.env" ]]; then
    docker compose --env-file "$ROOT_DIR/keycloak/.env" -f "$COMPOSE_FILE" --profile auth down
  else
    docker compose -f "$COMPOSE_FILE" --profile auth down
  fi
fi

exit $failed
