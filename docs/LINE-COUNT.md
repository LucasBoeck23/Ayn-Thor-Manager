# Contagem de linhas do projeto
Conta `.cs` e `.axaml` (desktop), `.kt` (mobile) e `.js`, `.html`, `.cc` e `.sh` (TV) versionados, ignorando `bin/`, `obj/` e `build/`. O `scripts/count-lines.sh` gera a parte do desktop.
- **BRUTO** = todas as linhas (igual `wc -l`)
- **SO-CODIGO** = sem linhas em branco (nao ha comentarios no projeto)

## Resumo por plataforma
| Plataforma | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| src/desktop | 47 | 2908 | 2409 |
| tests/desktop | 16 | 1737 | 1372 |
| src/mobile (codigo e testes) | 28 | 2730 | 2275 |
| src/tv/tizen e tests/tv/tizen | 9 | 1724 | 1536 |
| **TOTAL** | **100** | **9099** | **7592** |

## Desktop (`src/desktop`)
| Projeto | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| AynThorManager.Desktop | 12 | 1036 | 881 |
| AynThorManager.Services | 10 | 894 | 720 |
| AynThorManager.Infrastructure | 11 | 730 | 613 |
| AynThorManager.Core | 14 | 248 | 195 |
| **TOTAL** | **47** | **2908** | **2409** |

## Testes do desktop (`tests/desktop`)
| Projeto | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| AynThorManager.Services.Tests | 11 | 1271 | 1010 |
| AynThorManager.Infrastructure.Tests | 5 | 466 | 362 |
| **TOTAL** | **16** | **1737** | **1372** |

## Mobile (`src/mobile`)
| Parte | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| src/mobile, codigo | 19 | 1646 | 1412 |
| src/mobile, testes | 9 | 1084 | 863 |
| **TOTAL** | **28** | **2730** | **2275** |

## TV (`src/tv/tizen`)
| Parte | Arquivos | Bruto | So-codigo |
|---|---:|---:|---:|
| src/tv/tizen, codigo | 7 | 1470 | 1334 |
| tests/tv/tizen | 2 | 254 | 202 |
| **TOTAL** | **9** | **1724** | **1536** |

---

## AynThorManager.Desktop — 1036 / 881 (12 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Views/Main/MainWindow.ReverseStreaming.cs | 257 | 213 |
| Views/Main/MainWindow.axaml | 189 | 169 |
| Views/Main/MainWindow.axaml.cs | 96 | 79 |
| Views/Main/MainWindow.DirectConnect.cs | 81 | 70 |
| Composition/AppServices.cs | 80 | 71 |
| App.axaml | 79 | 72 |
| Views/Main/MainWindow.Streaming.cs | 79 | 62 |
| Views/Main/MainWindow.NetStats.cs | 55 | 46 |
| Views/Main/MainWindow.TvSender.cs | 43 | 35 |
| Views/Main/MainWindow.Connection.cs | 41 | 35 |
| App.axaml.cs | 20 | 16 |
| Program.cs | 16 | 13 |

## AynThorManager.Services — 894 / 720 (10 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Streaming/ReverseStreamingService.cs | 231 | 192 |
| Connection/DeviceConnection.cs | 183 | 144 |
| Connection/DirectConnectionService.cs | 104 | 83 |
| Streaming/StreamingService.cs | 81 | 66 |
| Telemetry/NetworkMonitor.cs | 74 | 58 |
| Tv/TvSenderService.cs | 67 | 52 |
| Streaming/MoonlightClient.cs | 64 | 51 |
| Connection/AdbOutputParser.cs | 41 | 32 |
| Adb/CommandQueue.cs | 40 | 35 |
| Connection/ThorDevice.cs | 9 | 7 |

## AynThorManager.Infrastructure — 730 / 613 (11 arquivos)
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
| Tv/SenderApkLocator.cs | 31 | 26 |
| Settings/UserPaths.cs | 14 | 12 |
| Adb/AdbOptions.cs | 6 | 5 |

