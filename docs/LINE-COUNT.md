# Contagem de linhas e condicionais

Gerado por `scripts/count-lines.sh > docs/LINE-COUNT.md`. Ignora `bin/`, `obj/`, `build/` e `node_modules/`.

- **Bruto**: todas as linhas. **Codigo**: sem linhas em branco.
- **Condicionais**: palavras `if`, `else` e `elif` no codigo (`else if` conta um `else` e um `if`).
- **if/linha**: `if` dividido pelas linhas de codigo. **Linhas por if**: o inverso, mais facil de ler.

| Projeto | Arquivos | Bruto | Codigo | if | else | elif | Condicionais | if/linha | Linhas por if |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| src/desktop/AynThorManager.Desktop | 12 | 999 | 853 | 30 | 6 | 0 | 36 | 0,035 | 28 |
| src/desktop/AynThorManager.Services | 11 | 905 | 730 | 50 | 1 | 0 | 51 | 0,068 | 15 |
| src/desktop/AynThorManager.Infrastructure | 12 | 662 | 550 | 16 | 0 | 0 | 16 | 0,029 | 34 |
| src/desktop/AynThorManager.Core | 13 | 189 | 149 | 0 | 0 | 0 | 0 | 0,000 | - |
| tests/desktop/AynThorManager.Services.Tests | 12 | 1306 | 1037 | 3 | 0 | 0 | 3 | 0,003 | 346 |
| tests/desktop/AynThorManager.Infrastructure.Tests | 5 | 466 | 362 | 4 | 0 | 0 | 4 | 0,011 | 90 |
| src/mobile | 20 | 1623 | 1396 | 57 | 21 | 0 | 78 | 0,041 | 24 |
| tests/mobile | 9 | 1017 | 811 | 0 | 0 | 0 | 0 | 0,000 | - |
| src/tv/tizen | 8 | 1215 | 1088 | 73 | 7 | 0 | 80 | 0,067 | 15 |
| tests/tv/tizen | 2 | 222 | 174 | 0 | 0 | 0 | 0 | 0,000 | - |
| **TOTAL** | **104** | **8604** | **7150** | **233** | **35** | **0** | **268** | **0,033** | **31** |
