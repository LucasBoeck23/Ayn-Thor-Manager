using Avalonia.Threading;

namespace AynThorManager.Desktop.ViewModels;

internal static class UiThread
{
    public static Action Marshal(Action handler) =>
        () => Dispatcher.UIThread.Post(handler);

    public static Action<T> Marshal<T>(Action<T> handler) =>
        value => Dispatcher.UIThread.Post(() => handler(value));
}
