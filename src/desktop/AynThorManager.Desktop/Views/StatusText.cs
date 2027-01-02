using Avalonia;
using Avalonia.Controls;
using AynThorManager.Desktop.ViewModels;

namespace AynThorManager.Desktop.Views;

public sealed class StatusText : TextBlock
{
    public static readonly StyledProperty<StatusMessage> StatusProperty =
        AvaloniaProperty.Register<StatusText, StatusMessage>(nameof(Status));

    static StatusText() =>
        StatusProperty.Changed.AddClassHandler<StatusText>((text, e) => text.Show((StatusMessage)e.NewValue!));

    public StatusMessage Status
    {
        get => GetValue(StatusProperty);
        set => SetValue(StatusProperty, value);
    }

    protected override Type StyleKeyOverride => typeof(TextBlock);

    private void Show(StatusMessage status)
    {
        Text = status.Text;
        Foreground = ToneBrushes.For(status.Tone);
    }
}
