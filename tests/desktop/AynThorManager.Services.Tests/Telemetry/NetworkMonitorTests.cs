using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using AynThorManager.Services.Telemetry;
using AynThorManager.Services.Tests.Fakes;
using Microsoft.Extensions.Logging.Abstractions;
using static AynThorManager.Services.Tests.Fakes.AdbOutputs;

namespace AynThorManager.Services.Tests.Telemetry;

public class NetworkMonitorTests
{
    private const string Ping = $"-s {WifiSerial} shell echo ok";
    private const string ReadWifi = $"-s {WifiSerial} shell dumpsys wifi | grep -m1 \"rssi=\"";

    private readonly FakeAdb _adb = new();
    private readonly DeviceConnection _connection;
    private readonly NetworkMonitor _monitor;

    public NetworkMonitorTests()
    {
        _connection = new DeviceConnection(_adb, NullLogger<DeviceConnection>.Instance, pollInterval: TimeSpan.Zero);
        _monitor = new NetworkMonitor(_connection, NullLogger<NetworkMonitor>.Instance);
        _adb.On($"connect {WifiSerial}", ConnectedTo(WifiSerial))
            .On("devices -l", Devices(WifiLine(WifiSerial)))
            .On(Ping, "ok");
    }

    [Fact]
    public async Task Wifi_details_are_read_once_per_window_and_reused_in_between()
    {
        _adb.On(ReadWifi, "rssi=-55 f=2437");
        await _connection.ConnectAsync(WifiSerial, default);

        var samples = await MeasureAsync(NetworkMonitor.MeasurementsPerWifiRead);

        Assert.Equal(1, _adb.CountOf(ReadWifi));
        Assert.Equal(NetworkMonitor.MeasurementsPerWifiRead, _adb.CountOf(Ping));
        Assert.All(samples, sample => Assert.Equal((-55, 2437), (sample!.RssiDbm, sample.FrequencyMhz)));

        await _monitor.MeasureAsync();

        Assert.Equal(2, _adb.CountOf(ReadWifi));
    }

    [Fact]
    public async Task A_failed_wifi_read_is_retried_on_the_next_measurement()
    {
        _adb.On(ReadWifi, exitCode: 1).On(ReadWifi, "rssi=-60 f=5180");
        await _connection.ConnectAsync(WifiSerial, default);

        var samples = await MeasureAsync(2);

        Assert.Null(samples[0]!.RssiDbm);
        Assert.Equal(-60, samples[1]!.RssiDbm);
    }

    private async Task<List<NetworkSample?>> MeasureAsync(int count)
    {
        var samples = new List<NetworkSample?>();
        for (var i = 0; i < count; i++)
            samples.Add(await _monitor.MeasureAsync());
        return samples;
    }
}
