#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
umask 077
mkdir -p .runtime
chmod 700 .runtime
# Logs JSON de los servicios Java; los lee Alloy (Compose) y los manda a Loki.
mkdir -p .runtime/logs
chmod 755 .runtime/logs
if [[ ! -f .env ]]; then
  printf 'OBS_METRICS_TOKEN=%s\n' "$(openssl rand -hex 32)" > .env
fi
token=$(sed -n 's/^OBS_METRICS_TOKEN=//p' .env | tr -d '\r')
[[ "$token" =~ ^[a-f0-9]{64}$ ]] || { echo 'OBS_METRICS_TOKEN debe tener 64 caracteres hexadecimales sin comillas.' >&2; exit 1; }
printf '%s' "$token" > .runtime/metrics-token
if [[ ! -f .runtime/grafana-password ]]; then openssl rand -hex 32 | tr -d '\n' > .runtime/grafana-password; fi
# Los contenedores no corren como root. El directorio padre sigue siendo privado.
chmod 600 .env
chmod 644 .runtime/metrics-token .runtime/grafana-password
echo 'Configuracion preparada. Los secretos existentes se conservaron.'
