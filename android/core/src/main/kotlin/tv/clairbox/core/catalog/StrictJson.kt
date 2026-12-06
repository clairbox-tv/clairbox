package tv.clairbox.core.catalog

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * kotlinx.serialization reads `"7"` as the number 7 and `"true"` as true. The catalog format, like the desktop app's
 * reader, only accepts real JSON numbers and booleans: these serializers refuse quoted ones.
 */
private fun Decoder.unquotedPrimitive(what: String): JsonPrimitive {
    val element = (this as? JsonDecoder)?.decodeJsonElement()
        ?: throw SerializationException("The catalog is only read from JSON.")
    if (element !is JsonPrimitive || element.isString) throw SerializationException("Expected $what, got $element.")
    return element
}

internal object StrictIntSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("tv.clairbox.core.catalog.StrictInt", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int =
        decoder.unquotedPrimitive("an integer").intOrNull ?: throw SerializationException("Expected an integer.")

    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
}

internal object StrictLongSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("tv.clairbox.core.catalog.StrictLong", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long =
        decoder.unquotedPrimitive("an integer").longOrNull ?: throw SerializationException("Expected an integer.")

    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
}

internal object StrictBooleanSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("tv.clairbox.core.catalog.StrictBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean =
        decoder.unquotedPrimitive("true or false").booleanOrNull ?: throw SerializationException("Expected true or false.")

    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}
