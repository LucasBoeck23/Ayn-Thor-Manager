namespace AynThorManager.Domain.Compartilhado;

public sealed record Erro(
    string Code,
    string Message,
    IReadOnlyDictionary<string, object>? Details = null);

public static class ErrorCodes
{
    public const string ReversePrerequisitesMissing = "REVERSE_PREREQUISITES_MISSING";
}
