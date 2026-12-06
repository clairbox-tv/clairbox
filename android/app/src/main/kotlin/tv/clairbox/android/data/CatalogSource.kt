package tv.clairbox.android.data

import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogError

/** The catalog this build offers, or why it was refused (then nothing is changed on any box). */
sealed interface CatalogLoad {
    data class Loaded(val catalog: Catalog, val version: Int) : CatalogLoad

    /** [error] is null when the files could not even be read. */
    data class Refused(val error: CatalogError?) : CatalogLoad
}

/** Where the app gets its catalog. */
fun interface CatalogSource {
    suspend fun load(): CatalogLoad
}
