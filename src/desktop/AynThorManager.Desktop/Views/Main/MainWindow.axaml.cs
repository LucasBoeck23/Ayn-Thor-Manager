using Avalonia.Controls;
using AynThorManager.Desktop.ViewModels;

namespace AynThorManager.Desktop.Views.Main;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
        Opened += (_, _) => Activate();
        Closing += (_, _) => (DataContext as MainViewModel)?.Shutdown();
    }
}
