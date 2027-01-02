using AynThorManager.Domain.Compartilhado;
using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using Microsoft.Extensions.Logging;

namespace AynThorManager.Services.Streaming;

public sealed class MoonlightClient(
    DeviceConnection device,
    ILogger<MoonlightClient> logger)
{
    public const string Package = "com.limelight";

    private const string LaunchArgs =
        "shell monkey -p com.limelight -c android.intent.category.LAUNCHER 1";

    private static readonly TimeSpan CheckTimeout = TimeSpan.FromSeconds(5);
    private static readonly TimeSpan LaunchTimeout = TimeSpan.FromSeconds(10);

    public async Task<bool> IsInstalledAsync(CancellationToken ct)
    {
        var result = await device.RunCheckedAsync($"shell pm list packages {Package}", CheckTimeout, ct, expectedOutput: $"package:{Package}");
        var installed = result.IsSuccess;

        logger.LogInformation("Moonlight ({Package}) installed on Thor: {Installed}", Package, installed);
        return installed;
    }

    public async Task<Result> LaunchAsync(CancellationToken ct)
    {
        logger.LogInformation("Opening Moonlight ({Package}) on Thor", Package);

        var result = await device.RunCheckedAsync(LaunchArgs, LaunchTimeout, ct);
        if (!result.IsSuccess)
        {
            logger.LogWarning("Could not open Moonlight: {Error}", result.Error.Message);
            return Result.Failure(new Erro("MOONLIGHT_LAUNCH_FAILED",
                $"Não foi possível abrir o Moonlight no Thor: {result.Error.Message}"));
        }

        logger.LogInformation("Moonlight ({Package}) opened on Thor", Package);
        return Result.Success();
    }
}
