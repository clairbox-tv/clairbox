package tv.clairbox.core.catalog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LocalizedTextTest {
    private val text = LocalizedText(
        mapOf("en" to "Fewer ads", "fr" to "Moins de pubs", "pt-BR" to "Menos anúncios", "zh-Hans" to "少广告", "de" to " "),
    )

    @Test
    fun `the requested language wins, without case`() {
        assertEquals("Moins de pubs", text.resolve("fr"))
        assertEquals("Menos anúncios", text.resolve("pt-BR"))
        assertEquals("Menos anúncios", text.resolve("PT-br"))
        assertEquals("Menos anúncios", text.resolve("pt_BR"))
        assertEquals("Menos anúncios", text["pt-br"])
    }

    @Test
    fun `then its base language`() {
        assertEquals("Moins de pubs", text.resolve("fr-CA"))
        assertEquals("Moins de pubs", text.resolve("fr_BE"))
        assertEquals("少广告", text.resolve("zh-Hans-CN"))
    }

    @Test
    fun `then English`() {
        assertEquals("Fewer ads", text.resolve("it"))
        assertEquals("Fewer ads", text.resolve("pt-PT"))
        assertEquals("Fewer ads", text.resolve("zh-Hant"))
        assertEquals("Fewer ads", text.resolve(""))
        // A blank text counts as missing.
        assertEquals("Fewer ads", text.resolve("de-AT"))
    }

    @Test
    fun `nothing at all gives an empty string`() {
        val frenchOnly = LocalizedText(mapOf("fr" to "Bonjour"))

        assertEquals("", frenchOnly.resolve("es"))
        assertNull(frenchOnly.en)
    }

    @Test
    fun `real catalog texts resolve in every supported language`() {
        val pack = RealCatalog.catalog.packs.first { it.id == "fewer-ads" }

        for (tag in CatalogLanguages.SUPPORTED) assertEquals(pack.title[tag], pack.title.resolve(tag))
        assertEquals("Menos anuncios", pack.title.resolve("es-MX"))
        assertEquals("Fewer ads", pack.title.resolve("ja-JP"))
    }
}
