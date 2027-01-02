namespace AynThorManager.Desktop.ViewModels;

public sealed class MainViewModel(
    ConnectionViewModel connection,
    NetStatsViewModel netStats,
    StreamViewModel stream,
    TvSenderViewModel tvSender)
{
    public ConnectionViewModel Connection { get; } = connection;

    public NetStatsViewModel NetStats { get; } = netStats;

    public StreamViewModel Stream { get; } = stream;

    public TvSenderViewModel TvSender { get; } = tvSender;

    public Task InitializeAsync() => Connection.LoadSavedCredentialsAsync();

    public void Shutdown() => Stream.Stop();
}
