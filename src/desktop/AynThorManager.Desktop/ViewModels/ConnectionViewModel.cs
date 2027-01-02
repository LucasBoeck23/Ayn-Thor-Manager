using AynThorManager.Domain.Dispositivo;
using AynThorManager.Domain.Compartilhado;
using AynThorManager.Core.Interfaces;
using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace AynThorManager.Desktop.ViewModels;

public sealed partial class ConnectionViewModel : ObservableObject
{
    private const string HotspotSsidKey = "hotspot-ssid";
    private const string HotspotPasswordKey = "hotspot-password";

    private readonly DirectConnectionService _direct;
    private readonly ISecretStore _secrets;

    [ObservableProperty]
    private string _ssid = "";

    [ObservableProperty]
    private string _password = "";

    [ObservableProperty]
    private StatusMessage _deviceStatus = StatusMessage.Danger("Desconectado");

    [ObservableProperty]
    private string? _directMessage;

    [ObservableProperty]
    private string _connectionMessage = "";

    [ObservableProperty]
    private bool _isDirectActive;

    [ObservableProperty]
    private bool _canRetry;

    public ConnectionViewModel(
        DeviceConnection device, DirectConnectionService direct, ISecretStore secrets)
    {
        _direct = direct;
        _secrets = secrets;
        device.StateChanged += UiThread.Marshal<ThorDevice?>(ShowDevice);
        direct.Progress += UiThread.Marshal<string>(message => DirectMessage = message);
    }

    public async Task LoadSavedCredentialsAsync()
    {
        Ssid = await _secrets.GetAsync(HotspotSsidKey) ?? "";
        Password = await _secrets.GetAsync(HotspotPasswordKey) ?? "";
    }

    [RelayCommand]
    private async Task ConnectAsync()
    {
        var result = await _direct.ConnectAsync(Ssid, Password, default);
        if (!_direct.IsActive)
            return;

        await SaveCredentialsAsync();
        IsDirectActive = true;
        ShowDiscoverResult(result);
    }

    [RelayCommand]
    private async Task RetryAsync() =>
        ShowDiscoverResult(await _direct.DiscoverAndConnectAsync(default));

    [RelayCommand]
    private Task PrepareUsbAsync() => _direct.PrepareUsbAsync(default);

    [RelayCommand]
    private async Task StopAsync()
    {
        await _direct.StopAsync(default);
        IsDirectActive = false;
        CanRetry = false;
    }

    private void ShowDevice(ThorDevice? device) =>
        DeviceStatus = device is null
            ? StatusMessage.Danger("Desconectado")
            : StatusMessage.Success($"Conectado ({device.Model})");

    private void ShowDiscoverResult(Result<ThorDevice> result)
    {
        CanRetry = !result.IsSuccess;
        if (result.IsSuccess)
            ConnectionMessage = "Conectado!";
    }

    private async Task SaveCredentialsAsync()
    {
        await _secrets.SetAsync(HotspotSsidKey, Ssid.Trim());
        if (string.IsNullOrWhiteSpace(Password))
            await _secrets.DeleteAsync(HotspotPasswordKey);
        else
            await _secrets.SetAsync(HotspotPasswordKey, Password.Trim());
    }
}
