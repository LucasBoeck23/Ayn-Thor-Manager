using System.Diagnostics;
using System.Net.Sockets;
using AynThorManager.Core.Interfaces;

namespace AynThorManager.Infrastructure.Streaming;

public sealed class SunshineHost : IGameStreamHost
{
    private const int WebUiPort = 47990;

    private readonly ManagedProcess _process;
    private readonly Func<bool> _isHostUp;

    public SunshineHost() : this(RealProcess.Start, IsWebUiListening)
    {
    }

    internal SunshineHost(Func<ProcessStartInfo, IHostProcess?> launcher)
        : this(launcher, IsWebUiListening)
    {
    }

    internal SunshineHost(Func<ProcessStartInfo, IHostProcess?> launcher, Func<bool> isHostUp)
    {
        _process = new ManagedProcess("sunshine", "Sunshine", launcher);
        _isHostUp = isHostUp;
        _process.Exited += OnProcessExited;
    }

    public bool IsRunning => _process.IsRunning || _isHostUp();

    public event Action? Exited;

    public void Start(string arguments) => _process.Start(arguments);

    public void Stop() => _process.Stop();

    private void OnProcessExited()
    {
        if (!_isHostUp())
            Exited?.Invoke();
    }

    private static bool IsWebUiListening()
    {
        try
        {
            using var client = new TcpClient();
            var connect = client.ConnectAsync("127.0.0.1", WebUiPort);
            return connect.Wait(TimeSpan.FromMilliseconds(300)) && client.Connected;
        }
        catch
        {
            return false;
        }
    }
}
