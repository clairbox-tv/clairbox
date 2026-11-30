using System.Text;
using Org.BouncyCastle.Crypto.Digests;
using Org.BouncyCastle.Math.EC.Rfc8032;

namespace Clairbox.Core.Catalog;

/// <summary>
/// Verifies minisign signatures (https://jedisct1.github.io/minisign/): Ed25519 over the BLAKE2b-512 hash of the
/// file ("ED", the default) or over the file itself ("Ed", legacy), plus the signed trusted comment.
/// </summary>
public static class Minisign
{
    private const int KeyIdLength = 8;

    /// <summary>A minisign public key: its 8-byte id and 32-byte Ed25519 key.</summary>
    public sealed record PublicKey(byte[] KeyId, byte[] Key)
    {
        /// <summary>Parses the base64 line of a minisign .pub file (or the whole file).</summary>
        public static PublicKey Parse(string text)
        {
            var bytes = Convert.FromBase64String(LastBase64Line(text));
            if (bytes.Length != 2 + KeyIdLength + Ed25519.PublicKeySize || bytes[0] != 'E' || bytes[1] != 'd')
            {
                throw new FormatException("Not a minisign Ed25519 public key.");
            }

            return new PublicKey(bytes[2..(2 + KeyIdLength)], bytes[(2 + KeyIdLength)..]);
        }
    }

    /// <summary>True when <paramref name="signatureFile"/> is a valid signature of <paramref name="data"/>.</summary>
    public static bool Verify(byte[] data, string signatureFile, PublicKey key, out string trustedComment)
    {
        trustedComment = string.Empty;
        var lines = signatureFile.Replace("\r", string.Empty, StringComparison.Ordinal)
            .Split('\n', StringSplitOptions.RemoveEmptyEntries);
        if (lines.Length < 4
            || !lines[0].StartsWith("untrusted comment:", StringComparison.Ordinal)
            || !lines[2].StartsWith("trusted comment: ", StringComparison.Ordinal))
        {
            return false;
        }

        byte[] sigBlock;
        byte[] globalSig;
        try
        {
            sigBlock = Convert.FromBase64String(lines[1].Trim());
            globalSig = Convert.FromBase64String(lines[3].Trim());
        }
        catch (FormatException)
        {
            return false;
        }

        if (sigBlock.Length != 2 + KeyIdLength + Ed25519.SignatureSize || globalSig.Length != Ed25519.SignatureSize)
        {
            return false;
        }

        var algorithm = Encoding.ASCII.GetString(sigBlock, 0, 2);
        var keyId = sigBlock[2..(2 + KeyIdLength)];
        var signature = sigBlock[(2 + KeyIdLength)..];
        if (!keyId.AsSpan().SequenceEqual(key.KeyId))
        {
            return false;
        }

        var message = algorithm switch
        {
            "ED" => Blake2b512(data),
            "Ed" => data,
            _ => null,
        };
        if (message is null || !Ed25519.Verify(signature, 0, key.Key, 0, message, 0, message.Length))
        {
            return false;
        }

        var comment = lines[2]["trusted comment: ".Length..];
        var global = signature.Concat(Encoding.UTF8.GetBytes(comment)).ToArray();
        if (!Ed25519.Verify(globalSig, 0, key.Key, 0, global, 0, global.Length))
        {
            return false;
        }

        trustedComment = comment;
        return true;
    }

    internal static byte[] Blake2b512(byte[] data)
    {
        var digest = new Blake2bDigest(512);
        digest.BlockUpdate(data, 0, data.Length);
        var output = new byte[64];
        digest.DoFinal(output, 0);
        return output;
    }

    private static string LastBase64Line(string text) =>
        text.Replace("\r", string.Empty, StringComparison.Ordinal)
            .Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Last(line => !line.StartsWith("untrusted comment:", StringComparison.Ordinal));
}
