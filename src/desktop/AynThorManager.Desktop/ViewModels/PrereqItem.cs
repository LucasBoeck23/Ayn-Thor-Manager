using CommunityToolkit.Mvvm.Input;

namespace AynThorManager.Desktop.ViewModels;

public sealed partial class PrereqItem(string name, string? guidance, string? url)
{
    public string Name { get; } = name;

    public string? Guidance { get; } = guidance;

    public bool HasUrl => !string.IsNullOrWhiteSpace(url);

    [RelayCommand]
    private void OpenLink() => UrlLauncher.Open(url!);
}
