using Avalonia;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Markup.Xaml;
using AynThorManager.Desktop.Composition;
using AynThorManager.Desktop.ViewModels;
using AynThorManager.Desktop.Views.Main;
using Microsoft.Extensions.DependencyInjection;

namespace AynThorManager.Desktop;

public partial class App : Application
{
    public override void Initialize() => AvaloniaXamlLoader.Load(this);

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
        {
            var window = new MainWindow();
            desktop.MainWindow = window;
            _ = AttachViewModelAsync(window);
        }

        base.OnFrameworkInitializationCompleted();
    }

    private static async Task AttachViewModelAsync(MainWindow window)
    {
        var services = await AppServices.BuildAsync();
        var viewModel = services.GetRequiredService<MainViewModel>();
        window.DataContext = viewModel;
        await viewModel.InitializeAsync();
    }
}
