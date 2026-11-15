using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using Microsoft.Extensions.Logging;

namespace AynThorManager.Services.Tv;

public sealed class TvSenderService(DeviceConnection device, ILogger<TvSenderService> logger)
{
    public const string Package = "com.aynthor.tvsender";

    private const string LaunchArgs = "shell am start -n com.aynthor.tvsender/.ui.MainActivity";

    private static readonly TimeSpan LaunchTimeout = TimeSpan.FromSeconds(10);
    private static readonly TimeSpan InstallTimeout = TimeSpan.FromSeconds(120);

    public async Task<Result> InstallAsync(string apkPath, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(apkPath) || !File.Exists(apkPath))
            return Failure("TV_APK_NOT_FOUND",
                "O APK do emissor não foi encontrado. Compile-o em android/ThorTvSender (gradlew assembleRelease).");

        var result = await device.RunAsync($"install -r -g \"{apkPath}\"", InstallTimeout, ct);

        if (!result.IsSuccess)
            return Failure("TV_SENDER_INSTALL_FAILED",
                $"Não foi possível instalar o emissor no Thor: {result.Error!.Message}");

        var output = result.Value!;
        if (!output.Success || !output.StandardOutput.Contains("Success", StringComparison.OrdinalIgnoreCase))
        {
            logger.LogWarning("TV sender install failed (exit {Exit}): {Out} {Err}",
                output.ExitCode, output.StandardOutput, output.StandardError);
            return Failure("TV_SENDER_INSTALL_FAILED",
                $"A instalação do emissor falhou: {FirstLine(output.StandardError, output.StandardOutput)}");
        }

        logger.LogInformation("TV sender installed on Thor");
        return Result.Success();
    }

    public async Task<Result> LaunchAsync(CancellationToken ct)
    {
        var result = await device.RunAsync(LaunchArgs, LaunchTimeout, ct);

        if (!result.IsSuccess)
            return Failure("TV_SENDER_START_FAILED",
                $"Não foi possível abrir o emissor no Thor. {result.Error!.Message}");

        if (!result.Value!.Success)
        {
            logger.LogWarning("TV sender launch failed (exit {Exit}): {Err}",
                result.Value.ExitCode, result.Value.StandardError);
            return Failure("TV_SENDER_START_FAILED", "Não foi possível abrir o emissor no Thor.");
        }

        return Result.Success();
    }

    private static string FirstLine(string primary, string fallback)
    {
        var text = string.IsNullOrWhiteSpace(primary) ? fallback : primary;
        return text.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .FirstOrDefault() ?? "erro desconhecido";
    }

    private static Result Failure(string code, string message) => Result.Failure(new Error(code, message));
}
