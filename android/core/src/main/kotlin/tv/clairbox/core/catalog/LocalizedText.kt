package tv.clairbox.core.catalog

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure

/**
 * A text in several languages: language tag (`en`, `fr`, `es`, `de`, `ar`, `zh-Hans`, `pt-BR`, `ru`) to text.
 * Tags are compared without case. English is the final fallback.
 *
 * In JSON it is a plain object, `{"en": "...", "fr": "..."}`; a repeated tag or a value that is not a string makes the
 * catalog malformed.
 */
@Serializable(with = LocalizedTextSerializer::class)
public class LocalizedText(texts: Map<String, String>) {
    /** Every text, in catalog order, under the tag spelled as in the catalog. */
    public val texts: Map<String, String> = LinkedHashMap(texts)

    private val byTag: Map<String, String> = texts.mapKeys { (tag, _) -> tag.lowercase() }

    /** Convenience for a text in English and French only. */
    public constructor(en: String, fr: String) : this(mapOf(ENGLISH to en, "fr" to fr))

    /** The English text, or null. */
    public val en: String? get() = get(ENGLISH)

    /** The French text, or null. */
    public val fr: String? get() = get("fr")

    /** The text for exactly this tag (case ignored), or null. */
    public operator fun get(tag: String): String? = byTag[tag.lowercase()]

    /**
     * The text for [languageTag] (a BCP 47 tag such as `pt-BR`, `zh-Hans-CN` or Java's `pt_BR`): the exact tag, then
     * each shorter prefix of it (`zh-Hans-CN`, `zh-Hans`, `zh`), then English. Blank texts are skipped. Returns an
     * empty string when not even English exists (a validated catalog always has English titles and summaries).
     */
    public fun resolve(languageTag: String): String {
        var tag = languageTag.replace('_', '-').trim()
        while (tag.isNotEmpty()) {
            get(tag)?.takeIf { it.isNotBlank() }?.let { return it }
            val cut = tag.lastIndexOf('-')
            tag = if (cut > 0) tag.substring(0, cut) else ""
        }
        return en?.takeIf { it.isNotBlank() } ?: ""
    }

    override fun equals(other: Any?): Boolean = other is LocalizedText && other.texts == texts

    override fun hashCode(): Int = texts.hashCode()

    override fun toString(): String = "LocalizedText($texts)"

    public companion object {
        /** The fallback language. */
        public const val ENGLISH: String = "en"
    }
}

/** Reads a JSON object of language tags, refusing repeated tags (case ignored) and non-string values. */
internal object LocalizedTextSerializer : KSerializer<LocalizedText> {
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    override val descriptor: SerialDescriptor = mapSerializer.descriptor

    override fun deserialize(decoder: Decoder): LocalizedText {
        val texts = LinkedHashMap<String, String>()
        val seen = HashSet<String>()
        decoder.decodeStructure(descriptor) {
            while (true) {
                val keyIndex = decodeElementIndex(descriptor)
                if (keyIndex == CompositeDecoder.DECODE_DONE) break
                val tag = decodeStringElement(descriptor, keyIndex)
                val text = decodeStringElement(descriptor, decodeElementIndex(descriptor))
                if (!seen.add(tag.lowercase())) {
                    throw SerializationException("Localized text '$tag' is repeated.")
                }
                texts[tag] = text
            }
        }
        return LocalizedText(texts)
    }

    override fun serialize(encoder: Encoder, value: LocalizedText) {
        encoder.encodeSerializableValue(mapSerializer, value.texts)
    }
}
