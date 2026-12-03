#!/usr/bin/env bash
#
# Vigía de salud. Hace UNA pasada sobre los servicios gobernados por systemd y
# termina; la repetición la provee donatrack-vigia.timer.
#
# Cubre el hueco que systemd no puede ver: un proceso que sigue vivo pero dejó
# de responder. systemd solo sabe si el proceso existe, no si funciona.
#
# La regla que corta el ciclo de reinicios es que SOLO liveness autoriza
# reiniciar:
#
#   liveness DOWN sostenido  -> el proceso está colgado        -> reiniciar
#   liveness UP + readiness DOWN -> le falta una dependencia   -> solo registrar
#
# Reiniciar un servicio porque su base de datos está caída no arregla nada y
# genera el bucle de reinicios que este diseño evita.
#
# Uso: vigia-salud.sh [servicio ...]   (sin argumentos, todos)

set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ESTADO_DIR="$ROOT_DIR/.vigia"
BITACORA="$ROOT_DIR/logs/vigia.log"

# Pasadas consecutivas con liveness DOWN antes de reiniciar. Evita actuar sobre
# un corte momentáneo: con el timer cada 30s, son 90s de caída sostenida.
UMBRAL_FALLOS="${DONATRACK_VIGIA_UMBRAL:-3}"
# Margen desde que la unidad arrancó antes de evaluarla. Un Spring Boot recién
# levantado todavía no escucha, y confundir "arrancando" con "colgado" sería
# reiniciarlo en loop justo cuando estaba por estar listo.
GRACIA_SEG="${DONATRACK_VIGIA_GRACIA:-90}"
TIMEOUT_SEG="${DONATRACK_VIGIA_TIMEOUT:-5}"

# shellcheck source=../run-servicios.sh
source "$ROOT_DIR/run-servicios.sh"

mkdir -p "$ESTADO_DIR" "$ROOT_DIR/logs"

servicios=("$@")
[[ ${#servicios[@]} -eq 0 ]] && servicios=("${SERVICE_ORDER[@]}")

# Una línea por evento, no por pasada: la bitácora queda como un registro de
# incidentes y recuperaciones, no como un volcado de sondeos.
registrar() {
  local linea
  linea="$(date '+%Y-%m-%d %H:%M:%S') $*"
  echo "$linea" >> "$BITACORA"
  echo "$linea"
}

codigo_http() {
  curl -s -o /dev/null -m "$TIMEOUT_SEG" -w '%{http_code}' "$1" 2>/dev/null
}

segundos_activa() {
  local marca
  marca="$(systemctl --user show -p ActiveEnterTimestamp --value "$1" 2>/dev/null)"
  [[ -z "$marca" || "$marca" == "n/a" ]] && { echo 0; return; }
  local inicio
  inicio="$(date -d "$marca" +%s 2>/dev/null)" || { echo 0; return; }
  echo $(( $(date +%s) - inicio ))
}

leer() { cat "$ESTADO_DIR/$1" 2>/dev/null || echo "$2"; }
escribir() { printf '%s\n' "$2" > "$ESTADO_DIR/$1"; }

for name in "${servicios[@]}"; do
  unidad="donatrack@$name.service"
  estado_unidad="$(systemctl --user is-active "$unidad" 2>/dev/null)"
  estado_previo="$(leer "$name.estado" DESCONOCIDO)"

  # Solo se vigila lo que systemd gobierna y está corriendo. Una unidad
  # detenida a propósito no es un incidente.
  case "$estado_unidad" in
    active) ;;
    failed)
      # Agotó el tope de reintentos: reiniciarla sería saltear el
      # cortacircuitos. Requiere intervención manual, por diseño.
      if [[ "$estado_previo" != "FALLIDA" ]]; then
        registrar "[$name] unidad en estado failed; agotó el tope de reintentos y NO se reinicia automáticamente"
        escribir "$name.estado" FALLIDA
      fi
      continue
      ;;
    *) continue ;;
  esac

  activa_hace="$(segundos_activa "$unidad")"
  if (( activa_hace < GRACIA_SEG )); then
    escribir "$name.fallos" 0
    continue
  fi

  puerto="${PORTS[$name]}"
  base="http://localhost:$puerto/actuator/health"
  cod_liveness="$(codigo_http "$base/liveness")"

  if [[ "$cod_liveness" == "200" ]]; then
    escribir "$name.fallos" 0
    cod_readiness="$(codigo_http "$base/readiness")"
    if [[ "$cod_readiness" == "200" ]]; then
      nuevo=SANO
      [[ "$estado_previo" != "SANO" && "$estado_previo" != "DESCONOCIDO" ]] \
        && registrar "[$name] recuperado: liveness UP y readiness UP"
    else
      nuevo=DEGRADADO
      [[ "$estado_previo" != "DEGRADADO" ]] \
        && registrar "[$name] degradado: liveness UP pero readiness responde $cod_readiness (dependencia caída). Se alerta, NO se reinicia"
    fi
    escribir "$name.estado" "$nuevo"
    continue
  fi

  # liveness no responde o responde distinto de 200: candidato a colgado.
  fallos=$(( $(leer "$name.fallos" 0) + 1 ))
  escribir "$name.fallos" "$fallos"

  if (( fallos < UMBRAL_FALLOS )); then
    registrar "[$name] liveness responde $cod_liveness ($fallos/$UMBRAL_FALLOS). En observación, todavía no se reinicia"
    continue
  fi

  registrar "[$name] colgado: liveness responde $cod_liveness en $fallos pasadas seguidas. Reiniciando $unidad"
  escribir "$name.fallos" 0
  escribir "$name.estado" REINICIADO
  if systemctl --user restart "$unidad"; then
    registrar "[$name] reinicio solicitado a systemd; nuevo PID $(systemctl --user show -p MainPID --value "$unidad" 2>/dev/null)"
  else
    registrar "[$name] no se pudo reiniciar $unidad. Revisar: journalctl --user -u $unidad -n 50"
  fi
done
