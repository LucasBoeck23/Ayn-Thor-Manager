#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"

projects=(
  "src/desktop/AynThorManager.Desktop|cs axaml"
  "src/desktop/AynThorManager.Services|cs"
  "src/desktop/AynThorManager.Infrastructure|cs"
  "src/desktop/AynThorManager.Core|cs"
  "tests/desktop/AynThorManager.Services.Tests|cs"
  "tests/desktop/AynThorManager.Infrastructure.Tests|cs"
  "src/mobile|kt"
  "src/tv/android|kt"
  "tests/mobile|kt"
  "src/tv/tizen|js cc html sh"
  "tests/tv/tizen|js"
)

list_files() {
  local dir="$1" exts="$2" pattern=()
  for ext in $exts; do
    pattern+=(-o -name "*.$ext")
  done
  find "$dir" \( -path '*/bin' -o -path '*/obj' -o -path '*/build' -o -path '*/node_modules' \) -prune \
    -o -type f \( "${pattern[@]:1}" \) -print | sort
}

count_word() {
  local word="$1"
  shift
  [[ $# -eq 0 ]] && { echo 0; return; }
  { cat "$@" | grep -ow "$word" || true; } | wc -l
}

ratio() {
  awk -v a="$1" -v b="$2" 'BEGIN { if (b == 0) print "-"; else printf "%.3f", a / b }'
}

lines_per() {
  awk -v a="$1" -v b="$2" 'BEGIN { if (a == 0) print "-"; else printf "%.0f", b / a }'
}

echo "# Contagem de linhas e condicionais"
echo
echo "Gerado por \`scripts/count-lines.sh > docs/LINE-COUNT.md\`. Ignora \`bin/\`, \`obj/\`, \`build/\` e \`node_modules/\`."
echo
echo "- **Bruto**: todas as linhas. **Codigo**: sem linhas em branco."
echo "- **Condicionais**: palavras \`if\`, \`else\` e \`elif\` no codigo (\`else if\` conta um \`else\` e um \`if\`)."
echo "- **if/linha**: \`if\` dividido pelas linhas de codigo. **Linhas por if**: o inverso, mais facil de ler."
echo
echo "| Projeto | Arquivos | Bruto | Codigo | if | else | elif | Condicionais | if/linha | Linhas por if |"
echo "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|"

total_files=0 total_raw=0 total_code=0 total_if=0 total_else=0 total_elif=0
for entry in "${projects[@]}"; do
  dir="${entry%%|*}"
  exts="${entry#*|}"
  mapfile -t files < <(list_files "$dir" "$exts")
  count=${#files[@]}
  raw=0 code=0
  if (( count > 0 )); then
    raw=$(cat "${files[@]}" | wc -l)
    code=$(cat "${files[@]}" | grep -cvE '^[[:space:]]*$' || true)
  fi
  ifs=$(count_word if "${files[@]}")
  elses=$(count_word else "${files[@]}")
  elifs=$(count_word elif "${files[@]}")
  conditionals=$((ifs + elses + elifs))
  echo "| $dir | $count | $raw | $code | $ifs | $elses | $elifs | $conditionals | $(ratio "$ifs" "$code") | $(lines_per "$ifs" "$code") |"
  total_files=$((total_files + count)) total_raw=$((total_raw + raw)) total_code=$((total_code + code))
  total_if=$((total_if + ifs)) total_else=$((total_else + elses)) total_elif=$((total_elif + elifs))
done

total_conditionals=$((total_if + total_else + total_elif))
echo "| **TOTAL** | **$total_files** | **$total_raw** | **$total_code** | **$total_if** | **$total_else** | **$total_elif** | **$total_conditionals** | **$(ratio "$total_if" "$total_code")** | **$(lines_per "$total_if" "$total_code")** |"
