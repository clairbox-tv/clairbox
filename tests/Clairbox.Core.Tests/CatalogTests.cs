using System.Text;
using Clairbox.Core.Catalog;
using Clairbox.Core.Recipes;

namespace Clairbox.Core.Tests;

public sealed class CatalogTests
{
    // Real vector produced by the minisign CLI (0.11): `minisign -S -m data.json -t "catalog v1"`.
    private const string PublicKeyFile = """
        untrusted comment: minisign public key A0649ACE700A7776
        RWR2dwpwzppkoP1WmRHXKvbaA3srZzRk+O7Ta+tDNzcW9TNx0Chni0nK
        """;

    private const string Signature = """
        untrusted comment: signature from minisign secret key
        RUR2dwpwzppkoMqmAyq+EyZYNofWTdQ/BLT2YVpMXaGsUDOJlvwVl7C9+h4qAPS8L/8eT2b6Z7ayAgY1KfOns9pYUHDrO7hBXwg=
        trusted comment: catalog v1
        SjjIyfe3nkttR5iN36mkpzD4LmjdN6+d6lzIbVuVIrI/T+9rnIWJHhrF7NqXgGyH5wwBapa7+gFtaFJAHFrlCg==
        """;

    private static readonly byte[] SignedData = Encoding.UTF8.GetBytes("{\"hello\":\"world\"}\n");
    private static readonly DateTimeOffset Now = new(2026, 11, 27, 12, 0, 0, TimeSpan.Zero);

    [Fact]
    public void MinisignAcceptsARealSignature()
    {
        var key = Minisign.PublicKey.Parse(PublicKeyFile);

        Assert.True(Minisign.Verify(SignedData, Signature, key, out var comment));
        Assert.Equal("catalog v1", comment);
    }

    [Fact]
    public void MinisignRejectsChangedDataOrComment()
    {
        var key = Minisign.PublicKey.Parse(PublicKeyFile);

        Assert.False(Minisign.Verify(Encoding.UTF8.GetBytes("{\"hello\":\"World\"}\n"), Signature, key, out _));
        Assert.False(Minisign.Verify(SignedData, Signature.Replace("catalog v1", "catalog v9", StringComparison.Ordinal), key, out _));
        Assert.False(Minisign.Verify(SignedData, "garbage", key, out _));
    }

    [Fact]
    public void MinisignRejectsAnotherKey()
    {
        var other = Minisign.PublicKey.Parse("RWQf6LRCGA9i53mlYecO4IzT51TGPpvWucNSCh1CBM0QTaLn73Y7GFO3");

        Assert.False(Minisign.Verify(SignedData, Signature, other, out _));
    }

    [Fact]
    public void StarterCatalogIsValid()
    {
        var json = File.ReadAllBytes(Path.Combine(RepoRoot(), "catalog", "catalog.json"));

        var loaded = CatalogLoader.Load(json, null, null, allowUnsigned: true, lastSeenVersion: 0, Now);

        Assert.False(loaded.IsSigned);
        Assert.Contains(loaded.Document.Apps, app => app.Package == "org.videolan.vlc");
        Assert.NotEmpty(loaded.Document.Recipes);
    }

