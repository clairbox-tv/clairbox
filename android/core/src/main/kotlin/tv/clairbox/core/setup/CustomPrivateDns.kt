package tv.clairbox.core.setup

import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.catalog.CatalogRecipe
import tv.clairbox.core.catalog.CatalogValidator
import tv.clairbox.core.catalog.CheckInternetStep
import tv.clairbox.core.catalog.LocalizedText
import tv.clairbox.core.catalog.RecipeStep
import tv.clairbox.core.catalog.SetSettingStep

/**
 * The private DNS the user types instead of picking one from the catalog. It is a recipe built at run time with the
 * very same steps as the catalog's DNS recipes ([PrivateDnsSteps]), so the engine, the journal, the undo and the
 * Internet check behave identically. It is never written into the catalog.
 */
public object CustomPrivateDns {
    /** The id of this recipe in the choices, the plan and the journal. No catalog recipe may use it. */
    public const val RECIPE_ID: String = CatalogValidator.CUSTOM_PRIVATE_DNS_RECIPE_ID

    /** The recipe for a validated host name; its title and description are the host name itself. */
    public fun recipe(host: ShellToken): CatalogRecipe =
        CatalogRecipe(RECIPE_ID, LocalizedText(host.value, host.value), LocalizedText(host.value, host.value), PrivateDnsSteps.of(host))
}

/** The steps of every private DNS: set the host name, set the mode, then check the Internet. */
public object PrivateDnsSteps {
    public fun of(host: ShellToken): List<RecipeStep> = listOf(
        SetSettingStep("global", "private_dns_specifier", host.value),
        SetSettingStep("global", "private_dns_mode", "hostname"),
        CheckInternetStep,
    )
}
