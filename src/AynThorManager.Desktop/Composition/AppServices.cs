using AynThorManager.Core.Interfaces;
using AynThorManager.Infrastructure.Adb;
using AynThorManager.Infrastructure.Network;
using AynThorManager.Infrastructure.Streaming;
using AynThorManager.Infrastructure.Settings;
using AynThorManager.Infrastructure.Tv;
using AynThorManager.Services.Adb;
using AynThorManager.Services.Connection;
using AynThorManager.Services.Streaming;
using AynThorManager.Services.Telemetry;
using AynThorManager.Services.Tv;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Options;

namespace AynThorManager.Desktop.Composition;

public sealed class AppServices
{
    public DeviceConnection Device { get; }
    public DirectConnectionService DirectConnection { get; }
    public NetworkMonitor NetworkMonitor { get; }
    public StreamingService Streaming { get; }
    public ReverseStreamingService ReverseStreaming { get; }
    public ISecretStore Secrets { get; }
    public TvSenderService TvSender { get; }
    public SenderApkLocator SenderApk { get; }

    private AppServices(
        DeviceConnection device,
        DirectConnectionService directConnection,
        NetworkMonitor networkMonitor,
        StreamingService streaming,
        ReverseStreamingService reverseStreaming,
        ISecretStore secrets,
        TvSenderService tvSender,
        SenderApkLocator senderApk)
    {
        Device = device;
        DirectConnection = directConnection;
        NetworkMonitor = networkMonitor;
        Streaming = streaming;
        ReverseStreaming = reverseStreaming;
        Secrets = secrets;
        TvSender = tvSender;
        SenderApk = senderApk;
    }

    public static async Task<AppServices> CreateAsync()
    {
        var adbPath = await Task.Run(() => AdbLocator.ResolveAsync(AdbLocator.DefaultCandidates()));
        var options = Options.Create(new AdbOptions { AdbPath = adbPath });

        var executor = new AdbCommandExecutor(options, NullLogger<AdbCommandExecutor>.Instance);
        var queue = new CommandQueue(executor, NullLogger<CommandQueue>.Instance);
        var device = new DeviceConnection(queue, NullLogger<DeviceConnection>.Instance);

        var directConnection = new DirectConnectionService(
            device, new WifiConnectionService(), NullLogger<DirectConnectionService>.Instance);
        var networkMonitor = new NetworkMonitor(device, NullLogger<NetworkMonitor>.Instance);
        var streaming = new StreamingService(
            device, new ScrcpyMirror(), networkMonitor, NullLogger<StreamingService>.Instance);

        var moonlight = new MoonlightClient(device, NullLogger<MoonlightClient>.Instance);
        var reverseStreaming = new ReverseStreamingService(
            device,
            streaming,
            new SunshinePrerequisites(),
            moonlight,
            new SunshineHost(),
            NullLogger<ReverseStreamingService>.Instance);

        var secrets = new SecretToolStore();
        var tvSender = new TvSenderService(device, NullLogger<TvSenderService>.Instance);
        var senderApk = new SenderApkLocator();

        return new AppServices(
            device, directConnection, networkMonitor, streaming, reverseStreaming,
            secrets, tvSender, senderApk);
    }
}
