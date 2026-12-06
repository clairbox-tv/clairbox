package tv.clairbox.core.catalog

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64

/** A throwaway minisign key pair, generated with BouncyCastle, that writes `.pub` and `.minisig` files. */
class TestSigner(val keyId: ByteArray = ByteArray(8).also(SecureRandom()::nextBytes)) {
    private val privateKey = Ed25519PrivateKeyParameters(SecureRandom())

    val publicKeyFile: String =
        "untrusted comment: minisign public key\n" +
            base64(byteArrayOf('E'.code.toByte(), 'd'.code.toByte()) + keyId + privateKey.generatePublicKey().encoded) +
            "\n"

    val publicKey: Minisign.PublicKey = Minisign.PublicKey.parse(publicKeyFile)

    /** A `.minisig` file for [data]; [algorithm] `ED` (prehashed) or `Ed` (legacy); [signedKeyId] the id written. */
    fun sign(
        data: ByteArray,
        comment: String = "test catalog",
        algorithm: String = "ED",
        signedKeyId: ByteArray = keyId,
    ): String {
        val message = if (algorithm == "ED") Minisign.blake2b512(data) else data
        val signature = ed25519(message)
        val block = algorithm.toByteArray(Charsets.US_ASCII) + signedKeyId + signature
        val global = ed25519(signature + comment.toByteArray(Charsets.UTF_8))
        return "untrusted comment: signature from minisign secret key\n" +
            "${base64(block)}\ntrusted comment: $comment\n${base64(global)}\n"
    }

    private fun ed25519(message: ByteArray): ByteArray {
        val signer = Ed25519Signer()
        signer.init(true, privateKey)
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    private fun base64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}

/** The repository's real catalog (`catalog/catalog.json` and its `.minisig`). */
object RealCatalog {
    val NOW: Instant = Instant.parse("2026-11-27T12:00:00Z")

    private val dir: File = File(
        requireNotNull(System.getProperty("clairbox.catalogDir")) { "Run through Gradle: clairbox.catalogDir is unset." },
    )

    val bytes: ByteArray by lazy { File(dir, "catalog.json").readBytes() }
    val signature: String by lazy { File(dir, "catalog.json.minisig").readText() }

    /** The real catalog, checked with the official key. */
    val catalog: Catalog by lazy { CatalogLoader.load(bytes, signature, OfficialCatalog.publicKey, 0, NOW).catalog }
}

/** Small synthetic catalogs, as text. */
object Samples {
    val NOW: Instant = RealCatalog.NOW

    const val VLC_APP =
        """{"id":"vlc","name":"VLC","publisher":"VideoLAN","package":"org.videolan.vlc","install":{"method":"store","stores":["play"]}}"""
    const val INSTALL_VLC_STEP = """{"action":"install-app","appId":"vlc"}"""

    /** A minimal valid catalog (the desktop tests' `Valid()`). */
    fun valid(version: Int = 2): String = """
        {
          "schemaVersion": 1,
          "version": $version,
          "expires": "2027-06-01T00:00:00Z",
          "apps": [
            $VLC_APP
          ],
          "recipes": [
            {"id":"install-vlc","title":{"en":"Install VLC","fr":"Installer VLC"},"description":{"en":"d","fr":"d"},
             "steps":[$INSTALL_VLC_STEP]}
          ]
        }
    """.trimIndent()

    fun text(en: String = "t", fr: String = "t"): LocalizedText = LocalizedText(en, fr)
}
