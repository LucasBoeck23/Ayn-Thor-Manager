using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using Microsoft.Extensions.Logging;

namespace AynThorManager.Services.Tv;

public sealed class TvSenderService(DeviceConnection device, ILogger<TvSenderService> logger)
{
    public const string Package = "com.aynthor.tvsender";

    private const string LaunchArgs = "shell am start -n com.aynthor.tvsender/.ui.MainActivity";
    private const string GrantLidSettingArgs = "shell pm grant com.aynthor.tvsender android.permission.WRITE_SECURE_SETTINGS";

    private static readonly TimeSpan LaunchTimeout = TimeSpan.FromSeconds(10);
    private static readonly TimeSpan InstallTimeout = TimeSpan.FromSeconds(120);

    public async Task<Result> InstallAsync(string apkPath, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(apkPath) || !File.Exists(apkPath))
            return Failure("TV_APK_NOT_FOUND",
                "O APK do emissor não foi encontrado. Compile-o em src/mobile (gradlew assembleRelease).");

        var result = await device.RunCheckedAsync($"install -r -g \"{apkPath}\"", InstallTimeout, ct, expectedOutput: "Success");
        if (!result.IsSuccess)
        {
            logger.LogWarning("TV sender install failed: {Error}", result.Error!.Message);
            return Failure("TV_SENDER_INSTALL_FAILED", $"A instalação do emissor falhou: {result.Error.Message}");
        }

        var grant = await device.RunCheckedAsync(GrantLidSettingArgs, LaunchTimeout, ct);
        if (!grant.IsSuccess)
            logger.LogWarning("Could not let the TV sender keep the Thor awake with the lid closed: {Error}", grant.Error!.Message);

        logger.LogInformation("TV sender installed on Thor");
        return Result.Success();
    }

    public async Task<Result> LaunchAsync(CancellationToken ct)
    {
        var result = await device.RunCheckedAsync(LaunchArgs, LaunchTimeout, ct);
        if (!result.IsSuccess)
        {
            logger.LogWarning("TV sender launch failed: {Error}", result.Error!.Message);
            return Failure("TV_SENDER_START_FAILED", $"Não foi possível abrir o emissor no Thor: {result.Error.Message}");
        }

        return Result.Success();
    }



    private static Result Failure(string code, string message) => Result.Failure(new Error(code, message));
}
