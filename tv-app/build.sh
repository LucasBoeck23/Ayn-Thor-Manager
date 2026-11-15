#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
out="$root/build/app"
receiver_web="$root/../tv-receiver/web"

source "$HOME/tizen-emscripten/env.sh"

rm -rf "$out"
mkdir -p "$out"

em++ -std=c++17 -O2 "$root/wasm/thor_player.cc" -o "$out/thor_player.js" \
  -s WASM=1 \
  -s ENVIRONMENT_MAY_BE_TIZEN \
  -s TOTAL_MEMORY=67108864 \
  -s ALLOW_MEMORY_GROWTH=1 \
  -s NO_EXIT_RUNTIME=1 \
  -s "EXPORTED_FUNCTIONS=['_thor_capabilities','_thor_start','_thor_append','_thor_append_audio','_thor_stop','_malloc','_free']" \
  -s "EXTRA_EXPORTED_RUNTIME_METHODS=['ccall','cwrap','HEAPU8']"

cp "$root/web/index.html" "$root/web/app.js" "$root/web/receiver.js" "$root/web/config.xml" "$root/web/icon.png" "$out/"
cp "$receiver_web/protocol.js" "$receiver_web/live.js" "$out/"

if [[ -n "${TIZEN_PROFILE:-}" ]]; then
  rm -f "$out"/*.wgt
  tizen package -t wgt -s "$TIZEN_PROFILE" -- "$out"
  ls "$out"/*.wgt
else
  echo "App montado em $out. Defina TIZEN_PROFILE para gerar o .wgt assinado."
fi
