using AynThorManager.Domain.Dispositivo;
using AynThorManager.Domain.Compartilhado;
using AynThorManager.Core.Interfaces;
using AynThorManager.Core.Models;
using Microsoft.Extensions.Logging;

namespace AynThorManager.Services.Connection;

public sealed class DeviceConnection(
    ICommandQueue queue,
    ILogger<DeviceConnection> logger,
    TimeSpan? pollInterval = null)
{
    private const int DefaultAdbPort = 5555;
    private const int ReadyPollAttempts = 6;
    private static readonly TimeSpan QuickTimeout = TimeSpan.FromSeconds(5);
    private static readonly TimeSpan ConnectTimeout = TimeSpan.FromSeconds(10);
    private readonly TimeSpan _pollInterval = pollInterval ?? TimeSpan.FromMilliseconds(500);

    private readonly SessaoDoDispositivo _sessao = new();

    public ThorDevice? Current => _sessao.Atual;

    public bool IsConnected => _sessao.EstaConectado;

    public event Action<ThorDevice?>? StateChanged
    {
        add => _sessao.Mudou += value;
        remove => _sessao.Mudou -= value;
    }

    private async Task<IReadOnlyList<AdbDeviceEntry>> ListDevicesAsync(CancellationToken ct)
    {
        var result = await RawAsync("devices -l", QuickTimeout, ct);
        return result.IsSuccess ? AdbOutputParser.ParseDevices(result.Value.StandardOutput) : [];
    }

    public async Task<Result<ThorDevice>> PrepareUsbTcpipAsync(CancellationToken ct)
    {
        var usb = (await ListDevicesAsync(ct))
            .FirstOrDefault(d => d.Transport == TipoDeTransporte.Usb);
            
        return usb switch
        {
            null => Fail("USB_NOT_FOUND",
                "Nenhum Thor encontrado via USB. Conecte o cabo e ative a Depuração USB no Thor."),
            { State: "unauthorized" } => Fail("UNAUTHORIZED",
                "Aceite o pedido de Depuração USB na tela do Thor e tente de novo."),
            { IsReady: false } => Fail("USB_NOT_READY",
                $"O Thor via USB não está pronto (estado: {usb.State})."),
            _ => await SwitchToTcpipAsync(usb, ct),
        };
    }
    private async Task<Result<ThorDevice>> SwitchToTcpipAsync(AdbDeviceEntry usb, CancellationToken ct)
    {
        var tcpip = RequireSuccess(await RawAsync($"-s {usb.Serial} tcpip {DefaultAdbPort}", QuickTimeout, ct), null);
        if (!tcpip.IsSuccess)
            return Fail("TCPIP_FAILED", $"Não foi possível preparar o modo sem fio: {tcpip.Error.Message}");
        logger.LogInformation("Thor {Serial} switched to tcpip:{Port}", usb.Serial, DefaultAdbPort);
        return Result<ThorDevice>.Success(new ThorDevice(new NumeroDeSerie(usb.Serial), TipoDeTransporte.Usb, usb.Model?.Replace('_', ' ') ?? "Android"));
    }
    public async Task<Result<ThorDevice>> ConnectAsync(string target, CancellationToken ct)
    {
        var connect = await RawAsync($"connect {target}", ConnectTimeout, ct);
        if (!connect.IsSuccess)
            return Fail("CONNECTION_FAILED", $"Não foi possível conectar em {target}.");

        var connectResult = connect.Value;
        if (IsExecutorTimeout(connectResult))
            return Fail("TIMEOUT", $"O Thor não respondeu em {target}. Confira se ele está na mesma rede e com a tela ligada.");

        var output = $"{connectResult.StandardOutput} {connectResult.StandardError}".Trim();
        if (output.Contains("cannot connect", StringComparison.OrdinalIgnoreCase)
            || output.Contains("failed to connect", StringComparison.OrdinalIgnoreCase))
            return Fail("CONNECTION_FAILED", $"Não foi possível conectar em {target}: {output}");

        var entry = await FindEntryAsync(target, ct);
        for (var attempt = 1; !IsSettled(entry) && attempt < ReadyPollAttempts; attempt++)
        {
            await Task.Delay(_pollInterval, ct);
            entry = await FindEntryAsync(target, ct);
        }

        if (entry is { IsReady: true })
            return Adopt(entry);

        if (entry is { State: "unauthorized" })
            return Fail("UNAUTHORIZED", "O Thor recusou a conexão. Aceite o pedido de depuração na tela do Thor e tente de novo.");

        return Fail("CONNECTION_FAILED", $"Não foi possível conectar ao Thor em {target}. Verifique se ele está na mesma rede e tente de novo.");
    }

    private async Task<AdbDeviceEntry?> FindEntryAsync(string target, CancellationToken ct) =>
        PickForSerial(await ListDevicesAsync(ct), target);

    private static bool IsSettled(AdbDeviceEntry? entry) =>
        entry is { IsReady: true } or { State: "unauthorized" };

    public async Task<Result<CommandResult>> RunAsync(string arguments, TimeSpan timeout, CancellationToken ct)
    {
        var device = Current;
        if (device is null)
            return Result<CommandResult>.Failure(new Erro("DEVICE_NOT_CONNECTED", "O Thor não está conectado."));

        var result = await RawAsync($"-s {device.Serial} {arguments}", timeout, ct);

        if (result.IsSuccess && AdbOutputParser.IsDeviceLost(result.Value.StandardError))
        {
            logger.LogWarning("Device {Serial} lost: {Error}", device.Serial, result.Value.StandardError.Trim());
            ClearIfCurrent(device);
            return Result<CommandResult>.Failure(new Erro("DEVICE_LOST", "A conexão com o Thor caiu."));
        }

        return result;
    }

    public async Task<Result<CommandResult>> RunCheckedAsync(
        string arguments, TimeSpan timeout, CancellationToken ct, string? expectedOutput = null) =>
        RequireSuccess(await RunAsync(arguments, timeout, ct), expectedOutput);

    private static Result<CommandResult> RequireSuccess(Result<CommandResult> result, string? expectedOutput)
    {
        if (!result.IsSuccess)
            return result;

        var output = result.Value;
        var succeeded = output.Success
            && (expectedOutput is null || output.StandardOutput.Contains(expectedOutput, StringComparison.OrdinalIgnoreCase));
        return succeeded
            ? result
            : Result<CommandResult>.Failure(new Erro("COMMAND_FAILED", FirstLine(output.StandardError, output.StandardOutput)));
    }

    private static string FirstLine(string primary, string fallback)
    {
        var text = string.IsNullOrWhiteSpace(primary) ? fallback : primary;
        return text.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .FirstOrDefault() ?? "erro desconhecido";
    }

    private static bool IsExecutorTimeout(CommandResult result) =>
        result.ExitCode == -1 && result.StandardError.StartsWith("Command timed out", StringComparison.Ordinal);

    private Task<Result<CommandResult>> RawAsync(string arguments, TimeSpan timeout, CancellationToken ct) =>
        queue.EnqueueAsync(new AdbCommand(arguments, timeout, arguments), ct);

    private static AdbDeviceEntry? PickForSerial(IReadOnlyList<AdbDeviceEntry> devices, string serial) =>
        devices
            .Where(d => d.Serial == serial)
            .OrderBy(StatePriority)
            .FirstOrDefault();

    private static int StatePriority(AdbDeviceEntry entry) => entry switch
    {
        { IsReady: true } => 0,
        { State: "unauthorized" } => 1,
        _ => 2,
    };

    private Result<ThorDevice> Adopt(AdbDeviceEntry entry)
    {
        var device = new ThorDevice(new NumeroDeSerie(entry.Serial), entry.Transport, entry.Model?.Replace('_', ' ') ?? "Android");
        logger.LogInformation("Using device {Serial} ({Transport}, {Model})", device.Serial, device.Transport, device.Model);
        SetCurrent(device);
        return Result<ThorDevice>.Success(device);
    }

    private void SetCurrent(ThorDevice device) => _sessao.Conectar(device);

    private void ClearIfCurrent(ThorDevice device) => _sessao.Perder(device);

    private static Result<ThorDevice> Fail(string code, string message) => Result<ThorDevice>.Failure(new Erro(code, message));
}