## AynThorManager.Core — 248 / 195 (14 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Validators/IpAddressValidator.cs | 59 | 46 |
| Models/Result.cs | 33 | 27 |
| Helpers/AdbErrorParser.cs | 30 | 24 |
| Models/ReverseStreamModels.cs | 30 | 26 |
| Models/AdbModels.cs | 13 | 11 |
| Interfaces/IGameStreamHost.cs | 12 | 8 |
| Interfaces/IScreenMirror.cs | 12 | 8 |
| Interfaces/IAdbCommandExecutor.cs | 10 | 7 |
| Interfaces/ISecretStore.cs | 10 | 7 |
| Models/NetworkSample.cs | 9 | 8 |
| Interfaces/ICommandQueue.cs | 8 | 6 |
| Interfaces/ISunshinePrerequisites.cs | 8 | 6 |
| Interfaces/IWifiConnection.cs | 8 | 6 |
| Models/Error.cs | 6 | 5 |

## AynThorManager.Services.Tests — 1271 / 1010 (11 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Streaming/ReverseStreamingServiceTests.cs | 337 | 268 |
| Connection/WifiConnectTests.cs | 286 | 223 |
| Tv/TvSenderServiceTests.cs | 145 | 113 |
| Connection/WifiSessionTests.cs | 123 | 99 |
| Streaming/MoonlightClientTests.cs | 115 | 92 |
| Connection/AdbOutputParserTests.cs | 68 | 58 |
| Fakes/FakeSunshinePrerequisites.cs | 49 | 42 |
| Fakes/FakeAdb.cs | 44 | 33 |
| Fakes/AdbOutputs.cs | 37 | 30 |
| Fakes/FakeGameStreamHost.cs | 36 | 28 |
| Fakes/FakeScreenMirror.cs | 31 | 24 |

## AynThorManager.Infrastructure.Tests — 466 / 362 (5 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| Streaming/SunshineHostTests.cs | 179 | 141 |
| Streaming/SunshinePrerequisitesTests.cs | 144 | 111 |
| Settings/SecretToolStoreTests.cs | 61 | 46 |
| Tv/SenderApkLocatorTests.cs | 51 | 40 |
| Streaming/FakeHostProcess.cs | 31 | 24 |

## src/mobile, codigo — 1646 / 1412 (19 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| service/MirrorService.kt | 330 | 289 |
| net/StreamServer.kt | 288 | 249 |
| ui/MainActivity.kt | 171 | 150 |
| capture/ScreenEncoder.kt | 165 | 145 |
| net/ClientFeed.kt | 117 | 97 |
| net/WebSocketProtocol.kt | 92 | 81 |
| capture/GameAudioCapture.kt | 62 | 54 |
| net/HttpRequest.kt | 59 | 52 |
| capture/PcmAudioStreamer.kt | 56 | 47 |
| state/MirrorState.kt | 49 | 40 |
| net/StreamMessage.kt | 47 | 36 |
| capture/EncoderProfiles.kt | 41 | 32 |
| capture/AudioClock.kt | 33 | 28 |
| service/WifiClientCheck.kt | 31 | 27 |
| net/NetworkAddresses.kt | 29 | 23 |
| video/VideoSize.kt | 26 | 22 |
| net/KeyFrameThrottle.kt | 22 | 18 |
| net/ViewerReport.kt | 20 | 17 |
| net/TvControl.kt | 8 | 5 |

## src/mobile, testes — 1084 / 863 (9 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| net/StreamServerTest.kt | 380 | 301 |
| net/MessagesAndUtilitiesTest.kt | 185 | 151 |
| net/ClientFeedTest.kt | 175 | 136 |
| net/ClientFeedAudioTest.kt | 86 | 68 |
| net/WebSocketProtocolTest.kt | 83 | 66 |
| capture/AudioClockTest.kt | 52 | 42 |
| capture/EncoderProfilesTest.kt | 52 | 44 |
| net/ViewerReportTest.kt | 40 | 31 |
| net/KeyFrameThrottleTest.kt | 31 | 24 |

## src/tv/tizen, codigo — 1470 / 1334 (7 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| web/app.js | 630 | 583 |
| wasm/thor_player.cc | 332 | 295 |
| web/receiver.js | 277 | 251 |
| web/protocol.js | 132 | 118 |
| deploy.sh | 46 | 40 |
| build.sh | 29 | 23 |
| web/index.html | 24 | 24 |

## tests/tv/tizen — 254 / 202 (2 arquivos)
| Arquivo | Bruto | So-codigo |
|---|---:|---:|
| receiver.test.js | 203 | 163 |
| protocol.test.js | 51 | 39 |
