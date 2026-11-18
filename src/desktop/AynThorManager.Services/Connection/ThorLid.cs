namespace AynThorManager.Services.Connection;

public sealed class ThorLid(DeviceConnection device)
{
    private const string Setting = "lid_behavior";
    private const int StaysAwakeWhenClosed = 0;
    private static readonly TimeSpan Timeout = TimeSpan.FromSeconds(5);

    private int? _before;

    public async Task KeepAwakeWhenClosedAsync(CancellationToken ct)
    {
        var current = await device.RunCheckedAsync($"shell settings get global {Setting}", Timeout, ct);
        if (!current.IsSuccess
            || !int.TryParse(current.Value!.StandardOutput.Trim(), out var value)
            || value == StaysAwakeWhenClosed)
            return;

        var changed = await device.RunCheckedAsync($"shell settings put global {Setting} {StaysAwakeWhenClosed}", Timeout, ct);
        if (changed.IsSuccess)
            _before = value;
    }

    public Task RestoreAsync()
    {
        if (_before is not { } value)
            return Task.CompletedTask;

        _before = null;
        return device.RunAsync($"shell settings put global {Setting} {value}", Timeout, CancellationToken.None);
    }
}
