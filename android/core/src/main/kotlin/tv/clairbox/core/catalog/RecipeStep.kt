package tv.clairbox.core.catalog

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One step of a recipe, chosen by its JSON `action`. The set of actions is closed on purpose: a catalog can only
 * combine these, never run arbitrary commands. An unknown `action` makes the whole catalog
 * [malformed][CatalogError.MALFORMED], as on the desktop app: a step that cannot be understood is never skipped.
 */
@Serializable
public sealed interface RecipeStep {
    /** The JSON `action` of this step. */
    public val action: String
}

/**
 * `disable-package`: disables a pre-installed app for the main user (`pm disable-user`); undone with `pm enable`.
 * [packageName] is never a [protected][CatalogSafety.isProtected] package.
 */
@Serializable
@SerialName(DisablePackageStep.ACTION)
public data class DisablePackageStep(
    /** JSON `package`. */
    @SerialName("package") val packageName: String,
) : RecipeStep {
    override val action: String get() = ACTION

    public companion object {
        public const val ACTION: String = "disable-package"
    }
}

/**
 * `set-setting`: sets an Android setting (`settings put <namespace> <key> <value>`) from the
 * [allowed list][CatalogSafety.ALLOWED_SETTINGS]; the previous value is saved first and restored on undo. [value] is
 * a safe shell word ([tv.clairbox.core.adb.ShellToken.isSafe]).
 */
@Serializable
@SerialName(SetSettingStep.ACTION)
public data class SetSettingStep(
    val namespace: String,
    val key: String,
    val value: String,
) : RecipeStep {
    override val action: String get() = ACTION

    public companion object {
        public const val ACTION: String = "set-setting"
    }
}

/**
 * `install-app`: installs the catalog app [appId] from its official source (its store page, or the publisher's
 * pinned APK); uninstalled on undo only if Clairbox installed it.
 */
@Serializable
@SerialName(InstallAppStep.ACTION)
public data class InstallAppStep(val appId: String) : RecipeStep {
    override val action: String get() = ACTION

    public companion object {
        public const val ACTION: String = "install-app"
    }
}

/**
 * `check-internet`: checks that the box still reaches the Internet. When it fails, the changes of the same recipe
 * are undone (used after a private DNS change, which cuts the connection if the resolver cannot be reached).
 */
@Serializable
@SerialName(CheckInternetStep.ACTION)
public data object CheckInternetStep : RecipeStep {
    public const val ACTION: String = "check-internet"

    override val action: String get() = ACTION
}

/**
 * `open-app`: opens the launcher entry of [appId], installed earlier by the same recipe, so that the app itself
 * guides the user. Changes nothing on the box (nothing to undo) and never stops the app first.
 */
@Serializable
@SerialName(OpenAppStep.ACTION)
public data class OpenAppStep(val appId: String) : RecipeStep {
    override val action: String get() = ACTION

    public companion object {
        public const val ACTION: String = "open-app"
    }
}

/** The app this step installs or opens, or null for steps about no catalog app. */
public val RecipeStep.appId: String?
    get() = when (this) {
        is InstallAppStep -> appId
        is OpenAppStep -> appId
        is DisablePackageStep, is SetSettingStep, CheckInternetStep -> null
    }

/**
 * True when this step turns on an accessibility service: today only a `set-setting` of
 * `enabled_accessibility_services` or `accessibility_enabled` (in any namespace), which the validator refuses anyway.
 * A future action that turns one on must answer true here, so the [Play edition][CatalogEdition.PLAY] drops it.
 */
public val RecipeStep.enablesAccessibilityService: Boolean
    get() = this is SetSettingStep && key in CatalogSafety.ACCESSIBILITY_SETTING_KEYS
