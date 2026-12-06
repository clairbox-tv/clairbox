package tv.clairbox.core.catalog

import java.time.Instant

/** The maintainers' catalog signing key, and loading a catalog that must be signed with it. */
public object OfficialCatalog {
    /**
     * The maintainers' catalog signing public key (minisign key id `6F37D278BE655AEC`), the same as the desktop app's.
     * The private key never enters the repository.
     */
    public const val PUBLIC_KEY: String = "RWTsWmW+eNI3byS5HNCkiPp4dnGVawjShBPFcBJq5doof/yj1P+pO2v2"

    /** [PUBLIC_KEY], parsed. */
    public val publicKey: Minisign.PublicKey by lazy { Minisign.PublicKey.parse(PUBLIC_KEY) }

    /**
     * Loads [catalogBytes] (for example `catalog.json` from the app's assets) signed by [signature] (its `.minisig`)
     * with [publicKey]; an unsigned catalog is always refused. Remembers the version in [versions] once accepted.
     *
     * @throws CatalogException when any check fails.
     */
    public fun load(
        catalogBytes: ByteArray,
        signature: String?,
        versions: CatalogVersionStore,
        now: Instant = Instant.now(),
    ): LoadedCatalog = CatalogLoader.load(catalogBytes, signature, publicKey, versions, now, allowUnsigned = false)
}
