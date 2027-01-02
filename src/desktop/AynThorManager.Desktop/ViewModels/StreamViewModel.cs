using AynThorManager.Domain.Dispositivo;
using AynThorManager.Domain.Compartilhado;
using AynThorManager.Core.Models;
using AynThorManager.Services.Connection;
using AynThorManager.Services.Streaming;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace AynThorManager.Desktop.ViewModels;

public enum StreamDirection
{
    ThorToPc,
    PcToThor,
}

public sealed partial class StreamViewModel : ObservableObject
{
    private const string SunshineWebUiUrl = "https://localhost:47990";
    private const string ForwardActiveText = "Ativo (janela do scrcpy)";
    private const string ReverseActiveText = "Ativo (PC no Thor via Moonlight)";
    private static readonly StatusMessage Idle = StatusMessage.Neutral("Inativo");

    private readonly DeviceConnection _device;
    private readonly StreamingService _forward;
    private readonly ReverseStreamingService _reverse;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsThorToPc), nameof(IsPcToThor), nameof(StartLabel), nameof(StartTip), nameof(ShowSunshineLink))]
    [NotifyCanExecuteChangedFor(nameof(StartCommand))]
    private StreamDirection _direction = StreamDirection.ThorToPc;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowSunshineLink))]
    [NotifyCanExecuteChangedFor(nameof(StartCommand))]
    private bool _isActive;

    [ObservableProperty]
    private StatusMessage _status = Idle;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(ShowPrerequisites))]
    private IReadOnlyList<PrereqItem> _blockers = [];

    [ObservableProperty]
    private string? _warning;

    public StreamViewModel(
        DeviceConnection device, StreamingService forward, ReverseStreamingService reverse)
    {
        _device = device;
        _forward = forward;
        _reverse = reverse;
        device.StateChanged += UiThread.Marshal<ThorDevice?>(_ => OnDeviceChanged());
        forward.Exited += UiThread.Marshal(OnScrcpyExited);
        reverse.StateChanged += UiThread.Marshal<ReverseStreamStatus>(OnReverseStateChanged);
    }

    public bool IsThorToPc => Direction == StreamDirection.ThorToPc;

    public bool IsPcToThor => Direction == StreamDirection.PcToThor;

    public bool ShowSunshineLink => IsActive && IsPcToThor;

    public bool ShowPrerequisites => Blockers.Count > 0;

    public string StartLabel => IsPcToThor ? "Usar PC no Thor" : "Espelhar Tela";

    public string? StartTip =>
        IsPcToThor && !_device.IsConnected ? "Conecte o Thor para usar o PC no Thor." : null;

    private bool CanStart => !IsActive && StartTip is null;

    [RelayCommand]
    private void SelectDirection(StreamDirection direction) => Direction = direction;

    partial void OnDirectionChanged(StreamDirection value)
    {
        if (IsActive)
        {
            Stop();
            return;
        }

        Status = Idle;
        if (IsPcToThor)
            _ = RefreshPrerequisitesAsync();
        else
            ClearPrerequisites();
    }

    [RelayCommand(CanExecute = nameof(CanStart))]
    private Task StartAsync() => IsPcToThor ? StartReverseAsync() : StartForwardAsync();

    [RelayCommand]
    public void Stop()
    {
        _forward.Stop();
        _reverse.Stop();
        IsActive = false;
        Status = Idle;
        Warning = null;
    }

    [RelayCommand]
    private void OpenSunshineWebUi() => UrlLauncher.Open(SunshineWebUiUrl);

    private async Task StartForwardAsync()
    {
        if (_reverse.IsRunning)
            _reverse.Stop();

        Status = StatusMessage.Neutral("Medindo a rede...");
        var result = await _forward.StartAsync(default);

        if (result.IsSuccess)
            Activate(ForwardActiveText);
        else
            Status = StatusMessage.Danger(result.Error.Message);
    }

    private async Task StartReverseAsync()
    {
        Status = StatusMessage.Neutral("Verificando pré-requisitos...");
        var result = await _reverse.StartAsync();

        if (result.IsSuccess)
            Activate(ReverseActiveText);
        else if (result.Error.Code == ErrorCodes.ReversePrerequisitesMissing)
            await ShowMissingPrerequisitesAsync();
        else
            Status = StatusMessage.Danger(result.Error.Message);
    }

    private async Task ShowMissingPrerequisitesAsync()
    {
        await RefreshPrerequisitesAsync();
        Status = StatusMessage.Danger("Pré-requisitos pendentes");
    }

    private async Task RefreshPrerequisitesAsync()
    {
        var checks = await _reverse.CheckPrerequisitesAsync(default);
        if (!IsPcToThor)
            return;

        var missing = checks.Where(p => !p.Ok).ToList();
        Blockers = [.. missing.Where(p => p.IsBlocking).Select(p => new PrereqItem(p.Name, p.Guidance, p.Url))];
        Warning = WarningText(missing.Where(p => !p.IsBlocking));
    }

    private void ClearPrerequisites()
    {
        Blockers = [];
        Warning = null;
    }

    private static string? WarningText(IEnumerable<Prerequisite> warnings)
    {
        var lines = warnings.Select(p => string.IsNullOrWhiteSpace(p.Guidance) ? p.Name : p.Guidance).ToList();
        return lines.Count == 0 ? null : string.Join("\n\n", lines);
    }

    private void Activate(string statusText)
    {
        IsActive = true;
        Status = StatusMessage.Success(statusText);
    }

    private void OnReverseStateChanged(ReverseStreamStatus state)
    {
        if (state.State == ReverseStreamState.Active)
        {
            Activate(ReverseActiveText);
            return;
        }

        IsActive = false;
        Status = state.State == ReverseStreamState.Error
            ? StatusMessage.Danger(state.Reason ?? "Erro no streaming reverso.")
            : StatusMessage.Neutral(state.Reason ?? "Inativo");
    }

    private void OnScrcpyExited()
    {
        if (IsActive && !_reverse.IsRunning)
            Stop();
    }

    private void OnDeviceChanged()
    {
        OnPropertyChanged(nameof(StartTip));
        StartCommand.NotifyCanExecuteChanged();
    }
}
