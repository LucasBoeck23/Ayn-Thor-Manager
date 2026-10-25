# Contagem de linhas do projeto

Gerado por `scripts/count-lines.sh` (conta `.cs` + `.axaml` em `src/`, ignora `bin/`/`obj/`).

- **BRUTO** = todas as linhas (igual `wc -l`)
- **SO-CODIGO** = sem linhas em branco (nao ha comentarios no projeto)

## Resumo por solution

| Solution | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| Desktop | 11 | 966 | 820 |
| Services | 9 | 827 | 668 |
| Infrastructure | 10 | 699 | 587 |
| Core | 14 | 248 | 195 |
| **TOTAL** | **44** | **2740** | **2270** |

---

## AynThorManager.Desktop — 966 / 820 (11 arquivos)

| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Views/Main/MainWindow.ReverseStreaming.cs | 257 | 213 |
| Views/Main/MainWindow.axaml | 178 | 159 |
| Views/Main/MainWindow.axaml.cs | 90 | 73 |
| Views/Main/MainWindow.DirectConnect.cs | 81 | 70 |
| Views/Main/MainWindow.Streaming.cs | 79 | 62 |
| App.axaml | 79 | 72 |
| Composition/AppServices.cs | 70 | 61 |
| Views/Main/MainWindow.NetStats.cs | 55 | 46 |
| Views/Main/MainWindow.Connection.cs | 41 | 35 |
| App.axaml.cs | 20 | 16 |
| Program.cs | 16 | 13 |

## AynThorManager.Services — 827 / 668 (9 arquivos)

| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Streaming/ReverseStreamingService.cs | 231 | 192 |
| Connection/DeviceConnection.cs | 183 | 144 |
| Connection/DirectConnectionService.cs | 104 | 83 |
| Streaming/StreamingService.cs | 81 | 66 |
| Telemetry/NetworkMonitor.cs | 74 | 58 |
| Streaming/MoonlightClient.cs | 64 | 51 |
| Connection/AdbOutputParser.cs | 41 | 32 |
| Adb/CommandQueue.cs | 40 | 35 |
| Connection/ThorDevice.cs | 9 | 7 |

## AynThorManager.Infrastructure — 699 / 587 (10 arquivos)

| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Streaming/SunshineHost.cs | 153 | 126 |
| Network/WifiConnectionService.cs | 99 | 81 |
| Adb/AdbCommandExecutor.cs | 89 | 76 |
| Streaming/ScrcpyMirror.cs | 85 | 71 |
| Streaming/SunshinePrerequisites.cs | 79 | 66 |
| Settings/SecretToolStore.cs | 65 | 58 |
| Adb/AdbLocator.cs | 63 | 53 |
| Processes/ProcessRunner.cs | 46 | 39 |
| Settings/UserPaths.cs | 14 | 12 |
| Adb/AdbOptions.cs | 6 | 5 |

## AynThorManager.Core — 248 / 195 (14 arquivos)

| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Validators/IpAddressValidator.cs | 59 | 46 |
| Models/Result.cs | 33 | 27 |
| Models/ReverseStreamModels.cs | 30 | 26 |
| Helpers/AdbErrorParser.cs | 30 | 24 |
| Models/AdbModels.cs | 13 | 11 |
| Interfaces/IScreenMirror.cs | 12 | 8 |
| Interfaces/IGameStreamHost.cs | 12 | 8 |
| Interfaces/ISecretStore.cs | 10 | 7 |
| Interfaces/IAdbCommandExecutor.cs | 10 | 7 |
| Models/NetworkSample.cs | 9 | 8 |
| Interfaces/IWifiConnection.cs | 8 | 6 |
| Interfaces/ISunshinePrerequisites.cs | 8 | 6 |
| Interfaces/ICommandQueue.cs | 8 | 6 |
| Models/Error.cs | 6 | 5 |
