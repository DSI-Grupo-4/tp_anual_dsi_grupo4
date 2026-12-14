#!/usr/bin/env bash
set -euo pipefail
python=python3
if [[ "${OS:-}" == Windows_NT ]]; then python=python; fi
exec "$python" "$(dirname "$0")/cargar-datos-prueba.py"
