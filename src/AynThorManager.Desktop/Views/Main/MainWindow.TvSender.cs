using Avalonia.Interactivity;
using Avalonia.Media;

namespace AynThorManager.Desktop;

public partial class MainWindow
{
    private void BtnTvInstallSender_Click(object? sender, RoutedEventArgs e) => _ = InstallTvSenderAsync();

    private async Task InstallTvSenderAsync()
    {
        if (!_device.IsConnected)
        {
            ShowTvMessage("Conecte o Thor primeiro.", DangerBrush);
            return;
        }

        BtnTvInstallSender.IsEnabled = false;
        ShowTvMessage("Instalando o app no Thor...", SecondaryBrush);

        var installed = await _tvSender.InstallAsync(_senderApk.Find() ?? string.Empty, default);
        if (!installed.IsSuccess)
        {
            BtnTvInstallSender.IsEnabled = true;
            ShowTvMessage(installed.Error!.Message, DangerBrush);
            return;
        }

        var opened = await _tvSender.LaunchAsync(default);
        BtnTvInstallSender.IsEnabled = true;

        if (opened.IsSuccess)
            ShowTvMessage("App instalado no Thor. Ligue o hotspot e abra no navegador da TV o endereço mostrado no app.", SuccessBrush);
        else
            ShowTvMessage(opened.Error!.Message, DangerBrush);
    }

    private void ShowTvMessage(string message, IBrush brush)
    {
        TvMessage.Text = message;
        TvMessage.Foreground = brush;
    }
}
