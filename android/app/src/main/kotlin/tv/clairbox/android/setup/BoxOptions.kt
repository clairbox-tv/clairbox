package tv.clairbox.android.setup

import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogApp
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.LocalizedText
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.Availability
import tv.clairbox.core.recipes.StoreAvailability
import tv.clairbox.core.setup.CustomPrivateDns
import tv.clairbox.core.setup.SetupChoices
import tv.clairbox.core.setup.SetupPlanner

/** Whether a choice can be made on this box with this app. */
enum class OptionAvailability {
    AVAILABLE,

    /** Installed from the publisher's APK: offered by the desktop app, not by the phone app yet. */
    DESKTOP_APP_ONLY,

    /** Not in the store this box uses. */
    NOT_IN_THIS_STORE,

    /** The box has no Google Play Store. */
    NO_STORE_ON_BOX,
}

/** One catalog recipe offered as a choice (a home screen, a DNS, an app). Texts are resolved by the screen. */
data class RecipeOption(
    val recipeId: String,
    val title: LocalizedText,
    val description: LocalizedText,
    /** The app the recipe installs, if any (its name and publisher are shown). */
    val app: CatalogApp?,
    val availability: OptionAvailability,
) {
    val isAvailable: Boolean get() = availability == OptionAvailability.AVAILABLE
}

/**
 * What can be set up on this box, from the edition-filtered catalog.
 *
 * @property modelPackages the packages of the tested list for this model (empty when none exists).
 * @property modelListSource who maintains that list (credited on screen).
 * @property privateDnsSupported Android's private DNS can be set on this box.
 * @property privateDnsMayBeReset a Fire TV where an Amazon update may turn the private DNS off.
 */
data class BoxOptions(
    val modelPackages: List<String>,
    val modelListSource: String?,
    val homes: List<RecipeOption>,
    val dns: List<RecipeOption>,
    val apps: List<RecipeOption>,
    val privateDnsSupported: Boolean,
    val privateDnsMayBeReset: Boolean,
) {
    val hasModelList: Boolean get() = modelPackages.isNotEmpty()

    companion object {
        /**
         * Builds the options. [apkInstallsAvailable] is false when the app has no APK installer (the phone app today):
         * choices that need one are shown as available on the desktop app.
         */
        fun build(catalog: Catalog, device: DeviceProfile, apkInstallsAvailable: Boolean): BoxOptions {
            val modelPlan = SetupPlanner.plan(catalog, device, SetupChoices(recipes = emptyList(), modelList = true))
            val packages = modelPlan.steps.mapNotNull { (it.step as? DisablePackageStep)?.packageName }

            fun option(recipe: CatalogRecipe): RecipeOption {
                val app = catalog.appOf(recipe)
                return RecipeOption(recipe.id, recipe.title, recipe.description, app, availability(app, device, apkInstallsAvailable))
            }

            val apps = catalog.plainRecipes.filter { recipe ->
                recipe.steps.isNotEmpty() && recipe.steps.all { it is InstallAppStep }
            }
            return BoxOptions(
                modelPackages = packages,
                modelListSource = modelPlan.modelLists.firstOrNull()?.source,
                homes = catalog.homeRecipes.map(::option),
                dns = catalog.dnsRecipes.filter { it.id != CustomPrivateDns.RECIPE_ID }.map(::option),
                apps = apps.map(::option),
                privateDnsSupported = device.supportsPrivateDns,
                privateDnsMayBeReset = device.privateDnsMayBeResetByUpdates,
            )
        }

        private fun availability(app: CatalogApp?, device: DeviceProfile, apkInstallsAvailable: Boolean): OptionAvailability {
            if (app == null) return OptionAvailability.AVAILABLE
            if (app.install.isApk) {
                return if (apkInstallsAvailable) OptionAvailability.AVAILABLE else OptionAvailability.DESKTOP_APP_ONLY
            }
            return when (StoreAvailability.of(app, device)) {
                Availability.AVAILABLE -> OptionAvailability.AVAILABLE
                Availability.NOT_IN_THIS_STORE -> OptionAvailability.NOT_IN_THIS_STORE
                Availability.NO_STORE_ON_BOX -> OptionAvailability.NO_STORE_ON_BOX
            }
        }
    }
}
