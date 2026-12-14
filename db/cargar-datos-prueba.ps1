$ErrorActionPreference = 'Stop'
$script = Join-Path $PSScriptRoot 'cargar-datos-prueba.py'
if (Get-Command py -ErrorAction SilentlyContinue) {
    & py -3 $script
} else {
    & python $script
}
exit $LASTEXITCODE
