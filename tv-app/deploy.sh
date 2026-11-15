#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
tizen_tools="$HOME/tizen-studio/tools"
export PATH="$tizen_tools/ide/bin:$tizen_tools:$PATH"
export TIZEN_PROFILE="${TIZEN_PROFILE:-TvThor}"
app_id="ThorTvRx01.ThorTv"
tv_port=26101

connected_tv() {
  sdb devices | awk 'NR > 1 && $2 == "device" { print $1; exit }'
}

target="${1:-${TV_IP:-}}"
if [[ -n "$target" && "$target" != *:* ]]; then
  target="$target:$tv_port"
fi
if [[ -z "$target" ]]; then
  target="$(connected_tv)"
fi
if [[ -z "$target" ]]; then
  echo "Nenhuma TV conectada. Rode: $0 <ip-da-tv>" >&2
  exit 1
fi

sdb connect "$target" >/dev/null || true
if ! sdb devices | grep -q "^$target[[:space:]]*device"; then
  echo "A TV $target nao respondeu. Ela precisa estar ligada, em modo desenvolvedor e com o IP deste PC." >&2
  exit 1
fi

"$root/build.sh"

out="$root/build/app"
package="$(find "$out" -maxdepth 1 -name '*.wgt' -print -quit)"
if [[ -z "$package" ]]; then
  echo "O build nao gerou o .wgt." >&2
  exit 1
fi
if [[ "$package" != "$out/ThorTV.wgt" ]]; then
  mv -f "$package" "$out/ThorTV.wgt"
fi

(cd "$out" && tizen install -n ThorTV.wgt -s "$target")
tizen run -p "$app_id" -s "$target"
echo "App atualizado e aberto na TV $target."
