using System.Diagnostics.CodeAnalysis;

namespace AynThorManager.Domain.Compartilhado;

public readonly struct Result
{
    [MemberNotNullWhen(false, nameof(Error))]
    public bool IsSuccess { get; }

    public Erro? Error { get; }

    private Result(bool isSuccess, Erro? erro)
    {
        IsSuccess = isSuccess;
        Error = erro;
    }

    public static Result Success() => new(true, null);
    public static Result Failure(Erro erro) => new(false, erro);
}

public readonly struct Result<T>
{
    [MemberNotNullWhen(true, nameof(Value))]
    [MemberNotNullWhen(false, nameof(Error))]
    public bool IsSuccess { get; }

    public T? Value { get; }
    public Erro? Error { get; }

    private Result(bool isSuccess, T? value, Erro? erro)
    {
        IsSuccess = isSuccess;
        Value = value;
        Error = erro;
    }

    public static Result<T> Success(T value) => new(true, value, null);
    public static Result<T> Failure(Erro erro) => new(false, default, erro);
}
