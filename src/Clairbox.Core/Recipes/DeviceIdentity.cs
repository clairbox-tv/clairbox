using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using Clairbox.Core.Adb;

namespace Clairbox.Core.Recipes;

/// <summary>A stable id for a box, used to name its journal. Never sent anywhere.</summary>
public static partial class DeviceIdentity
{
    public static async Task<string> ResolveAsync(IAdbClient adb, string serial, CancellationToken cancellationToken = default)
    {
        var result = await adb.ShellAsync(serial, ["settings", "get", "secure", "android_id"], cancellationToken)
            .ConfigureAwait(false);
        var value = result.StandardOutput.Trim().ToLowerInvariant();
        return result.Succeeded && value != "null" && IsValid(value) ? value : FromSerial(serial);
    }

    /// <summary>Fallback when the box hides its android_id: a hash of the adb serial (stable for an address).</summary>
    public static string FromSerial(string serial) =>
        "s" + Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(serial)))[..31].ToLowerInvariant();

    public static bool IsValid(string? id) => id is not null && IdPattern().IsMatch(id);

    [GeneratedRegex(@"^[0-9a-z]{1,64}\z")]
    private static partial Regex IdPattern();
}
