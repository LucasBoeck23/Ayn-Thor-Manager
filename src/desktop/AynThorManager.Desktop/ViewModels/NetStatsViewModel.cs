using AynThorManager.Domain.Dispositivo;
using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using AynThorManager.Services.Telemetry;
using CommunityToolkit.Mvvm.ComponentModel;

namespace AynThorManager.Desktop.ViewModels;

public sealed partial class NetStatsViewModel : ObservableObject
{
    private static readonly TimeSpan SampleInterval = TimeSpan.FromSeconds(2);
    private static readonly StatusMessage Placeholder = StatusMessage.Accent("--");

    private readonly NetworkMonitor _monitor;
    private CancellationTokenSource? _sampling;

    [ObservableProperty]
    private bool _isVisible;

    [ObservableProperty]
    private StatusMessage _ping = Placeholder;

    [ObservableProperty]
    private string _band = Placeholder.Text;

    [ObservableProperty]
    private StatusMessage _frequency = Placeholder;

    [ObservableProperty]
    private StatusMessage _signal = Placeholder;

    public NetStatsViewModel(DeviceConnection device, NetworkMonitor monitor)
    {
        _monitor = monitor;
        device.StateChanged += UiThread.Marshal<ThorDevice?>(OnDeviceChanged);
    }

    private void OnDeviceChanged(ThorDevice? device)
    {
        _sampling?.Cancel();
        IsVisible = device is not null;
        if (device is null)
            return;

        _sampling = new CancellationTokenSource();
        _ = SampleUntilCancelledAsync(_sampling.Token);
    }

    private async Task SampleUntilCancelledAsync(CancellationToken ct)
    {
        using var timer = new PeriodicTimer(SampleInterval);
        try
        {
            do
            {
                Show(await _monitor.MeasureAsync(ct));
            }
            while (await timer.WaitForNextTickAsync(ct));
        }
        catch (OperationCanceledException)
        {
        }
    }

    private void Show(NetworkSample? sample)
    {
        if (sample is null)
            return;

        Ping = new($"{sample.LatencyMs}", ToneFor(sample.LatencyMs < 50, sample.LatencyMs < 150));
        Band = sample.LatencyMs switch { < 30 => "Otima", < 80 => "Boa", < 200 => "Media", _ => "Ruim" };

        if (sample.FrequencyMhz is not null)
            Frequency = new(sample.Is5GHz ? "5GHz" : "2.4GHz", sample.Is5GHz ? Tone.Success : Tone.Accent);

        if (sample.RssiDbm is { } rssi)
            Signal = new($"{SignalQuality(rssi)} ({rssi}dBm)", ToneFor(rssi > -60, rssi > -70));
    }

    private static string SignalQuality(int rssi) =>
        rssi switch { > -50 => "Excelente", > -60 => "Bom", > -70 => "Ok", _ => "Fraco" };

    private static Tone ToneFor(bool good, bool acceptable) =>
        good ? Tone.Success : acceptable ? Tone.Accent : Tone.Danger;
}
