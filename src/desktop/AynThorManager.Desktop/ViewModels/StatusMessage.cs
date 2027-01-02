namespace AynThorManager.Desktop.ViewModels;

public enum Tone
{
    Neutral,
    Accent,
    Success,
    Danger,
}

public readonly record struct StatusMessage(string Text, Tone Tone)
{
    public static StatusMessage Neutral(string text) => new(text, Tone.Neutral);

    public static StatusMessage Accent(string text) => new(text, Tone.Accent);

    public static StatusMessage Success(string text) => new(text, Tone.Success);

    public static StatusMessage Danger(string text) => new(text, Tone.Danger);
}
