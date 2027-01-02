using AynThorManager.Domain.Compartilhado;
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

        var install = await RunOrFailAsync(
            $"install -r -g \"{apkPath}\"", InstallTimeout, "TV_SENDER_INSTALL_FAILED",
            "A instalação do emissor falhou", ct, expectedOutput: "Success");
        if (!install.IsSuccess)
            return install;

        var grant = await device.RunCheckedAsync(GrantLidSettingArgs, LaunchTimeout, ct);
        if (!grant.IsSuccess)
            logger.LogWarning("Could not let the TV sender keep the Thor awake with the lid closed: {Error}", grant.Error.Message);

        logger.LogInformation("TV sender installed on Thor");
        return Result.Success();
    }

    public Task<Result> LaunchAsync(CancellationToken ct) =>
        RunOrFailAsync(LaunchArgs, LaunchTimeout, "TV_SENDER_START_FAILED",
            "Não foi possível abrir o emissor no Thor", ct);

    private async Task<Result> RunOrFailAsync(
        string arguments, TimeSpan timeout, string code, string failureMessage,
        CancellationToken ct, string? expectedOutput = null)
    {
        var result = await device.RunCheckedAsync(arguments, timeout, ct, expectedOutput);
        if (result.IsSuccess)
            return Result.Success();

        logger.LogWarning("{Code}: {Error}", code, result.Error.Message);
        return Failure(code, $"{failureMessage}: {result.Error.Message}");
    }

    private static Result Failure(string code, string message) => Result.Failure(new Erro(code, message));
}
