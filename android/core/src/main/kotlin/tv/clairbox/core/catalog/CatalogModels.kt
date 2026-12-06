package tv.clairbox.core.catalog

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * The signed catalog: the apps Clairbox may install and the recipes it may run (`catalog/catalog.json`).
 *
 * Only obtain one through [CatalogLoader], which checks the signature, the format and the content rules first.
 * Unknown JSON members are ignored (a newer catalog stays readable), but an unknown step `action` is refused.
 */
@Serializable
public data class Catalog(
    @Serializable(with = StrictIntSerializer::class) val schemaVersion: Int,
    /** Raised by one at each signed release; never goes down on a device ([CatalogVersionStore]). */
    @Serializable(with = StrictIntSerializer::class) val version: Int,
    /** After this instant the catalog is refused. JSON: ISO 8601 with an offset. */
    @Serializable(with = InstantSerializer::class) val expires: Instant,
    val apps: List<CatalogApp>,
    val recipes: List<CatalogRecipe>,
    val packs: List<CatalogPack> = emptyList(),
    /** Ids of the recipes offered as a new home screen (the original home is always kept). */
    val homes: List<String> = emptyList(),
    /** Ids of the recipes offered as an optional private DNS (none by default). */
    val dns: List<String> = emptyList(),
) {
    /** The catalog app with this id, or null. */
    public fun findApp(id: String): CatalogApp? = apps.firstOrNull { it.id == id }

    /** The recipe with this id, or null. */
    public fun findRecipe(id: String): CatalogRecipe? = recipes.firstOrNull { it.id == id }

    /** Video players shown as cards, in catalog order (our own app, if any, comes first). */
    public val players: List<CatalogApp> get() = apps.filter { it.card != null }

    /** Recipes offered as a new home screen, in [homes] order. */
    public val homeRecipes: List<CatalogRecipe> get() = homes.mapNotNull(::findRecipe)

    /** Recipes offered as an optional private DNS, in [dns] order. */
    public val dnsRecipes: List<CatalogRecipe> get() = dns.mapNotNull(::findRecipe)

    /** Model lists (`debloat-*`): recipes that only apply to the boxes they [match][CatalogRecipe.match]. */
    public val modelRecipes: List<CatalogRecipe> get() = recipes.filter { it.match != null }

    /** Recipes that can be picked by hand: not a model list, a home screen or a DNS. */
    public val plainRecipes: List<CatalogRecipe>
        get() = recipes.filter { it.match == null && it.id !in homes && it.id !in dns }

    /** The model lists that apply to a box, from its `ro.product.device` and `ro.product.model`. */
    public fun modelRecipesFor(device: String, model: String): List<CatalogRecipe> =
        modelRecipes.filter { it.match!!.matches(device, model) }

    /** The app a recipe installs first (the one a home choice is about), if any. */
    public fun appOf(recipe: CatalogRecipe): CatalogApp? =
        recipe.steps.filterIsInstance<InstallAppStep>().firstNotNullOfOrNull { findApp(it.appId) }

    public companion object {
        /** The only schema this code reads. */
        public const val CURRENT_SCHEMA: Int = 1
    }
}

/** How an app is installed: [InstallMethod.STORE] or [InstallMethod.APK]. */
public object InstallMethod {
    /** Open the app's page in the box's own store (Google Play or Amazon Appstore). */
    public const val STORE: String = "store"

    /** Download the publisher's official APK, check its pinned SHA-256 and size, install it. */
    public const val APK: String = "apk"
}

/** Official stores a `store` install can use. */
public object AppStore {
    public const val GOOGLE_PLAY: String = "play"
    public const val AMAZON_APPSTORE: String = "amazon"
    public val ALL: Set<String> = setOf(GOOGLE_PLAY, AMAZON_APPSTORE)
}

/**
 * Where and how an app is installed. [stores] is for `store` installs; [url], [sha256] and [size] are for `apk`
 * installs only.
 */
