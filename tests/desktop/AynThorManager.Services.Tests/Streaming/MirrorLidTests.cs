using AynThorManager.Services.Connection;
using AynThorManager.Services.Streaming;
using AynThorManager.Services.Telemetry;
using AynThorManager.Services.Tests.Fakes;
using Microsoft.Extensions.Logging.Abstractions;
using static AynThorManager.Services.Tests.Fakes.AdbOutputs;

namespace AynThorManager.Services.Tests.Streaming;

public class MirrorLidTests
{
    private static readonly string GetLid = $"-s {WifiSerial} shell settings get global lid_behavior";
    private static readonly string LidAwake = $"-s {WifiSerial} shell settings put global lid_behavior 0";
    private static readonly string LidSleep = $"-s {WifiSerial} shell settings put global lid_behavior 1";

    private readonly FakeAdb _adb = new();
    private readonly FakeScreenMirror _mirror = new();
    private readonly DeviceConnection _connection;
    private readonly StreamingService _streaming;

    public MirrorLidTests()
    {
        _connection = new DeviceConnection(_adb, NullLogger<DeviceConnection>.Instance, pollInterval: TimeSpan.Zero);
        var monitor = new NetworkMonitor(_connection, NullLogger<NetworkMonitor>.Instance);
        _streaming = new StreamingService(_connection, _mirror, monitor, NullLogger<StreamingService>.Instance);
    }

    private async Task ConnectWithLid(string current)
    {
        _adb.On($"connect {WifiSerial}", ConnectedTo(WifiSerial))
            .On("devices -l", Devices(WifiLine(WifiSerial)))
            .On($"-s {WifiSerial} shell echo ok", stdout: "ok\n")
            .On(GetLid, stdout: current + "\n")
            .On(LidAwake)
            .On(LidSleep);
        Assert.True((await _connection.ConnectAsync(WifiSerial, default)).IsSuccess);
    }

    [Fact]
    public async Task Mirroring_keeps_the_thor_awake_with_the_lid_closed_and_stopping_restores_it()
    {
        await ConnectWithLid("1");

        Assert.True((await _streaming.StartAsync(default)).IsSuccess);
        Assert.Equal(1, _adb.CountOf(LidAwake));

        _streaming.Stop();
        Assert.Equal(1, _adb.CountOf(LidSleep));
    }

    [Fact]
    public async Task Closing_the_scrcpy_window_also_restores_the_lid()
    {
        await ConnectWithLid("1");
        await _streaming.StartAsync(default);

        _mirror.RaiseExited();

        Assert.Equal(1, _adb.CountOf(LidSleep));
    }

    [Fact]
    public async Task A_lid_already_kept_awake_by_someone_else_is_left_alone()
    {
        await ConnectWithLid("0");

        await _streaming.StartAsync(default);
        _streaming.Stop();

        Assert.Equal(0, _adb.CountOf(LidAwake));
        Assert.Equal(0, _adb.CountOf(LidSleep));
    }

    [Fact]
    public async Task The_lid_is_restored_only_once()
    {
        await ConnectWithLid("1");
        await _streaming.StartAsync(default);

        _streaming.Stop();
        _mirror.RaiseExited();

        Assert.Equal(1, _adb.CountOf(LidSleep));
    }
}
