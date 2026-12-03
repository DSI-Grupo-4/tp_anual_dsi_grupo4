#!/usr/bin/env bash
# Instala o quita la unidad de systemd que mantiene vivo al supervisor.
#
# Solo hace falta en un servidor Linux. Para desarrollar y para correr las
# pruebas de recuperacion no se usa: ahi el supervisor se ejecuta a mano, igual
# en Windows que en Linux:
#
#   java supervision/Supervisor.java
#
# Uso: ./supervision/instalar.sh [instalar|quitar|estado]
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
UNIDAD=donatrack-supervisor.service
DESTINO="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
PLANTILLA="$RAIZ/supervision/systemd/$UNIDAD"

falla() { echo "instalar: $*" >&2; exit 1; }

command -v systemctl >/dev/null 2>&1 \
  || falla "este equipo no tiene systemd. El supervisor igual corre a mano: java supervision/Supervisor.java"

case "${1:-estado}" in
  instalar)
    [[ -f "$PLANTILLA" ]] || falla "falta $PLANTILLA"
    command -v java >/dev/null 2>&1 || falla "no hay java en el PATH"

    mkdir -p "$DESTINO" "$RAIZ/logs"
    sed "s#__RAIZ__#$RAIZ#g" "$PLANTILLA" > "$DESTINO/$UNIDAD"
    systemctl --user daemon-reload

    # Sin esto la unidad se para al cerrar la sesion del usuario.
    if command -v loginctl >/dev/null 2>&1; then
      loginctl enable-linger "$USER" >/dev/null 2>&1 \
        || echo "Aviso: no se pudo habilitar linger; los servicios se van a parar al cerrar la sesion."
    fi

    systemctl --user enable "$UNIDAD" >/dev/null
    echo "Unidad instalada y habilitada: $UNIDAD"
    echo
    echo "Arrancar ahora:   systemctl --user start $UNIDAD"
    echo "Ver que hace:     journalctl --user -u $UNIDAD -f"
    echo "Estado de todo:   java supervision/Supervisor.java estado"
    ;;

  quitar)
    systemctl --user stop "$UNIDAD" 2>/dev/null || true
    systemctl --user disable "$UNIDAD" 2>/dev/null || true
    rm -f "$DESTINO/$UNIDAD"
    systemctl --user daemon-reload
    systemctl --user reset-failed "$UNIDAD" 2>/dev/null || true
    echo "Unidad quitada. Los servicios quedaron abajo."
    ;;

  estado)
    if [[ -f "$DESTINO/$UNIDAD" ]]; then
      echo "Unidad instalada en $DESTINO/$UNIDAD"
      systemctl --user status "$UNIDAD" --no-pager --lines 0 2>/dev/null || true
    else
      echo "La unidad no esta instalada."
      echo "No hace falta para desarrollar: java supervision/Supervisor.java"
    fi
    ;;

  *)
    echo "Uso: $0 [instalar|quitar|estado]" >&2
    exit 1
    ;;
esac
