using AynThorManager.Core.Interfaces;

namespace AynThorManager.Infrastructure.Streaming;

public sealed class ScrcpyMirror : IScreenMirror
{
    private readonly ManagedProcess _process = new("scrcpy", "scrcpy", RealProcess.Start);

    public bool IsRunning => _process.IsRunning;

    public event Action? Exited
    {
        add => _process.Exited += value;
        remove => _process.Exited -= value;
    }

    public void Start(string arguments) => _process.Start(arguments);

    public void Stop() => _process.Stop();
}
