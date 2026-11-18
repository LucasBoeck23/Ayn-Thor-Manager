using System.Diagnostics;

namespace AynThorManager.Infrastructure.Streaming;

internal sealed class ManagedProcess(string executable, string displayName, Func<ProcessStartInfo, IHostProcess?> launcher)
{
    private readonly object _lock = new();
    private IHostProcess? _process;

    public event Action? Exited;

    public bool IsRunning
    {
        get { lock (_lock) return _process is { HasExited: false }; }
    }

    public void Start(string arguments)
    {
        lock (_lock)
        {
            if (_process is { HasExited: false })
                return;

            var process = launcher(new ProcessStartInfo
            {
                FileName = executable,
                Arguments = arguments,
                UseShellExecute = false,
                CreateNoWindow = true,
            }) ?? throw new InvalidOperationException($"Não foi possível iniciar o {displayName}.");

            process.EnableRaisingEvents = true;
            process.Exited += OnProcessExited;
            _process = process;
        }
    }

    public void Stop()
    {
        IHostProcess? process;
        lock (_lock)
        {
            process = _process;
            _process = null;
        }

        if (process is null)
            return;

        try
        {
            process.Exited -= OnProcessExited;
            if (!process.HasExited)
                process.Kill(true);
        }
        catch (InvalidOperationException) { }
        finally
        {
            process.Dispose();
        }
    }

    private void OnProcessExited(object? sender, EventArgs e) => Exited?.Invoke();
}

internal interface IHostProcess : IDisposable
{
    bool HasExited { get; }
    bool EnableRaisingEvents { get; set; }
    event EventHandler Exited;
    void Kill(bool entireProcessTree);
}

internal sealed class RealProcess(Process process) : IHostProcess
{
    private readonly Process _process = process;

    public static IHostProcess? Start(ProcessStartInfo startInfo)
    {
        var process = Process.Start(startInfo);
        return process is null ? null : new RealProcess(process);
    }

    public bool HasExited => _process.HasExited;

    public bool EnableRaisingEvents
    {
        get => _process.EnableRaisingEvents;
        set => _process.EnableRaisingEvents = value;
    }

    public event EventHandler Exited
    {
        add => _process.Exited += value;
        remove => _process.Exited -= value;
    }

    public void Kill(bool entireProcessTree) => _process.Kill(entireProcessTree);

    public void Dispose() => _process.Dispose();
}
