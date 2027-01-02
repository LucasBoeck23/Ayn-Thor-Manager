using System.Diagnostics;
using System.Text.RegularExpressions;
using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using Microsoft.Extensions.Logging;

namespace AynThorManager.Services.Telemetry;

public sealed partial class NetworkMonitor(
    DeviceConnection device,
    ILogger<NetworkMonitor> logger)
{
    internal const int MeasurementsPerWifiRead = 5;

    private static readonly TimeSpan PingTimeout = TimeSpan.FromSeconds(2);

    private string? _wifiSerial;
    private (int? Rssi, int? Freq) _lastWifi;
    private int _measurementsUntilWifiRead;

    public async Task<NetworkSample?> MeasureAsync(CancellationToken ct = default)
    {
        var latency = await PingAsync(ct);
        if (latency is null)
            return null;

        var (rssi, freq) = await ReadWifiOccasionallyAsync(ct);
        return new NetworkSample(latency.Value, rssi, freq);
    }

    public async Task<int?> SampleJitterAsync(int samples, CancellationToken ct = default)
    {
        var latencies = new List<int>(samples);
        for (var i = 0; i < samples; i++)
        {
            var latency = await PingAsync(ct);
            if (latency is not null)
                latencies.Add(latency.Value);
        }

        return latencies.Count < 2 ? null : latencies.Max() - latencies.Min();
    }

    private async Task<int?> PingAsync(CancellationToken ct)
    {
        var sw = Stopwatch.StartNew();
        var ping = await device.RunCheckedAsync("shell echo ok", PingTimeout, ct);
        sw.Stop();
        return ping.IsSuccess ? (int)sw.ElapsedMilliseconds : null;
    }

    private async Task<(int? Rssi, int? Freq)> ReadWifiOccasionallyAsync(CancellationToken ct)
    {
        var serial = device.Current?.Serial.Valor;
        if (serial == _wifiSerial && _measurementsUntilWifiRead > 0)
        {
            _measurementsUntilWifiRead--;
            return _lastWifi;
        }

        _lastWifi = await ReadWifiAsync(ct);
        _wifiSerial = serial;
        _measurementsUntilWifiRead = _lastWifi == (null, null) ? 0 : MeasurementsPerWifiRead - 1;
        return _lastWifi;
    }

    private async Task<(int? Rssi, int? Freq)> ReadWifiAsync(CancellationToken ct)
    {
        var wifi = await device.RunAsync("shell dumpsys wifi | grep -m1 \"rssi=\"", PingTimeout, ct);
        if (!wifi.IsSuccess)
            return (null, null);

        var output = wifi.Value.StandardOutput;

        int? freq = FrequencyRegex().Match(output) is { Success: true } f
            ? int.Parse(f.Groups[1].Value)
            : null;

        int? rssi = RssiRegex().Match(output) is { Success: true } r
            ? int.Parse(r.Groups[1].Value)
            : null;

        return (rssi, freq);
    }

    [GeneratedRegex(@"f=(\d+)")]
    private static partial Regex FrequencyRegex();

    [GeneratedRegex(@"rssi=(-?\d+)")]
    private static partial Regex RssiRegex();
}
