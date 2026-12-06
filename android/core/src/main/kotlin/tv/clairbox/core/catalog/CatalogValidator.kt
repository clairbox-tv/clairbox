package tv.clairbox.core.catalog

import tv.clairbox.core.adb.ShellToken
import java.net.URI
import java.net.URISyntaxException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** The languages a catalog text may carry (tags compared without case). */
public object CatalogLanguages {
    public val SUPPORTED: List<String> = listOf("en", "fr", "es", "de", "ar", "zh-Hans", "pt-BR", "ru")

    public fun isSupported(tag: String?): Boolean = tag != null && SUPPORTED.any { it.equals(tag, ignoreCase = true) }
}

/**
 * Content rules of the catalog, enforced by code and not only by documentation (port of the desktop app's
 * `CatalogValidator`): no field can carry a playlist, server, portal, EPG or add-on address; APKs come from HTTPS and
 * are pinned by SHA-256 and size; recipes only use the allowed actions on unprotected packages and allowed settings.
 */
public object CatalogValidator {
    /** Recipe id reserved for the private DNS the user types in (never a catalog recipe). */
    public const val CUSTOM_PRIVATE_DNS_RECIPE_ID: String = "dns-custom"

    /** Largest APK the catalog may pin. */
    public const val MAX_APK_SIZE: Long = 500L * 1024 * 1024

