#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

target="${1:-${TV_IP:-}}"
if [[ -z "$target" ]]; then
  echo "Uso: $0 <ip-da-tv>[:porta]" >&2
  exit 1
fi
[[ "$target" == *:* ]] || target="$target:5555"

tv_state() {
  adb devices | awk -v tv="$target" '$1 == tv { print $2 }'
}

adb connect "$target" || true
if [[ "$(tv_state)" != "device" ]]; then
  echo "Olhe para a TV e aceite o aviso de depuracao (marque \"Sempre permitir\"). Esperando ate 60 s..."
fi
for _ in {1..30}; do
  [[ "$(tv_state)" == "device" ]] && break
  sleep 2
  [[ "$(tv_state)" == "unauthorized" ]] || adb connect "$target" >/dev/null 2>&1 || true
done
if [[ "$(tv_state)" != "device" ]]; then
  echo "A TV $target nao autorizou este PC (estado: $(tv_state))." >&2
  echo "Na TV, desligue e ligue a depuracao nas Opcoes do desenvolvedor e rode de novo." >&2
  exit 1
fi

(cd "$root/../../mobile" && ./gradlew :tv:assembleRelease)
adb -s "$target" install -r "$root/build/outputs/apk/release/tv-release.apk"
adb -s "$target" shell am start -n com.aynthor.tvreceiver/.MainActivity
echo "App atualizado e aberto na TV $target."
