using System.Text.Json;
using System.Text.Json.Serialization;

namespace Clairbox.Core.Catalog;

public enum CatalogError
{
    SignatureMissing,
    SignatureInvalid,
    Malformed,
    Invalid,
    Expired,
    Rollback,
}

public sealed class CatalogException : Exception
{
    public CatalogException(CatalogError error, string? detail = null)
        : base(detail is null ? $"Catalog rejected: {error}" : $"Catalog rejected: {error}: {detail}") => Error = error;

    public CatalogException()
    {
    }

    public CatalogException(string message)
        : base(message)
    {
    }

    public CatalogException(string message, Exception innerException)
        : base(message, innerException)
    {
    }

    public CatalogError Error { get; }
}

/// <summary>A catalog that passed every check.</summary>
public sealed record LoadedCatalog(CatalogDocument Document, bool IsSigned, string TrustedComment);

/// <summary>Checks signature, format, content rules, expiry and version (no going back) before a catalog is used.</summary>
public static class CatalogLoader
{
    public static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        AllowTrailingCommas = false,
        ReadCommentHandling = JsonCommentHandling.Disallow,
        WriteIndented = true,
    };

    /// <param name="json">The catalog bytes, exactly as signed.</param>
    /// <param name="signature">The minisign signature file, or null.</param>
    /// <param name="key">The trusted public key, or null when none is configured yet.</param>
    /// <param name="allowUnsigned">Preview builds only: accept a catalog without a valid signature.</param>
    /// <param name="lastSeenVersion">Highest catalog version already accepted on this PC.</param>
    /// <param name="now">Current time.</param>
    public static LoadedCatalog Load(
        byte[] json,
        string? signature,
        Minisign.PublicKey? key,
        bool allowUnsigned,
        int lastSeenVersion,
        DateTimeOffset now)
    {
        var signed = false;
        var comment = string.Empty;
        if (signature is not null && key is not null)
        {
            signed = Minisign.Verify(json, signature, key, out comment);
            if (!signed && !allowUnsigned)
            {
                throw new CatalogException(CatalogError.SignatureInvalid);
            }
        }
        else if (!allowUnsigned)
        {
            throw new CatalogException(CatalogError.SignatureMissing);
        }

        CatalogDocument? document;
        try
        {
            document = JsonSerializer.Deserialize<CatalogDocument>(json, JsonOptions);
        }
        catch (JsonException ex)
        {
            throw new CatalogException(CatalogError.Malformed, ex.Message);
        }

        if (document is null)
        {
            throw new CatalogException(CatalogError.Malformed);
        }

        var errors = CatalogValidator.Validate(document);
        if (errors.Count > 0)
        {
            throw new CatalogException(CatalogError.Invalid, string.Join(" ", errors));
        }

        if (document.Expires <= now)
        {
            throw new CatalogException(CatalogError.Expired);
        }

        if (document.Version < lastSeenVersion)
        {
            throw new CatalogException(CatalogError.Rollback);
        }

        return new LoadedCatalog(document, signed, comment);
    }
}
