# Ayn-Thor-Manager
Gerenciador do AYN Thor para PC

Interface desktop multiplataforma (Windows, Linux e macOS) construída com
[Avalonia UI](https://avaloniaui.net/). Conecta no AYN Thor via ADB sem fio,
navega pelos arquivos, instala o companion e espelha a tela com o scrcpy
embutido na própria janela.

## Requisitos

- [.NET SDK 10](https://dotnet.microsoft.com/)
- `adb` (android-tools)
- `scrcpy` (para espelhar a tela)

No Debian/Ubuntu:

```bash
sudo apt install adb scrcpy
```

## Rodar

Linux / macOS:

```bash
./run.sh
```

Windows (PowerShell):

```powershell
./run.ps1
```

Ou direto pelo SDK, em qualquer sistema:

```bash
dotnet run --project src/desktop/AynThorManager.Desktop
```

## Espelhamento de tela (scrcpy embutido)

A janela do scrcpy é reparentada para dentro do painel direito do app, dando o
mesmo comportamento em todas as plataformas:

- **Windows:** via `SetParent` (user32).
- **Linux:** via `XReparentWindow` (libX11). Em sessões Wayland funciona
  através do XWayland, então o `scrcpy` e o app compartilham o mesmo display X.

## Estrutura

- `AynThorManager.Core` — modelos, interfaces e validadores (puro .NET).
- `AynThorManager.Services` — conexão ADB, fila de comandos, arquivos.
- `AynThorManager.Infrastructure` — execução do `adb` via CliWrap.
- `AynThorManager.Desktop` — UI em Avalonia + embedding da tela por plataforma.

## Ver o Thor na TV

O app do Thor (`src/mobile`) envia a tela pelo hotspot para o app da TV:

- **Google TV / Android TV (TCL e outras):** `src/tv/android`. Ligue o modo desenvolvedor e a
  depuração de rede na TV e rode `./src/tv/android/deploy.sh <ip-da-tv>`.
- **Samsung (Tizen):** `src/tv/tizen`, com `./src/tv/tizen/deploy.sh <ip-da-tv>`.

Na TV Android, depois de ligar a depuração uma vez, o botão **Jogar na TV** do app do Thor instala o app,
liga o hotspot e leva a TV para ele, sem o PC.

O código comum ao Thor e à TV Android fica em `src/mobile/core`.
