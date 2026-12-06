package tv.clairbox.core.catalog

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import java.time.Instant

/** Why a catalog was refused. */
public enum class CatalogError {
    /** No signature, or no key to check it with. */
    SIGNATURE_MISSING,

    /** The signature does not match the catalog bytes or the trusted key. */
    SIGNATURE_INVALID,

    /** Not UTF-8 JSON of the expected shape (including an unknown step action). */
    MALFORMED,

    /** Well-formed, but breaks a content rule ([CatalogValidator]). */
    INVALID,

    /** Past its `expires` date. */
    EXPIRED,

    /** Older than a catalog already accepted on this device. */
    ROLLBACK,
}

/** A catalog was refused; [error] says why and the message gives the details. */
public class CatalogException(public val error: CatalogError, detail: String? = null, cause: Throwable? = null) :
    Exception(if (detail == null) "Catalog rejected: $error" else "Catalog rejected: $error: $detail", cause)

/**
 * A catalog that passed every check. [isSigned] is false only when unsigned catalogs were allowed (debug builds);
 * [trustedComment] is the signed comment of the `.minisig` file (`clairbox catalog v7`), empty when unsigned.
 */
public data class LoadedCatalog(val catalog: Catalog, val isSigned: Boolean, val trustedComment: String)

/**
 * Checks, in this order, the signature, the format, the content rules, the expiry and the version (no going back)
 * before a catalog is used. Port of the desktop app's `CatalogLoader`.
 */
public object CatalogLoader {
    /**
     * The JSON format of the catalog. Unknown members are ignored so that a newer catalog stays readable (they are
     * never exposed, so they cannot carry anything to the box), but an unknown step `action` fails.
     */
    public val json: Json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "action"
        encodeDefaults = false
        prettyPrint = false
    }

    /**
     * Loads a catalog.
     *
     * @param catalogBytes the catalog bytes, exactly as signed.
     * @param signature the text of the minisign `.minisig` file, or null.
     * @param key the trusted public key, or null when none is configured.
     * @param lastSeenVersion highest catalog version already accepted on this device.
     * @param now current time.
     * @param allowUnsigned debug builds only: accept a catalog without a valid signature.
     * @throws CatalogException when any check fails.
     */
    public fun load(
        catalogBytes: ByteArray,
        signature: String?,
        key: Minisign.PublicKey?,
        lastSeenVersion: Int,
        now: Instant,
        allowUnsigned: Boolean = false,
    ): LoadedCatalog {
        var comment: String? = null
        if (signature != null && key != null) {
            comment = Minisign.verify(catalogBytes, signature, key)
            if (comment == null && !allowUnsigned) throw CatalogException(CatalogError.SIGNATURE_INVALID)
        } else if (!allowUnsigned) {
            throw CatalogException(CatalogError.SIGNATURE_MISSING)
        }

        val catalog = parse(catalogBytes)

        val errors = CatalogValidator.validate(catalog)
        if (errors.isNotEmpty()) throw CatalogException(CatalogError.INVALID, errors.joinToString(" "))
        if (!catalog.expires.isAfter(now)) throw CatalogException(CatalogError.EXPIRED)
        if (catalog.version < lastSeenVersion) throw CatalogException(CatalogError.ROLLBACK)

        return LoadedCatalog(catalog, isSigned = comment != null, trustedComment = comment.orEmpty())
    }

    /**
     * Loads a catalog against [versions], and remembers its version once it is accepted with a valid signature.
     *
     * @throws CatalogException when any check fails.
     */
    public fun load(
        catalogBytes: ByteArray,
        signature: String?,
        key: Minisign.PublicKey?,
        versions: CatalogVersionStore,
        now: Instant,
        allowUnsigned: Boolean = false,
    ): LoadedCatalog {
        val loaded = load(catalogBytes, signature, key, versions.lastSeen, now, allowUnsigned)
        if (loaded.isSigned) versions.remember(loaded.catalog.version)
        return loaded
    }

    /** Parses catalog bytes without any check. Only for [load] and tests. */
    internal fun parse(catalogBytes: ByteArray): Catalog {
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(catalogBytes))
                .toString()
                .removePrefix("﻿")
        } catch (e: CharacterCodingException) {
            throw CatalogException(CatalogError.MALFORMED, "not UTF-8", e)
        }
        return try {
            json.decodeFromString(Catalog.serializer(), text)
        } catch (e: SerializationException) {
            throw CatalogException(CatalogError.MALFORMED, e.message, e)
        } catch (e: IllegalArgumentException) {
            throw CatalogException(CatalogError.MALFORMED, e.message, e)
        }
    }
}
