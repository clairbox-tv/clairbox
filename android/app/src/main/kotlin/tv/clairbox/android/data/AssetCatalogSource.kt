package tv.clairbox.android.data

import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.catalog.CatalogException
import tv.clairbox.core.catalog.CatalogVersionStore
import tv.clairbox.core.catalog.OfficialCatalog
import tv.clairbox.core.catalog.forEdition
import java.io.IOException

/**
 * The signed catalog embedded in the app's assets at build time (`catalog/catalog.json` and its `.minisig`), checked
 * with the maintainers' key and filtered for [edition].
 */
class AssetCatalogSource(
    private val assets: AssetManager,
    private val versions: CatalogVersionStore,
    private val edition: CatalogEdition,
) : CatalogSource {
    override suspend fun load(): CatalogLoad = withContext(Dispatchers.IO) {
        try {
            val bytes = assets.open(CATALOG).use { it.readBytes() }
            val signature = assets.open(SIGNATURE).use { it.readBytes().toString(Charsets.UTF_8) }
            val loaded = OfficialCatalog.load(bytes, signature, versions)
            CatalogLoad.Loaded(loaded.catalog.forEdition(edition), loaded.catalog.version)
        } catch (e: CatalogException) {
            CatalogLoad.Refused(e.error)
        } catch (_: IOException) {
            CatalogLoad.Refused(null)
        }
    }

    private companion object {
        const val CATALOG = "catalog/catalog.json"
        const val SIGNATURE = "catalog/catalog.json.minisig"
    }
}
