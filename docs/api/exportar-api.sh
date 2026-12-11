#!/usr/bin/env bash
# Exporta la documentación de API de los cuatro servicios a docs/api/.
#
# Requiere los servicios levantados (por ejemplo con ./donatrack.sh up core).
# Genera:
#   openapi/<servicio>.json     especificación OpenAPI 3 de cada servicio
#   graphql/donaciones.graphqls esquema de la API GraphQL de Donaciones
# Y, si hay Node.js (npx) disponible:
#   postman/<servicio>.postman_collection.json   colección de Postman, una carpeta por tag
#   html/<servicio>.html                         documentación navegable, sin dependencias
#
# Uso: ./docs/api/exportar-api.sh [--sin-extras]
#   --sin-extras   solo baja las especificaciones y el esquema GraphQL

set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RAIZ="$(cd "$DIR/../.." && pwd)"
EXTRAS=true
[[ "${1:-}" == "--sin-extras" ]] && EXTRAS=false

SERVICIOS=(
  "donaciones:8080"
  "incentivos:8081"
  "notificaciones:8082"
  "logistica:8083"
)

command -v curl >/dev/null || { echo "Falta curl." >&2; exit 1; }
mkdir -p "$DIR/openapi" "$DIR/graphql"

faltan=()
for s in "${SERVICIOS[@]}"; do
  nombre="${s%%:*}"; puerto="${s##*:}"
  if ! curl -fsS -o /dev/null "http://localhost:$puerto/v3/api-docs"; then
    faltan+=("$nombre ($puerto)")
  fi
done
if (( ${#faltan[@]} > 0 )); then
  echo "Estos servicios no responden: ${faltan[*]}" >&2
  echo "Levantarlos con ./donatrack.sh up core y volver a correr el script." >&2
  exit 1
fi

for s in "${SERVICIOS[@]}"; do
  nombre="${s%%:*}"; puerto="${s##*:}"
  # /v3/api-docs es público en SeguridadApiConfig; /v3/api-docs.yaml no, por eso se baja en JSON.
  curl -fsS "http://localhost:$puerto/v3/api-docs" -o "$DIR/openapi/$nombre.json"
  echo "OpenAPI   $nombre -> docs/api/openapi/$nombre.json"
done

cp "$RAIZ/servicio-donaciones/src/main/resources/graphql/donaciones.graphqls" "$DIR/graphql/donaciones.graphqls"
echo "GraphQL   donaciones -> docs/api/graphql/donaciones.graphqls"

if ! $EXTRAS; then
  exit 0
fi
if ! command -v npx >/dev/null; then
  echo "No hay npx (Node.js): se omiten la colección de Postman y el HTML." >&2
  echo "La colección se puede generar igual importando los JSON de openapi/ en Postman." >&2
  exit 0
fi

mkdir -p "$DIR/postman" "$DIR/html"
for s in "${SERVICIOS[@]}"; do
  nombre="${s%%:*}"
  npx --yes openapi-to-postmanv2@4 -s "$DIR/openapi/$nombre.json" \
      -o "$DIR/postman/$nombre.postman_collection.json" -p -O folderStrategy=Tags >/dev/null
  echo "Postman   $nombre -> docs/api/postman/$nombre.postman_collection.json"
  npx --yes @redocly/cli@1 build-docs "$DIR/openapi/$nombre.json" \
      -o "$DIR/html/$nombre.html" >/dev/null 2>&1
  echo "HTML      $nombre -> docs/api/html/$nombre.html"
done
