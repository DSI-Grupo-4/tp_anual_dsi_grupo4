#!/usr/bin/env bash
# Arma db/donatrack-mysql.sql: la estructura de las tres bases MySQL
# (incentivos, donaciones y notificaciones) seguida de los datos de prueba.
#
# La estructura sale de los scripts de cada servicio, que son los que monta
# docker-compose, así que el archivo completo nunca queda desactualizado:
# después de cambiar un esquema o los datos de prueba, volver a correr esto.
#
# Uso: ./db/armar-script-completo.sh

set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RAIZ="$(cd "$DIR/.." && pwd)"
SALIDA="$DIR/donatrack-mysql.sql"

{
  cat <<'ENCABEZADO'
-- =====================================================================
-- DonaTrack - Script completo de base de datos (MySQL 8)
--
-- Crea las bases incentivos, donaciones y notificaciones con todas sus
-- tablas y carga los datos de prueba. Se ejecuta sobre un servidor MySQL
-- sin esas bases (por ejemplo, un contenedor recién creado):
--
--   mysql -u root -p < db/donatrack-mysql.sql
--
-- Archivo generado por db/armar-script-completo.sh a partir de:
--   servicio-incentivos/src/main/resources/db/incentivos.sql
--   servicio-donaciones/src/main/resources/db/donaciones.sql
--   servicio-notificaciones/src/main/resources/db/notificaciones.sql
--   db/datos-prueba.sql
-- No editarlo a mano.
--
-- El Servicio de Logística usa MongoDB: sus datos de prueba están en
-- db/datos-prueba-logistica.js.
-- =====================================================================

ENCABEZADO
  for archivo in \
      servicio-incentivos/src/main/resources/db/incentivos.sql \
      servicio-donaciones/src/main/resources/db/donaciones.sql \
      servicio-notificaciones/src/main/resources/db/notificaciones.sql \
      db/datos-prueba.sql; do
    printf '\n-- ---------------------------------------------------------------------\n'
    printf -- '-- Origen: %s\n' "$archivo"
    printf -- '-- ---------------------------------------------------------------------\n\n'
    cat "$RAIZ/$archivo"
  done
} > "$SALIDA"

echo "Generado ${SALIDA#"$RAIZ"/}"
