namespace AynThorManager.Domain.Dispositivo;

public sealed class SessaoDoDispositivo
{
    private readonly object _trava = new();

    private ThorDevice? _atual;

    public ThorDevice? Atual
    {
        get
        {
            lock (_trava)
                return _atual;
        }
    }

    public bool EstaConectado
    {
        get
        {
            lock (_trava)
                return _atual is not null;
        }
    }

    public event Action<ThorDevice?>? Mudou;

    public void Conectar(ThorDevice dispositivo)
    {
        lock (_trava)
        {
            if (_atual == dispositivo)
                return;
            _atual = dispositivo;
        }

        Mudou?.Invoke(dispositivo);
    }

    public void Perder(ThorDevice dispositivo)
    {
        lock (_trava)
        {
            if (_atual != dispositivo)
                return;
            _atual = null;
        }

        Mudou?.Invoke(null);
    }
}
