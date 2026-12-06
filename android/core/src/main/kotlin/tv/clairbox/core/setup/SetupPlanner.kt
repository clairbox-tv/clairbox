package tv.clairbox.core.setup

import tv.clairbox.core.catalog.Catalog
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.DisablePackageStep
import tv.clairbox.core.catalog.InstallAppStep
import tv.clairbox.core.catalog.OpenAppStep
import tv.clairbox.core.catalog.RecipeStep
import tv.clairbox.core.catalog.SetSettingStep
import tv.clairbox.core.devices.DeviceProfile
import tv.clairbox.core.recipes.Availability
import tv.clairbox.core.recipes.StoreAvailability

/** One step of the plan, with the recipe it comes from (kept in the journal). */
public data class PlannedStep(val recipeId: String, val step: RecipeStep)

/** Something the UI tells the user before the run. */
public enum class PlanWarning {
    /** Less than 500 MB free: installs may fail. */
    LOW_STORAGE,

    /** Some steps were left out because they do not apply to this box. */
    STEPS_LEFT_OUT,

    /** "Fewer ads" was chosen, but no tested list exists for this model yet. */
    NO_MODEL_LIST,
}

/**
 * What the user chose.
 *
 * @property recipes the recipes of the chosen pack, or the ones picked by hand.
 * @property modelList also apply the tested list for this model ("fewer ads").
 * @property homeRecipe a new home screen, or null to keep the original one only.
 * @property playerAppId the chosen player, or null for "no player".
 * @property dnsRecipe a private DNS (a catalog recipe, or [CustomPrivateDns.RECIPE_ID]), or null (the default).
 * @property customDnsHost the host name typed for the custom private DNS; only read when [dnsRecipe] is the custom one.
 */
public data class SetupChoices(
    val recipes: List<String>,
    val modelList: Boolean = false,
    val homeRecipe: String? = null,
    val playerAppId: String? = null,
    val dnsRecipe: String? = null,
    val customDnsHost: String? = null,
)

/** The ordered steps to run (the preview shown before anything is sent), with warnings and the model lists used. */
public data class SetupPlan(
    val steps: List<PlannedStep>,
    val warnings: Set<PlanWarning>,
    val modelLists: List<CatalogRecipe>,
) {
    val isEmpty: Boolean get() = steps.isEmpty()
}

/**
 * Turns the choices into an ordered list of steps: model list, apps, home screen, player, then the private DNS last
 * (its Internet check undoes it on failure). Pure: nothing is sent to the box. Port of the desktop `SetupPlanner`.
 */
public object SetupPlanner {
    /** Recipe id under which the chosen player's install is journaled. */
    public const val PLAYER_RECIPE_ID: String = "player"

    /** Below this free space, [PlanWarning.LOW_STORAGE] is raised when the plan installs apps. */
    public const val LOW_STORAGE_BYTES: Long = 500L * 1024 * 1024

    /** Plans [choices] for [device], from an edition-filtered [catalog]. */
    public fun plan(catalog: Catalog, device: DeviceProfile, choices: SetupChoices): SetupPlan {
        val steps = ArrayList<PlannedStep>()
        val warnings = LinkedHashSet<PlanWarning>()
        val seen = HashSet<String>()

        fun add(recipeId: String, step: RecipeStep) {
            if (!applies(step, catalog, device)) {
                warnings += PlanWarning.STEPS_LEFT_OUT
            } else if (seen.add(key(recipeId, step))) {
                steps += PlannedStep(recipeId, step)
            }
        }

        val lists = if (choices.modelList) matchingLists(catalog, device) else emptyList()
        if (choices.modelList && lists.isEmpty()) warnings += PlanWarning.NO_MODEL_LIST

        if (lists.isNotEmpty()) {
            // Several lists for the same box: only what they all agree on.
            val common = packages(lists[0]).toMutableSet()
            lists.drop(1).forEach { common.retainAll(packages(it).toSet()) }
            packages(lists[0]).filter { it in common }.forEach { add(lists[0].id, DisablePackageStep(it)) }
        }

        val recipeIds = (choices.recipes + listOfNotNull(choices.homeRecipe)).distinct()
        for (recipe in recipeIds.mapNotNull(catalog::findRecipe)) {
            recipe.steps.forEach { add(recipe.id, it) }
        }

        val player = choices.playerAppId?.let(catalog::findApp)
        if (player?.card != null) add(PLAYER_RECIPE_ID, InstallAppStep(player.id))

        if (choices.dnsRecipe != null) {
            val dns = resolveDnsRecipe(catalog, choices)
            if (dns != null && device.supportsPrivateDns) {
                dns.steps.forEach { add(dns.id, it) }
            } else {
                warnings += PlanWarning.STEPS_LEFT_OUT
            }
        }

        val free = device.freeStorageBytes
        if (steps.any { it.step is InstallAppStep } && free != null && free < LOW_STORAGE_BYTES) {
            warnings += PlanWarning.LOW_STORAGE
        }
        return SetupPlan(steps, warnings, lists)
    }

    /**
     * The private DNS recipe the choices name: a catalog one, or the custom one built from the typed host name (null
     * when the host name is not valid).
     */
    public fun resolveDnsRecipe(catalog: Catalog, choices: SetupChoices): CatalogRecipe? {
        val id = choices.dnsRecipe ?: return null
        if (id != CustomPrivateDns.RECIPE_ID) return catalog.findRecipe(id)
        val parsed = PrivateDnsHost.parse(choices.customDnsHost)
        return if (parsed is PrivateDnsHostResult.Valid) CustomPrivateDns.recipe(parsed.host) else null
    }

    /** The tested lists whose device or model name is this box's. */
    public fun matchingLists(catalog: Catalog, device: DeviceProfile): List<CatalogRecipe> =
        catalog.modelRecipesFor(device.device, device.model)

    private fun packages(recipe: CatalogRecipe): List<String> =
        recipe.steps.filterIsInstance<DisablePackageStep>().map { it.packageName }

    private fun applies(step: RecipeStep, catalog: Catalog, device: DeviceProfile): Boolean = when (step) {
        is SetSettingStep -> !step.key.startsWith("private_dns") || device.supportsPrivateDns
        is InstallAppStep -> isAvailable(catalog, step.appId, device)
        is OpenAppStep -> isAvailable(catalog, step.appId, device)
        is DisablePackageStep, CheckInternetStep -> true
    }

    private fun isAvailable(catalog: Catalog, appId: String, device: DeviceProfile): Boolean {
        val app = catalog.findApp(appId) ?: return false
        return StoreAvailability.of(app, device) == Availability.AVAILABLE
    }

    private fun key(recipeId: String, step: RecipeStep): String = when (step) {
        is DisablePackageStep -> "disable:${step.packageName}"
        is SetSettingStep -> "set:${step.namespace}/${step.key}"
        is InstallAppStep -> "install:${step.appId}"
        is OpenAppStep -> "open:${step.appId}"
        CheckInternetStep -> "$recipeId:${step.action}"
    }
}
