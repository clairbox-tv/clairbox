package tv.clairbox.core.recipes

import tv.clairbox.core.catalog.AppStore
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.catalog.InstallMethod
import tv.clairbox.core.devices.DeviceFamily
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.devices.SuspicionSignal

/** Whether a catalog app can be installed on a given box. */
public enum class Availability {
    AVAILABLE,

    /** Not in the store this box uses (Google Play or Amazon Appstore). */
    NOT_IN_THIS_STORE,

    /** The box has no Google Play Store. */
    NO_STORE_ON_BOX,
}

/** Whether a catalog app can be installed on a given box, and why not. */
public object StoreAvailability {
    /**
     * APK apps are always available (the edition decides whether they are offered at all); store apps need the store
     * of the box: the Amazon Appstore on Fire OS, Google Play elsewhere.
     */
    public fun of(app: CatalogApp, device: DeviceProfile): Availability {
        if (app.install.method == InstallMethod.APK) return Availability.AVAILABLE
        val stores = app.install.stores.orEmpty()
        return when {
            device.family == DeviceFamily.FIRE_OS ->
                if (AppStore.AMAZON_APPSTORE in stores) Availability.AVAILABLE else Availability.NOT_IN_THIS_STORE
            SuspicionSignal.NO_PLAY_STORE in device.suspicions -> Availability.NO_STORE_ON_BOX
            AppStore.GOOGLE_PLAY in stores -> Availability.AVAILABLE
            else -> Availability.NOT_IN_THIS_STORE
        }
    }
}
