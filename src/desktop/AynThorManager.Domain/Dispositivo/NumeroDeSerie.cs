namespace AynThorManager.Domain.Dispositivo;

public sealed record NumeroDeSerie
{
    public NumeroDeSerie(string valor)
    {
        if (string.IsNullOrWhiteSpace(valor))
            throw new ArgumentException("O número de série não pode ser vazio.", nameof(valor));
        Valor = valor;
    }

    public string Valor { get; }

    public override string ToString() => Valor;
}
