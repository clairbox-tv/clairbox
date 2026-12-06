package tv.clairbox.android

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tv.clairbox.android.connect.AdbBoxConnector
import tv.clairbox.android.connect.AdbBoxPairer
import tv.clairbox.android.data.AssetCatalogSource
import tv.clairbox.android.data.KeystoreAdbKeyStore
import tv.clairbox.android.data.PrefsAppSettings
import tv.clairbox.android.data.PrefsCatalogVersionStorage
import tv.clairbox.android.data.PrefsPendingCloseStore
import tv.clairbox.android.scan.AndroidLocalNetwork
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.catalog.CatalogVersionStore
import tv.clairbox.core.recipes.FileJournalStore
import tv.clairbox.core.security.TcpPortProbe
import java.io.File

/** Builds the real dependencies once per process. */
object AppContainer {
    @Volatile
    private var instance: AppDependencies? = null

    /** The edition of this build, from its product flavor. */
    val edition: CatalogEdition
        get() = if (BuildConfig.CATALOG_EDITION == "FULL") CatalogEdition.FULL else CatalogEdition.PLAY

    fun get(context: Context): AppDependencies = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    private fun create(context: Context): AppDependencies {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keyStore = KeystoreAdbKeyStore(File(context.noBackupFilesDir, "adbkey.bin"))
        val connectivity = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
        return AppDependencies(
            edition = edition,
            catalogSource = AssetCatalogSource(context.assets, CatalogVersionStore(PrefsCatalogVersionStorage(prefs)), edition),
            connector = AdbBoxConnector(keyStore),
            pairer = AdbBoxPairer(keyStore),
            probe = TcpPortProbe(),
            network = AndroidLocalNetwork(connectivity),
            journal = FileJournalStore(File(context.filesDir, "journal")),
            pendingCloses = PrefsPendingCloseStore(prefs),
            settings = PrefsAppSettings(prefs),
            apkInstaller = null,
            appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }

    private const val PREFS = "clairbox"
}