    [Fact]
    public void UnsignedCatalogIsRefusedOutsidePreview()
    {
        var error = Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(Valid()), null, null, false, 0, Now));

        Assert.Equal(CatalogError.SignatureMissing, error.Error);
    }

    [Fact]
    public void BadSignatureIsRefused()
    {
        var key = Minisign.PublicKey.Parse(PublicKeyFile);

        var error = Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(Valid()), Signature, key, false, 0, Now));

        Assert.Equal(CatalogError.SignatureInvalid, error.Error);
    }

    [Fact]
    public void OlderVersionAndExpiredCatalogAreRefused()
    {
        Assert.Equal(CatalogError.Rollback, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(Valid()), null, null, true, 5, Now)).Error);
        Assert.Equal(CatalogError.Expired, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(Valid()), null, null, true, 0, Now.AddYears(2))).Error);
    }

    [Theory]
    [InlineData("\"surprise\": 1,")]
    [InlineData("\"playlist\": \"http://example.org/get.php\",")]
    public void UnknownMembersAreRefused(string extra)
    {
        var json = Valid().Replace("\"schemaVersion\"", extra + "\"schemaVersion\"", StringComparison.Ordinal);

        Assert.Equal(CatalogError.Malformed, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(json), null, null, true, 0, Now)).Error);
    }

    [Fact]
    public void UnknownActionIsRefused()
    {
        var json = Valid().Replace("\"install-app\"", "\"run-shell\"", StringComparison.Ordinal);

        Assert.Equal(CatalogError.Malformed, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(json), null, null, true, 0, Now)).Error);
    }

    [Theory]
    [InlineData("""{"action":"disable-package","package":"com.google.android.gms"}""")]
    [InlineData("""{"action":"disable-package","package":"com.android.providers.media"}""")]
    [InlineData("""{"action":"set-setting","namespace":"global","key":"adb_enabled","value":"1"}""")]
    [InlineData("""{"action":"set-setting","namespace":"global","key":"private_dns_specifier","value":"a;reboot"}""")]
    [InlineData("""{"action":"install-app","appId":"nope"}""")]
    public void ForbiddenStepsAreRefused(string step)
    {
        var json = Valid().Replace("""{"action":"install-app","appId":"vlc"}""", step, StringComparison.Ordinal);

        Assert.Equal(CatalogError.Invalid, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(json), null, null, true, 0, Now)).Error);
    }

    [Theory]
    [InlineData("http://example.org/a.apk")]
    [InlineData("https://example.org/a.zip")]
    [InlineData("https://example.org/a.apk?token=1")]
    [InlineData("https://user:pw@example.org/a.apk")]
    public void ApkMustBePinnedHttps(string url)
    {
        var app = $$$"""{"id":"x","name":"X","publisher":"P","package":"com.example.x","install":{"method":"apk","url":"{{{url}}}","sha256":"{{{new string('a', 64)}}}","size":10}}""";
        var json = Valid().Replace("\"apps\": [", "\"apps\": [" + app + ",", StringComparison.Ordinal);

        Assert.Equal(CatalogError.Invalid, Assert.Throws<CatalogException>(() => CatalogLoader.Load(Json(json), null, null, true, 0, Now)).Error);
    }

    [Fact]
    public void VersionStoreOnlyGoesUp()
    {
        var path = Path.Combine(Path.GetTempPath(), $"clairbox-{Guid.NewGuid():N}", "version");
        var store = new CatalogVersionStore(path);

        store.Remember(3);
        store.Remember(2);

        Assert.Equal(3, store.LastSeen);
        Directory.Delete(Path.GetDirectoryName(path)!, recursive: true);
    }

    [Fact]
    public void FileJournalKeepsLatestStatusAndSurvivesACutLine()
    {
        var dir = Path.Combine(Path.GetTempPath(), $"clairbox-{Guid.NewGuid():N}");
        var store = new FileJournalStore(dir);
        var entry = new JournalEntry("1", Now, "r", "Set x", new RestoreSettingUndo("global", "private_dns_mode", null), JournalStatus.Pending);

        store.Append("abc", entry);
        store.Append("abc", entry with { Status = JournalStatus.Done });
        File.AppendAllText(Path.Combine(dir, "abc.jsonl"), "{\"id\":\"2\",\"tim");

        var read = Assert.Single(store.Read("abc"));
        Assert.Equal(JournalStatus.Done, read.Status);
        Assert.Equal(new RestoreSettingUndo("global", "private_dns_mode", null), read.Undo);
        Assert.Throws<ArgumentException>(() => store.Read("../x"));
        Directory.Delete(dir, recursive: true);
    }

    [Fact]
    public void DeviceIdFallbackIsStableAndSafe()
    {
        var id = DeviceIdentity.FromSerial("192.168.1.20:5555");

        Assert.Equal(id, DeviceIdentity.FromSerial("192.168.1.20:5555"));
        Assert.True(DeviceIdentity.IsValid(id));
        Assert.False(DeviceIdentity.IsValid("../etc"));
    }

    private static byte[] Json(string text) => Encoding.UTF8.GetBytes(text);

    private static string Valid() => """
        {
          "schemaVersion": 1,
          "version": 2,
          "expires": "2027-06-01T00:00:00Z",
          "apps": [
            {"id":"vlc","name":"VLC","publisher":"VideoLAN","package":"org.videolan.vlc","install":{"method":"store","stores":["play"]}}
          ],
          "recipes": [
            {"id":"install-vlc","title":{"en":"Install VLC","fr":"Installer VLC"},"description":{"en":"d","fr":"d"},
             "steps":[{"action":"install-app","appId":"vlc"}]}
          ]
        }
        """;

    private static string RepoRoot()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !File.Exists(Path.Combine(dir.FullName, "Clairbox.sln")))
        {
            dir = dir.Parent;
        }

        return dir?.FullName ?? throw new DirectoryNotFoundException("Repository root not found.");
    }
}