@Serializable
public data class AppInstall(
    /** [InstallMethod.STORE] or [InstallMethod.APK]. */
    val method: String,
    /** [AppStore] codes the app is published on (`store` only). */
    val stores: List<String>? = null,
    /** HTTPS URL of the publisher's APK, ending in `.apk`, without query (`apk` only). */
    val url: String? = null,
    /** SHA-256 of the APK, 64 lowercase hex digits (`apk` only). */
    val sha256: String? = null,
    /** Size of the APK in bytes, at most 500 MB (`apk` only). */
    @Serializable(with = StrictLongSerializer::class) val size: Long? = null,
) {
    /** True for an app installed from a downloaded APK rather than from the box's store. */
    public val isApk: Boolean get() = method == InstallMethod.APK
}

/**
 * An app the catalog knows. Players have a [card]. [infoUrl] is an optional plain https page (the publisher's or the
 * store's) that the UI may open in a browser to show screenshots; Clairbox itself fetches nothing from it. [ours]
 * marks an app made by Clairbox's author when it has no player card (a home screen).
 */
@Serializable
public data class CatalogApp(
    val id: String,
    val name: String,
    val publisher: String,
    /** JSON `package`: the Android package name. */
    @SerialName("package") val packageName: String,
    val install: AppInstall,
    val card: PlayerCard? = null,
    val infoUrl: String? = null,
    @Serializable(with = StrictBooleanSerializer::class) val ours: Boolean = false,
)

/**
 * The card of a video player. Every card uses the same closed list of [criteria][PlayerFeature]; a criterion is
 * listed only when the publisher's official page states it, on the date [checkedOn] (`yyyy-MM-dd`).
 */
@Serializable
public data class PlayerCard(
    val summary: LocalizedText,
    val features: List<String>,
    val checkedOn: String,
    @Serializable(with = StrictBooleanSerializer::class) val ours: Boolean = false,
)

/** The criteria shown on every player card, in display order ([ALL]). */
public object PlayerFeature {
    public const val FREE: String = "free"
    public const val PAID_OPTIONS: String = "paid-options"
    public const val TV_GUIDE: String = "tv-guide"
    public const val AMAZON_APPSTORE: String = "amazon-appstore"
    public const val FRENCH: String = "french"
    public const val LG_SAMSUNG: String = "lg-samsung"
    public const val RESUME_ON_OTHER_DEVICE: String = "resume-other-device"
    public const val ONLINE_SUBTITLES: String = "online-subtitles"
    public const val NEXT_EPISODE: String = "next-episode"

    public val ALL: List<String> = listOf(
        FREE, PAID_OPTIONS, TV_GUIDE, AMAZON_APPSTORE, FRENCH, LG_SAMSUNG, RESUME_ON_OTHER_DEVICE, ONLINE_SUBTITLES,
        NEXT_EPISODE,
    )
}

/**
 * A ready-made set of recipes picked on the "pack" screen. With [modelList], the pack also takes the model list
 * ([Catalog.modelRecipesFor]) that matches the box ("fewer ads").
 */
@Serializable
public data class CatalogPack(
    val id: String,
    val title: LocalizedText,
    val description: LocalizedText,
    /** Ids of the recipes of the pack. */
    val recipes: List<String>,
    @Serializable(with = StrictBooleanSerializer::class) val modelList: Boolean = false,
)

/** A named list of steps shown to the user. [source] credits where a model list comes from. */
@Serializable
public data class CatalogRecipe(
    val id: String,
    val title: LocalizedText,
    val description: LocalizedText,
    val steps: List<RecipeStep>,
    val match: RecipeMatch? = null,
    val source: String? = null,
)

/**
 * The boxes a model list applies to: their codenames (`ro.product.device`) or model names (`ro.product.model`),
 * compared without case.
 */
@Serializable
public data class RecipeMatch(
    val devices: List<String> = emptyList(),
    val models: List<String> = emptyList(),
) {
    /** True when the box's device codename or model name is listed. */
    public fun matches(device: String, model: String): Boolean =
        (device.isNotEmpty() && devices.any { it.equals(device, ignoreCase = true) }) ||
            (model.isNotEmpty() && models.any { it.equals(model, ignoreCase = true) })
}

/** ISO 8601 date-time with an offset (`2027-12-31T00:00:00+00:00` or `...Z`), as an [Instant]. */
internal object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("tv.clairbox.core.catalog.Instant", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return try {
            OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
        } catch (e: DateTimeParseException) {
            throw SerializationException("Invalid date-time '$text'.", e)
        }
    }

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeString(value.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    }
}