    private val ID = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")
    private val IPV4 = Regex("^[0-9.]+$")
    private val CHECKED_ON: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)

    /** True for a valid Android package name. */
    public fun isPackageName(value: String?): Boolean = value != null && PACKAGE_NAME.matches(value)

    /** Every rule the catalog breaks, as English sentences; empty when it is valid. */
    public fun validate(catalog: Catalog): List<String> {
        val errors = mutableListOf<String>()
        if (catalog.schemaVersion != Catalog.CURRENT_SCHEMA) errors += "Unsupported schema ${catalog.schemaVersion}."
        if (catalog.version <= 0) errors += "Version must be positive."

        val appIds = HashSet<String>()
        catalog.apps.forEach { validateApp(it, appIds, errors) }

        val recipeIds = HashSet<String>()
        for (recipe in catalog.recipes) {
            validateRecipe(recipe, recipeIds, catalog, errors)
        }

        validateRoles(catalog, errors)
        validatePacks(catalog, recipeIds, errors)
        validatePlayers(catalog, errors)
        return errors
    }

    private fun validateRecipe(recipe: CatalogRecipe, ids: MutableSet<String>, catalog: Catalog, errors: MutableList<String>) {
        if (!ID.matches(recipe.id) || !ids.add(recipe.id)) errors += "Recipe id '${recipe.id}' is invalid or duplicated."
        if (recipe.id == CUSTOM_PRIVATE_DNS_RECIPE_ID) {
            errors += "Recipe id '${recipe.id}' is reserved for the custom private DNS."
        }
        requireEnglishAndFrench(recipe.title, "Recipe '${recipe.id}' needs an English and a French title.", errors)
        checkLanguages(recipe.title, "Recipe '${recipe.id}' title", errors)
        checkLanguages(recipe.description, "Recipe '${recipe.id}' description", errors)

        if (recipe.steps.isEmpty()) {
            errors += "Recipe '${recipe.id}' has no steps."
            return
        }
        recipe.steps.forEachIndexed { index, step -> validateStep(recipe, index, step, catalog, errors) }
        recipe.match?.let { validateModelRecipe(recipe, it, errors) }
    }

    private fun validatePacks(catalog: Catalog, recipeIds: Set<String>, errors: MutableList<String>) {
        val packIds = HashSet<String>()
        for (pack in catalog.packs) {
            if (!ID.matches(pack.id) || !packIds.add(pack.id)) errors += "Pack id '${pack.id}' is invalid or duplicated."
            requireEnglishAndFrench(pack.title, "Pack '${pack.id}' needs an English and a French title.", errors)
            checkLanguages(pack.title, "Pack '${pack.id}' title", errors)
            checkLanguages(pack.description, "Pack '${pack.id}' description", errors)
            pack.recipes.filter { it !in recipeIds }.forEach { errors += "Pack '${pack.id}': unknown recipe '$it'." }
        }
    }

    private fun requireEnglishAndFrench(text: LocalizedText, error: String, errors: MutableList<String>) {
        if (text.en.isNullOrBlank() || text.fr.isNullOrBlank()) errors += error
    }

    /** Every language tag must be supported and its text must not be blank. */
    private fun checkLanguages(text: LocalizedText, what: String, errors: MutableList<String>) {
        for ((tag, value) in text.texts) {
            if (!CatalogLanguages.isSupported(tag)) {
                errors += "$what has an unsupported language '$tag'."
            } else if (value.isBlank()) {
                errors += "$what has an empty '$tag' text."
            }
        }
    }

    /** A model list only turns off pre-installed apps, and never one that people use. */
    private fun validateModelRecipe(recipe: CatalogRecipe, match: RecipeMatch, errors: MutableList<String>) {
        val keys = match.devices + match.models
        if (keys.isEmpty() || keys.any { !ShellToken.isSafe(it) }) {
            errors += "Model list '${recipe.id}' needs safe device or model names."
        }
        for (step in recipe.steps) {
            if (step !is DisablePackageStep) {
                errors += "Model list '${recipe.id}' may only disable apps."
            } else if (CatalogSafety.isKeptByDefault(step.packageName)) {
                errors += "Model list '${recipe.id}' disables '${step.packageName}', which is kept by default."
            }
        }
    }

    private fun validateRoles(catalog: Catalog, errors: MutableList<String>) {
        for (id in catalog.homes) {
            val recipe = catalog.findRecipe(id)
            if (recipe == null || recipe.steps.any { it !is InstallAppStep && it !is OpenAppStep }) {
                errors += "Home '$id' must be a recipe that only installs and opens apps."
            }
        }

        for (id in catalog.dns) {
            val steps = catalog.findRecipe(id)?.steps.orEmpty()
            val settingsOnly = steps.size >= 2 &&
                steps.dropLast(1).all { it is SetSettingStep && it.key.startsWith("private_dns") } &&
                steps.last() is CheckInternetStep
            if (!settingsOnly) errors += "DNS '$id' must set private DNS, then check the Internet connection."
        }
    }

    private fun validatePlayers(catalog: Catalog, errors: MutableList<String>) {
        val players = catalog.players
        val ours = players.count { it.card!!.ours }
        if (ours > 1 || (ours == 1 && !players[0].card!!.ours)) {
            errors += "At most one player is ours, and it comes first."
        }
        if (ours == 1 && players.size < 4) {
            // Our app is never offered alone: at least three other players stand next to it.
            errors += "Our player needs at least three other players next to it."
        }

        for (app in players) {
            val card = app.card!!
            requireEnglishAndFrench(card.summary, "Player '${app.id}' needs an English and a French summary.", errors)
            checkLanguages(card.summary, "Player '${app.id}' summary", errors)
            if (card.features.any { it !in PlayerFeature.ALL } || card.features.toSet().size != card.features.size) {
                errors += "Player '${app.id}' has unknown or repeated criteria."
            }
            if (!isDate(card.checkedOn)) {
                errors += "Player '${app.id}' needs the date its criteria were checked (yyyy-MM-dd)."
            }
        }
    }

    private fun validateApp(app: CatalogApp, ids: MutableSet<String>, errors: MutableList<String>) {
        if (!ID.matches(app.id) || !ids.add(app.id)) errors += "App id '${app.id}' is invalid or duplicated."
        if (app.name.isBlank() || app.publisher.isBlank()) {
            errors += "App '${app.id}' needs a name and an identifiable publisher."
        }
        if (!isPackageName(app.packageName)) errors += "App '${app.id}' has an invalid package name."
        if (app.infoUrl != null && !isPlainHttpsPage(app.infoUrl)) {
            errors += "App '${app.id}': infoUrl must be a plain https page on a host name."
        }

        val install = app.install
        when (install.method) {
            InstallMethod.STORE -> {
                if (install.url != null || install.sha256 != null) {
                    errors += "App '${app.id}': a store install has no URL nor hash."
                }
                if (install.stores.isNullOrEmpty() || install.stores.any { it !in AppStore.ALL }) {
                    errors += "App '${app.id}': a store install lists its official stores (play, amazon)."
                }
            }
            InstallMethod.APK -> {
                if (install.stores != null) errors += "App '${app.id}': an APK install has no store list."
                if (!isPinnableApkUrl(install.url)) {
                    errors += "App '${app.id}': an APK must be an https URL ending in .apk, without query."
                }
                if (install.sha256 == null || !SHA256.matches(install.sha256)) {
                    errors += "App '${app.id}': an APK needs its SHA-256 (64 lowercase hex)."
                }
                if (install.size == null || install.size <= 0 || install.size > MAX_APK_SIZE) {
                    errors += "App '${app.id}': an APK needs its size (at most 500 MB)."
                }
            }
            else -> errors += "App '${app.id}': unknown install method '${install.method}'."
        }
    }

    private fun validateStep(recipe: CatalogRecipe, index: Int, step: RecipeStep, catalog: Catalog, errors: MutableList<String>) {
        val id = recipe.id
        when (step) {
            is DisablePackageStep ->
                if (!isPackageName(step.packageName) || CatalogSafety.isProtected(step.packageName)) {
                    errors += "Recipe '$id': package '${step.packageName}' cannot be disabled."
                }
            is SetSettingStep ->
                if (!CatalogSafety.isAllowedSetting(step.namespace, step.key) || !ShellToken.isSafe(step.value)) {
                    errors += "Recipe '$id': setting '${step.namespace}/${step.key}' is not allowed."
                }
            is InstallAppStep ->
                if (catalog.findApp(step.appId) == null) errors += "Recipe '$id': unknown app '${step.appId}'."
            is OpenAppStep -> {
                // Only an app the same recipe installed first: opening is the follow-up of an install, never a way
                // to start something else.
                val installedBefore = recipe.steps.take(index).any { it is InstallAppStep && it.appId == step.appId }
                if (catalog.findApp(step.appId) == null || !installedBefore) {
                    errors += "Recipe '$id': open-app '${step.appId}' must follow the install of the same app."
                }
            }
            CheckInternetStep -> Unit
        }
    }

    /** A plain https page on a host name: no user info, port, fragment, nor IP address. */
    private fun isPlainHttpsPage(text: String): Boolean {
        val uri = parseUri(text) ?: return false
        val host = uri.host ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null &&
            uri.rawFragment == null &&
            (uri.port == -1 || uri.port == HTTPS_PORT) &&
            !host.startsWith("[") &&
            !IPV4.matches(host)
    }

    /** An https URL on a host, without user info nor query, whose path ends in `.apk`. */
    private fun isPinnableApkUrl(text: String?): Boolean {
        val uri = text?.let(::parseUri) ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host != null &&
            uri.rawQuery == null &&
            uri.rawUserInfo == null &&
            uri.rawFragment == null &&
            (uri.path ?: "").endsWith(".apk", ignoreCase = true)
    }

    private fun parseUri(text: String): URI? =
        try {
            URI(text).takeIf { it.isAbsolute }
        } catch (e: URISyntaxException) {
            null
        }

    private fun isDate(text: String): Boolean =
        try {
            LocalDate.parse(text, CHECKED_ON)
            true
        } catch (e: DateTimeParseException) {
            false
        }

    private const val HTTPS_PORT = 443
}
