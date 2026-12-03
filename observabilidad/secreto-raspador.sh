#!/usr/bin/env bash
# Copia el secret del cliente "prometheus" desde keycloak/.env al archivo que
# lee Prometheus para pedir su token.
#
# Existe porque prometheus.yml se versiona y no puede llevar el secret adentro,
# y porque Prometheus no expande variables de entorno en su configuracion: la
# unica via es client_secret_file.
#
# No imprime el secret. Es idempotente: se puede correr en cada "up".
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_KEYCLOAK="$RAIZ/keycloak/.env"
DESTINO="$RAIZ/observabilidad/secretos/client-secret"
VARIABLE=KEYCLOAK_PROMETHEUS_CLIENT_SECRET

mkdir -p "$(dirname "$DESTINO")"

if [[ ! -f "$ENV_KEYCLOAK" ]]; then
  # Sin keycloak/.env el lanzador arranca los servicios sin seguridad, asi que
  # el raspado no necesita credencial. Igual hace falta que el archivo exista:
  # sin el, Prometheus no arranca.
  : > "$DESTINO"
  chmod 644 "$DESTINO"
  echo "Sin keycloak/.env: los servicios corren sin seguridad y el raspado no necesita token."
  echo "Se dejo $DESTINO vacio para que Prometheus pueda arrancar."
  exit 0
fi

# Se lee linea por linea en vez de "source" para no cargar al shell actual el
# resto de los secretos del archivo.
secreto="$(grep -E "^[[:space:]]*${VARIABLE}=" "$ENV_KEYCLOAK" | tail -n 1 | cut -d= -f2- || true)"
# Quita comillas y espacios que puedan haber quedado alrededor del valor.
secreto="${secreto%\"}"
secreto="${secreto#\"}"
secreto="${secreto%\'}"
secreto="${secreto#\'}"
secreto="$(printf '%s' "$secreto" | tr -d '[:space:]')"

if [[ -z "$secreto" ]]; then
  echo "Falta $VARIABLE en keycloak/.env." >&2
  echo "Completarla (minimo 16 caracteres: letras, numeros y . _ ~ -), volver a" >&2
  echo "levantar Keycloak para que el cliente tome el secret, y correr esto de nuevo." >&2
  exit 1
fi

printf '%s' "$secreto" > "$DESTINO"
# 644 y no 600: el contenedor de Prometheus corre como "nobody", con un usuario
# distinto al del equipo, y con 600 el raspado falla con "permission denied".
# La barrera real de este archivo es .gitignore, no sus permisos; en un equipo
# compartido con otras personas conviene en cambio dejarlo con dueño root y
# correr el contenedor con "user:".
chmod 644 "$DESTINO"
echo "Secret del raspador escrito en observabilidad/secretos/client-secret (${#secreto} caracteres)."
echo "Si Prometheus ya estaba arriba: docker compose up -d --force-recreate prometheus"
