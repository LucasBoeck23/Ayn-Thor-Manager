namespace AynThorManager.Domain.Dispositivo;

public sealed record ThorDevice(NumeroDeSerie Serial, TipoDeTransporte Transport, string Model);
