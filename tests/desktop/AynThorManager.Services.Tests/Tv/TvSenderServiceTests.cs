using AynThorManager.Services.Connection;
using AynThorManager.Services.Tests.Fakes;
using AynThorManager.Services.Tv;
using Microsoft.Extensions.Logging.Abstractions;
using static AynThorManager.Services.Tests.Fakes.AdbOutputs;

namespace AynThorManager.Services.Tests.Tv;

public class TvSenderServiceTests : IDisposable
{
    private const string Launch = "shell am start -n com.aynthor.tvsender/.ui.MainActivity";

    private readonly FakeAdb _adb = new();
    private readonly DeviceConnection _connection;
    private readonly TvSenderService _sender;
    private readonly List<string> _tempFiles = [];

    public TvSenderServiceTests()
    {
        _connection = new DeviceConnection(_adb, NullLogger<DeviceConnection>.Instance, pollInterval: TimeSpan.Zero);
        _sender = new TvSenderService(_connection, NullLogger<TvSenderService>.Instance);
    }

    public void Dispose() => _tempFiles.ForEach(File.Delete);

    private async Task ConnectWifi()
    {
        _adb.On($"connect {WifiSerial}", ConnectedTo(WifiSerial))
            .On("devices -l", Devices(WifiLine(WifiSerial)));
        Assert.True((await _connection.ConnectAsync(WifiSerial, default)).IsSuccess);
    }

    private string CreateApk()
    {
        var path = Path.Combine(Path.GetTempPath(), $"sender-{Guid.NewGuid():N}.apk");
        File.WriteAllBytes(path, [1, 2, 3]);
        _tempFiles.Add(path);
        return path;
    }

    private static string OnDevice(string arguments) => $"-s {WifiSerial} {arguments}";

    [Fact]
    public async Task Install_runs_adb_install_with_replace_and_grant_flags_and_a_quoted_path()
    {
        await ConnectWifi();
        var apk = CreateApk();
        _adb.On(OnDevice($"install -r -g \"{apk}\""), stdout: "Performing Streamed Install\nSuccess\n")
            .On(OnDevice("shell pm grant com.aynthor.tvsender android.permission.WRITE_SECURE_SETTINGS"));

        var result = await _sender.InstallAsync(apk, default);

        Assert.True(result.IsSuccess);
        Assert.Equal(1, _adb.CountOf(OnDevice($"install -r -g \"{apk}\"")));
    }

    [Fact]
    public async Task Install_lets_the_sender_change_the_lid_setting_and_still_succeeds_if_that_fails()
    {
        await ConnectWifi();
        var apk = CreateApk();
        var grant = OnDevice("shell pm grant com.aynthor.tvsender android.permission.WRITE_SECURE_SETTINGS");
        _adb.On(OnDevice($"install -r -g \"{apk}\""), stdout: "Success\n")
            .On(grant, stderr: "Security exception", exitCode: 1);

        var result = await _sender.InstallAsync(apk, default);

        Assert.True(result.IsSuccess);
        Assert.Equal(1, _adb.CountOf(grant));
    }

    [Fact]
    public async Task Install_fails_without_touching_adb_when_the_apk_does_not_exist()
    {
        await ConnectWifi();
        var calls = _adb.Calls.Count;

        var result = await _sender.InstallAsync("/nao/existe/sender.apk", default);

        Assert.False(result.IsSuccess);
        Assert.Equal("TV_APK_NOT_FOUND", result.Error!.Code);
        Assert.Equal(calls, _adb.Calls.Count);
    }

    [Fact]
    public async Task Install_fails_without_touching_adb_when_no_path_was_found()
    {
        var result = await _sender.InstallAsync(string.Empty, default);

        Assert.Equal("TV_APK_NOT_FOUND", result.Error!.Code);
        Assert.Empty(_adb.Calls);
    }

    [Fact]
    public async Task Install_fails_with_the_first_error_line_when_adb_reports_a_failure()
    {
        await ConnectWifi();
        var apk = CreateApk();
        _adb.On(OnDevice($"install -r -g \"{apk}\""),
            stderr: "adb: failed to install x.apk: Failure [INSTALL_FAILED_OLDER_SDK]\nsegunda linha\n", exitCode: 1);

        var result = await _sender.InstallAsync(apk, default);

        Assert.Equal("TV_SENDER_INSTALL_FAILED", result.Error!.Code);
        Assert.Contains("INSTALL_FAILED_OLDER_SDK", result.Error.Message);
        Assert.DoesNotContain("segunda linha", result.Error.Message);
    }

    [Fact]
    public async Task Install_fails_when_adb_exits_zero_but_never_prints_success()
    {
        await ConnectWifi();
        var apk = CreateApk();
        _adb.On(OnDevice($"install -r -g \"{apk}\""), stdout: "algo estranho\n");

        var result = await _sender.InstallAsync(apk, default);

        Assert.Equal("TV_SENDER_INSTALL_FAILED", result.Error!.Code);
    }

    [Fact]
    public async Task Install_fails_when_the_thor_is_disconnected()
    {
        var result = await _sender.InstallAsync(CreateApk(), default);

        Assert.Equal("TV_SENDER_INSTALL_FAILED", result.Error!.Code);
        Assert.Empty(_adb.Calls);
    }

    [Fact]
    public async Task Launch_opens_the_main_activity_without_extra_flags()
    {
        await ConnectWifi();
        _adb.On(OnDevice(Launch), stdout: "Starting: Intent { cmp=com.aynthor.tvsender/.ui.MainActivity }\n");

        var result = await _sender.LaunchAsync(default);

        Assert.True(result.IsSuccess);
        Assert.Equal(1, _adb.CountOf(OnDevice(Launch)));
    }

    [Fact]
    public async Task Launch_fails_cleanly_when_the_command_exits_non_zero()
    {
        await ConnectWifi();
        _adb.On(OnDevice(Launch), stderr: "Error type 3", exitCode: 1);

        var result = await _sender.LaunchAsync(default);

        Assert.Equal("TV_SENDER_START_FAILED", result.Error!.Code);
    }

    [Fact]
    public async Task Launch_fails_when_the_thor_is_disconnected()
    {
        var result = await _sender.LaunchAsync(default);

        Assert.Equal("TV_SENDER_START_FAILED", result.Error!.Code);
        Assert.Empty(_adb.Calls);
    }
}
