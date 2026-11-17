#!/usr/bin/env bash
# Ayn Thor Manager - Build & Run (Linux/macOS)
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "Ayn Thor Manager"
echo ""
echo "Compilando..."

out="$root/artifacts/desktop"
rm -rf "$out"
dotnet publish "$root/src/desktop/AynThorManager.Desktop" -o "$out" --nologo

bin="$out/AynThorManager.Desktop"
if [[ ! -f "$bin" ]]; then
  echo "Erro na compilacao!" >&2
  exit 1
fi


echo "Iniciando..."
exec "$bin"
