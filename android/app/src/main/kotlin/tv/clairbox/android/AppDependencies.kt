package tv.clairbox.android

import kotlinx.coroutines.CoroutineScope
import tv.clairbox.android.connect.BoxConnector
import tv.clairbox.android.connect.BoxPairer
import tv.clairbox.android.data.AppSettings
import tv.clairbox.android.data.CatalogSource
import tv.clairbox.android.scan.LocalNetwork
import tv.clairbox.core.catalog.CatalogEdition
import tv.clairbox.core.recipes.ApkInstaller
import tv.clairbox.core.recipes.JournalStore
import tv.clairbox.core.security.PendingCloseStore
import tv.clairbox.core.security.PortProbe

/** Everything the screens need, behind interfaces so that the view model can be tested with fakes. */
class AppDependencies(
    val edition: CatalogEdition,
    val catalogSource: CatalogSource,
    val connector: BoxConnector,
    /** Pairs with boxes that use wireless debugging (Android 11+), with the same key as [connector]. */
    val pairer: BoxPairer,
    val probe: PortProbe,
    val network: LocalNetwork,
    val journal: JournalStore,
    val pendingCloses: PendingCloseStore,
    val settings: AppSettings,
    /**
     * Installs apps from their publisher's APK. Null in this app: the Play edition must never install a downloaded
     * APK, and the full edition leaves APK installs to the desktop app for now (those choices say so).
     */
    val apkInstaller: ApkInstaller?,
    /** Outlives the screens: closing access to a box must finish even when the user leaves the app. */
    val appScope: CoroutineScope,
)
