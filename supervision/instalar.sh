#!/usr/bin/env bash
#
# Instala (o quita) las unidades de usuario de systemd que supervisan los
# servicios Java y el vigía de salud.
#
# Las unidades viven en supervision/systemd/ con el marcador __RAIZ__ porque
# systemd exige rutas absolutas y el repo está en un lugar distinto en cada
# equipo. Este script las copia a ~/.config/systemd/user/ reemplazando el
# marcador por la ruta real.
#
# Uso: ./supervision/instalar.sh [instalar|quitar|estado] [servicio ...]
#   (sin argumentos equivale a "instalar" sobre todos los servicios)

set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PLANTILLAS="$ROOT_DIR/supervision/systemd"
DESTINO="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
SERVICIOS=(servicio-donaciones servicio-logistica servicio-incentivos servicio-notificaciones servicio-web)

if ! command -v systemctl >/dev/null 2>&1; then
  echo "Este equipo no tiene systemd. En Windows se sigue usando run-servicios.ps1, sin autorestart." >&2
  exit 1
fi
if [[ "$(systemctl --user is-system-running 2>/dev/null)" == "offline" ]]; then
  echo "No hay un gestor de usuario de systemd activo en esta sesión." >&2
  exit 1
fi

accion="${1:-instalar}"
[[ $# -gt 0 ]] && shift
objetivos=("$@")
[[ ${#objetivos[@]} -eq 0 ]] && objetivos=("${SERVICIOS[@]}")

for name in "${objetivos[@]}"; do
  if [[ ! " ${SERVICIOS[*]} " == *" $name "* ]]; then
    echo "Servicio desconocido: $name. Conocidos: ${SERVICIOS[*]}" >&2
    exit 64
  fi
done

generar() {
  local plantilla="$1" salida="$2"
  sed "s#__RAIZ__#$ROOT_DIR#g" "$plantilla" > "$salida"
}

instalar() {
  mkdir -p "$DESTINO" "$ROOT_DIR/logs" "$ROOT_DIR/.pids" "$ROOT_DIR/.vigia"
  chmod +x "$ROOT_DIR/supervision/iniciar-servicio.sh" "$ROOT_DIR/supervision/vigia-salud.sh"

  generar "$PLANTILLAS/donatrack@.service" "$DESTINO/donatrack@.service"
  generar "$PLANTILLAS/donatrack-vigia.service" "$DESTINO/donatrack-vigia.service"
  generar "$PLANTILLAS/donatrack-vigia.timer" "$DESTINO/donatrack-vigia.timer"
  systemctl --user daemon-reload
  echo "==> Unidades generadas en $DESTINO con raíz $ROOT_DIR"

  # Linger mantiene vivo el gestor de usuario al cerrar la sesión; sin esto las
  # unidades se detendrían al salir.
  if [[ "$(loginctl show-user "$(id -un)" -p Linger --value 2>/dev/null)" != "yes" ]]; then
    echo "==> Habilitando linger para $(id -un) (puede pedir contraseña)..."
    loginctl enable-linger "$(id -un)" || echo "    No se pudo; las unidades se detendrán al cerrar sesión." >&2
  fi

  for name in "${objetivos[@]}"; do
    systemctl --user enable "donatrack@$name.service" >/dev/null 2>&1 \
      && echo "    habilitado donatrack@$name.service" \
      || echo "    no se pudo habilitar donatrack@$name.service" >&2
  done

  systemctl --user enable --now donatrack-vigia.timer >/dev/null 2>&1 \
    && echo "    habilitado y activo donatrack-vigia.timer" \
    || echo "    no se pudo habilitar donatrack-vigia.timer" >&2

  cat <<EOF

Listo. Las unidades están habilitadas pero los servicios todavía no arrancaron.
Para levantarlos (y la infraestructura que necesitan):

  ./run-servicios.sh up        # delega el arranque en systemd automáticamente

O uno solo:

  systemctl --user start donatrack@servicio-donaciones.service
EOF
}

quitar() {
  for name in "${objetivos[@]}"; do
    systemctl --user disable --now "donatrack@$name.service" >/dev/null 2>&1
    systemctl --user reset-failed "donatrack@$name.service" >/dev/null 2>&1
    echo "    quitado donatrack@$name.service"
  done

  # El vigía y la plantilla solo se borran si no queda ningún servicio bajo
  # supervisión; si se quitó un subconjunto, el resto los sigue necesitando.
  local quedan=0 name
  for name in "${SERVICIOS[@]}"; do
    [[ "$(systemctl --user is-enabled "donatrack@$name.service" 2>/dev/null)" == "enabled" ]] && quedan=1
  done
  if [[ "$quedan" -eq 0 ]]; then
    systemctl --user disable --now donatrack-vigia.timer >/dev/null 2>&1
    rm -f "$DESTINO/donatrack@.service" "$DESTINO/donatrack-vigia.service" "$DESTINO/donatrack-vigia.timer"
    echo "    quitados el vigía y la plantilla"
  else
    echo "    se conservan el vigía y la plantilla: siguen quedando servicios supervisados"
  fi
  systemctl --user daemon-reload
}

estado() {
  printf '%-26s %-10s %-10s %s\n' SERVICIO HABILITADA ESTADO "PID"
  for name in "${SERVICIOS[@]}"; do
    local unidad="donatrack@$name.service"
    printf '%-26s %-10s %-10s %s\n' \
      "$name" \
      "$(systemctl --user is-enabled "$unidad" 2>/dev/null || echo -)" \
      "$(systemctl --user is-active "$unidad" 2>/dev/null || echo -)" \
      "$(systemctl --user show -p MainPID --value "$unidad" 2>/dev/null)"
  done
  echo ""
  echo "Vigía: timer $(systemctl --user is-active donatrack-vigia.timer 2>/dev/null || echo -), próxima pasada:"
  systemctl --user list-timers donatrack-vigia.timer --no-pager 2>/dev/null | sed -n '2p'
}

case "$accion" in
  instalar) instalar ;;
  quitar) quitar ;;
  estado) estado ;;
  *) echo "Uso: $0 [instalar|quitar|estado] [servicio ...]" >&2; exit 64 ;;
esac
