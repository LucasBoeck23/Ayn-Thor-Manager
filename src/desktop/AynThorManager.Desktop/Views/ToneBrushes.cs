using Avalonia.Data.Converters;
using Avalonia.Media;
using AynThorManager.Desktop.ViewModels;

namespace AynThorManager.Desktop.Views;

public static class ToneBrushes
{
    private static readonly IBrush NeutralBrush = SolidColorBrush.Parse("#78909c");
    private static readonly IBrush AccentBrush = SolidColorBrush.Parse("#00d4ff");
    private static readonly IBrush SuccessBrush = SolidColorBrush.Parse("#00e676");
    private static readonly IBrush DangerBrush = SolidColorBrush.Parse("#ff5252");

    public static readonly IValueConverter Converter = new FuncValueConverter<Tone, IBrush?>(tone => For(tone));

    public static IBrush For(Tone tone) => tone switch
    {
        Tone.Accent => AccentBrush,
        Tone.Success => SuccessBrush,
        Tone.Danger => DangerBrush,
        _ => NeutralBrush,
    };
}
