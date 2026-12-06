package tv.clairbox.core.catalog

/**
 * Where the highest accepted catalog version is kept (DataStore or SharedPreferences in the app). Plain reads and
 * writes: the only-goes-up rule lives in [CatalogVersionStore].
 */
public interface CatalogVersionStorage {
    /** The stored version, or 0 when none is stored or it cannot be read. */
    public fun read(): Int

    /** Stores [version]. */
    public fun write(version: Int)
}

/** A [CatalogVersionStorage] in memory, for tests and for builds that keep nothing. */
public class InMemoryCatalogVersionStorage(initial: Int = 0) : CatalogVersionStorage {
    @Volatile
    private var version: Int = initial

    override fun read(): Int = version

    override fun write(version: Int) {
        this.version = version
    }
}

/** Remembers the highest catalog version accepted on this device, so that an older catalog is refused. */
public class CatalogVersionStore(private val storage: CatalogVersionStorage) {
    /** The highest version accepted so far, 0 at first. */
    public val lastSeen: Int get() = storage.read().coerceAtLeast(0)

    /** Records [version] if it is higher than [lastSeen]; never goes down. */
    @Synchronized
    public fun remember(version: Int) {
        if (version > lastSeen) storage.write(version)
    }
}
