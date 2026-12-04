#!/usr/bin/env bash
# Revisa los logs JSON locales (observabilidad/.runtime/logs) en busca de datos que no deberían estar:
# emails completos, JWT, encabezados Bearer, contraseñas y secretos. Entrega 7, persona 2.
# Muestra archivo:línea y el tipo de hallazgo, nunca el dato. Código de salida 1 si encuentra algo.
set -uo pipefail
dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)/.runtime/logs"
if [[ ! -d "$dir" ]] || ! compgen -G "$dir/*.log*" > /dev/null; then
  echo "No hay logs en $dir. Iniciar los servicios con run-servicio / run-servicios y usar el sistema un rato." >&2
  exit 2
fi
status=0
revisar() {
  local descripcion=$1 patron=$2 hallazgos
  hallazgos=$(grep -rnEo -- "$patron" "$dir" 2>/dev/null | cut -d: -f1,2 | sort -u | head -5)
  if [[ -n "$hallazgos" ]]; then
    echo "ENCONTRADO: $descripcion"
    echo "$hallazgos" | sed "s#$dir/#   #"
    status=1
  else
    echo "ok: sin $descripcion"
  fi
}
revisar 'emails completos'         '[A-Za-z0-9._%+-]{2,}@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+'
revisar 'tokens JWT'               'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.'
revisar 'encabezados Bearer'       '[Bb]earer [A-Za-z0-9._~+/=-]{10,}'
revisar 'contraseñas o secretos'   '(password|contrasena|client_secret|access_token|refresh_token)[^,}]{0,8}[:=][^,}*]{0,4}[A-Za-z0-9]{6,}'
exit $status
