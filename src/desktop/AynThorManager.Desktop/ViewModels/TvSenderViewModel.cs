using AynThorManager.Infrastructure.Tv;
using AynThorManager.Services.Tv;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace AynThorManager.Desktop.ViewModels;

public sealed partial class TvSenderViewModel(TvSenderService tvSender, SenderApkLocator senderApk)
    : ObservableObject
{
    [ObservableProperty]
    private StatusMessage _status = StatusMessage.Neutral("");

    [RelayCommand]
    private async Task InstallAsync()
    {
        Status = StatusMessage.Neutral("Instalando o app no Thor...");

        var result = await tvSender.InstallAsync(senderApk.Find() ?? "", default);
        if (result.IsSuccess)
            result = await tvSender.LaunchAsync(default);

        Status = result.IsSuccess
            ? StatusMessage.Success("App instalado no Thor. Ligue o hotspot e abra o app Thor TV na TV.")
            : StatusMessage.Danger(result.Error.Message);
    }
}
