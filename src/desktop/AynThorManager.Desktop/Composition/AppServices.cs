using AynThorManager.Core.Interfaces;
using AynThorManager.Desktop.ViewModels;
using AynThorManager.Infrastructure.Adb;
using AynThorManager.Infrastructure.Network;
using AynThorManager.Infrastructure.Settings;
using AynThorManager.Infrastructure.Streaming;
using AynThorManager.Infrastructure.Tv;
using AynThorManager.Services.Adb;
using AynThorManager.Services.Connection;
using AynThorManager.Services.Streaming;
using AynThorManager.Services.Telemetry;
using AynThorManager.Services.Tv;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;

namespace AynThorManager.Desktop.Composition;

public static class AppServices
{
    public static async Task<ServiceProvider> BuildAsync()
    {
        var adbPath = await Task.Run(() => AdbLocator.ResolveAsync(AdbLocator.DefaultCandidates()));

        return new ServiceCollection()
            .AddSingleton(Options.Create(new AdbOptions { AdbPath = adbPath }))
            .AddSingleton(typeof(ILogger<>), typeof(NullLogger<>))
            .AddSingleton<IAdbCommandExecutor, AdbCommandExecutor>()
            .AddSingleton<ICommandQueue, CommandQueue>()
            .AddSingleton<IWifiConnection, WifiConnectionService>()
            .AddSingleton<IScreenMirror, ScrcpyMirror>()
            .AddSingleton<ISunshinePrerequisites, SunshinePrerequisites>()
            .AddSingleton<IGameStreamHost, SunshineHost>()
            .AddSingleton<ISecretStore, SecretToolStore>()
            .AddSingleton<SenderApkLocator>()
            .AddSingleton<DeviceConnection>()
            .AddSingleton<DirectConnectionService>()
            .AddSingleton<NetworkMonitor>()
            .AddSingleton<MoonlightClient>()
            .AddSingleton<StreamingService>()
            .AddSingleton<ReverseStreamingService>()
            .AddSingleton<TvSenderService>()
            .AddSingleton<ConnectionViewModel>()
            .AddSingleton<NetStatsViewModel>()
            .AddSingleton<StreamViewModel>()
            .AddSingleton<TvSenderViewModel>()
            .AddSingleton<MainViewModel>()
            .BuildServiceProvider();
    }
}
