package tv.clairbox.core.catalog

/**
 * Which part of the signed catalog an app build offers. The catalog file and its signature are the same for every
 * edition; an edition only hides entries, through [forEdition].
 */
public enum class CatalogEdition {
    /** Everything the catalog contains (sideloaded builds and the desktop app). */
    FULL,

    /**
     * The Google Play build. Hides what Google Play's Developer Program Policies do not allow an app to do, see
     * [PlayEditionRules]. The model lists (`debloat-*`: plain, reversible `pm disable-user` of pre-installed packages,
     * chosen by the user) stay.
     */
    PLAY,
}

/**
 * The rules of [CatalogEdition.PLAY], one per Google Play policy reason. Each rule removes entries; what is left
 * referring to a removed entry is then trimmed or removed by [forEdition], so the result is always a valid catalog.
 */
public object PlayEditionRules {
    /**
     * DNS recipes hidden in the Play edition: `dns-adguard`, a resolver whose purpose is to block ads.
     *
     * Policy: Device and Network Abuse forbids interfering with, or blocking, the ads of other apps. Resolvers that
     * filter malicious sites only (`dns-cloudflare-security`) stay.
     */
    public val HIDDEN_DNS: Set<String> = setOf("dns-adguard")

    /**
     * Packs hidden in the Play edition: `fewer-ads`, presented as a way to remove ads. The app offers the model's
     * `debloat-*` recipe under its own wording instead (turning off pre-installed apps the user chooses).
     *
     * Policy: Device and Network Abuse forbids interfering with other apps' ads.
     */
    public val HIDDEN_PACKS: Set<String> = setOf("fewer-ads")

    /**
     * True for an app the Play edition does not offer: one installed from a downloaded APK
     * ([InstallMethod.APK]) instead of from the box's own store.
     *
     * Policy: Device and Network Abuse forbids downloading executable code from a source other than Google Play, and
     * installing apps without the user going through a store's consent screen. Store installs only open the
     * store page, where the user confirms the install.
     */
    public fun hidesApp(app: CatalogApp): Boolean = app.install.isApk || app.id in HIDDEN_APPS

    /**
     * Store apps the Play edition does not offer: players built mainly for live-TV playlists. They are on Google Play
     * themselves, but the Play edition stays a general set-up tool and its catalog keeps to general-purpose apps
     * (VLC, file manager, home screen).
     *
     * Policy: Intellectual Property — Google judges an app together with what it promotes; a general tool should not
     * steer users towards playlist players.
     */
    public val HIDDEN_APPS: Set<String> = setOf("tivimate", "ott-navigator", "kodi")

    /**
     * True for a recipe step the Play edition does not run: one that turns on an accessibility service
     * ([enablesAccessibilityService]: a `set-setting` of `enabled_accessibility_services` or `accessibility_enabled`,
     * or any future action doing so). The whole recipe is hidden.
     *
     * Policy: Device and Network Abuse (interfering with other apps and the device's settings) and the
     * AccessibilityService API rules: only the user turns an accessibility service on, in the system settings,
     * after the app's own prominent disclosure.
     */
    public fun hidesStep(step: RecipeStep): Boolean = step.enablesAccessibilityService
}

/**
 * This catalog as offered by [edition]. [CatalogEdition.FULL] returns the catalog unchanged; [CatalogEdition.PLAY]
 * applies [PlayEditionRules], then keeps everything consistent:
 *
 * - apps installed from an APK are removed, and so is every recipe with a step that installs or opens one (for
 *   example the home screen `home-novaui`): such a recipe exists only for that app;
 * - recipes with a step that turns on an accessibility service, and the hidden DNS recipes, are removed;
 * - [Catalog.homes] and [Catalog.dns] lose the ids of removed recipes;
 * - hidden packs are removed, other packs lose removed recipes, and a pack left with nothing to do is removed.
 */
public fun Catalog.forEdition(edition: CatalogEdition): Catalog = when (edition) {
    CatalogEdition.FULL -> this
    CatalogEdition.PLAY -> playEdition()
}

private fun Catalog.playEdition(): Catalog {
    val keptApps = apps.filterNot(PlayEditionRules::hidesApp)
    val keptAppIds = keptApps.mapTo(HashSet()) { it.id }

    val keptRecipes = recipes.filter { recipe ->
        recipe.id !in PlayEditionRules.HIDDEN_DNS &&
            recipe.steps.none { step ->
                PlayEditionRules.hidesStep(step) || step.appId?.let { it !in keptAppIds } == true
            }
    }
    val keptRecipeIds = keptRecipes.mapTo(HashSet()) { it.id }

    val keptPacks = packs
        .filter { it.id !in PlayEditionRules.HIDDEN_PACKS }
        .map { pack -> pack.copy(recipes = pack.recipes.filter { it in keptRecipeIds }) }
        .filter { it.recipes.isNotEmpty() || it.modelList }

    return copy(
        apps = keptApps,
        recipes = keptRecipes,
        packs = keptPacks,
        homes = homes.filter { it in keptRecipeIds },
        dns = dns.filter { it in keptRecipeIds },
    )
}
