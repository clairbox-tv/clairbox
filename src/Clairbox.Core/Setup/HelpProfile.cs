using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using Clairbox.Core.Catalog;

namespace Clairbox.Core.Setup;

/// <summary>
/// What the wizard's choices look like in a help profile: a pack (or recipes picked by hand), a home screen, a player
/// and a DNS. Only catalog ids, never a command, an address or a free text.
/// </summary>
/// <param name="Pack">The chosen pack, or null for recipes picked by hand.</param>
/// <param name="Recipes">The recipes picked by hand (only when <paramref name="Pack"/> is null).</param>
/// <param name="Home">A new home screen, or null to keep the original one only.</param>
/// <param name="Player">The chosen player, or null for "no player".</param>
/// <param name="Dns">A private DNS, or null.</param>
/// <param name="DnsHost">The host name of a custom private DNS (only with <see cref="CustomPrivateDns.RecipeId"/>), or null.</param>
public sealed record SetupSelection(
    string? Pack,
    IReadOnlyList<string>? Recipes = null,
    string? Home = null,
    string? Player = null,
    string? Dns = null,
    string? DnsHost = null)
{
    /// <summary>The choices the planner works from.</summary>
    public SetupChoices ToChoices(CatalogDocument catalog)
    {
        var pack = Pack is null ? null : catalog.AllPacks.FirstOrDefault(candidate => candidate.Id == Pack);
        return new SetupChoices(pack?.Recipes ?? Recipes ?? [], pack?.ModelList == true, Home, Player, Dns, DnsHost);
    }
}

public enum HelpProfileError
{
    /// <summary>The file is too large to be a profile.</summary>
    TooLarge,

    /// <summary>Not a Clairbox profile, or a damaged one.</summary>
    NotAProfile,

    /// <summary>Made by a newer Clairbox.</summary>
    Newer,

    /// <summary>Names something this catalog does not offer.</summary>
    Unknown,
}

public sealed class HelpProfileException : Exception
{
    public HelpProfileException(HelpProfileError error, string? detail = null)
        : base(detail is null ? error.ToString() : $"{error}: {detail}")
    {
        Error = error;
    }

    public HelpProfileException()
    {
    }

    public HelpProfileException(string message)
        : base(message)
    {
    }

    public HelpProfileException(string message, Exception innerException)
        : base(message, innerException)
    {
    }

    public HelpProfileError Error { get; }
}

/// <summary>
/// A help profile: a file a relative or a technician prepares in Clairbox and sends to the user, who opens it, reads
/// every choice on screen and runs it only if it suits them. No code, no server, no remote access.
/// </summary>
public static class HelpProfiles
{
    public const string Extension = ".clairbox";
    public const string Format = "clairbox-help-profile";
    /// <summary>Version 2 only when the file holds a custom DNS host name; every other profile is still written as version 1.</summary>
    public const int CurrentVersion = 2;
    public const int MaxBytes = 16 * 1024;

    private static readonly JsonSerializerOptions Options = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
        WriteIndented = true,
    };

    private sealed record ProfileFile(string Format, int Version, DateTimeOffset Created, SetupSelection Choices);

    public static byte[] Write(SetupSelection selection, DateTimeOffset now) =>
        JsonSerializer.SerializeToUtf8Bytes(new ProfileFile(Format, selection.DnsHost is null ? 1 : CurrentVersion, now, Normalize(selection)), Options);

    /// <summary>Reads a profile and checks that everything it names is in this catalog.</summary>
    public static SetupSelection Read(ReadOnlySpan<byte> json, CatalogDocument catalog)
    {
        if (json.Length > MaxBytes)
        {
            throw new HelpProfileException(HelpProfileError.TooLarge);
        }

        ProfileFile? file;
        try
        {
            file = JsonSerializer.Deserialize<ProfileFile>(json, Options);
        }
        catch (JsonException ex)
        {
            throw new HelpProfileException(HelpProfileError.NotAProfile, ex.Message);
        }

        if (file is null || file.Format != Format || file.Choices is null)
        {
            throw new HelpProfileException(HelpProfileError.NotAProfile);
        }

        if (file.Version > CurrentVersion)
        {
            throw new HelpProfileException(HelpProfileError.Newer);
        }

        var selection = Normalize(file.Choices);
        Require(selection.Pack is null || catalog.AllPacks.Any(pack => pack.Id == selection.Pack), selection.Pack);
        foreach (var recipe in selection.Recipes ?? [])
        {
            Require(catalog.PlainRecipes.Any(candidate => candidate.Id == recipe), recipe);
        }

        Require(selection.Home is null || catalog.HomeRecipes.Any(home => home.Id == selection.Home), selection.Home);
        Require(
            selection.Dns is null || selection.Dns == CustomPrivateDns.RecipeId || catalog.DnsRecipes.Any(dns => dns.Id == selection.Dns),
            selection.Dns);
        if (selection.Dns == CustomPrivateDns.RecipeId)
        {
            Require(PrivateDnsHost.Normalize(selection.DnsHost) is not null, "dnsHost");
        }
        Require(selection.Player is null || catalog.Players.Any(player => player.Id == selection.Player), selection.Player);
        return selection;
    }

    /// <summary>A pack wins over recipes picked by hand; duplicates are dropped.</summary>
    private static SetupSelection Normalize(SetupSelection selection) => selection with
    {
        Recipes = selection.Pack is null ? (selection.Recipes ?? []).Distinct(StringComparer.Ordinal).ToList() : null,
        DnsHost = selection.Dns == CustomPrivateDns.RecipeId ? PrivateDnsHost.Normalize(selection.DnsHost) ?? selection.DnsHost : null,
    };

    private static void Require(bool known, string? id)
    {
        if (!known)
        {
            // Only a short, printable part of the id goes into the message.
            var shown = new StringBuilder();
            foreach (var c in (id ?? string.Empty).Take(64))
            {
                shown.Append(char.IsControl(c) ? '?' : c);
            }

            throw new HelpProfileException(HelpProfileError.Unknown, shown.ToString());
        }
    }
}
