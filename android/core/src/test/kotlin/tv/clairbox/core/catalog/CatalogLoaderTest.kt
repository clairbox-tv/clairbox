package tv.clairbox.core.catalog

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant

class CatalogLoaderTest {
    private val signer = TestSigner()
    private val now = Samples.NOW

    private fun loadSigned(json: String, lastSeen: Int = 0, at: Instant = now): LoadedCatalog {
        val bytes = json.toByteArray()
        return CatalogLoader.load(bytes, signer.sign(bytes), signer.publicKey, lastSeen, at)
    }

    private fun errorOf(json: String, lastSeen: Int = 0, at: Instant = now): CatalogError =
        assertThrows<CatalogException> { loadSigned(json, lastSeen, at) }.error

    @Test
    fun `the real catalog loads with its real signature`() {
        val loaded = CatalogLoader.load(RealCatalog.bytes, RealCatalog.signature, OfficialCatalog.publicKey, 0, now)

        assertTrue(loaded.isSigned)
        assertEquals("clairbox catalog v7", loaded.trustedComment)
        assertEquals(7, loaded.catalog.version)
        assertEquals(Instant.parse("2027-12-31T00:00:00Z"), loaded.catalog.expires)
        assertTrue(loaded.catalog.apps.any { it.packageName == "org.videolan.vlc" })
        assertEquals(462, loaded.catalog.recipes.size)
    }

    @Test
    fun `the official loader remembers the version and refuses an older catalog afterwards`() {
        val versions = CatalogVersionStore(InMemoryCatalogVersionStorage())

        OfficialCatalog.load(RealCatalog.bytes, RealCatalog.signature, versions, now)
        assertEquals(7, versions.lastSeen)

        val later = CatalogVersionStore(InMemoryCatalogVersionStorage(8))
        val error = assertThrows<CatalogException> {
            OfficialCatalog.load(RealCatalog.bytes, RealCatalog.signature, later, now)
        }
        assertEquals(CatalogError.ROLLBACK, error.error)
    }

    @Test
    fun `a tampered real catalog is refused before it is read`() {
        val tampered = RealCatalog.bytes.copyOf().also { it[it.size / 3] = (it[it.size / 3].toInt() xor 0x20).toByte() }

        val error = assertThrows<CatalogException> {
            CatalogLoader.load(tampered, RealCatalog.signature, OfficialCatalog.publicKey, 0, now)
        }
        assertEquals(CatalogError.SIGNATURE_INVALID, error.error)
    }

    @Test
    fun `the signature is checked before the format`() {
        val garbage = "not json".toByteArray()

        val unsigned = assertThrows<CatalogException> { CatalogLoader.load(garbage, null, signer.publicKey, 0, now) }
        val badlySigned = assertThrows<CatalogException> {
            CatalogLoader.load(garbage, signer.sign("other".toByteArray()), signer.publicKey, 0, now)
        }
        val signed = assertThrows<CatalogException> {
            CatalogLoader.load(garbage, signer.sign(garbage), signer.publicKey, 0, now)
        }

        assertEquals(CatalogError.SIGNATURE_MISSING, unsigned.error)
        assertEquals(CatalogError.SIGNATURE_INVALID, badlySigned.error)
        assertEquals(CatalogError.MALFORMED, signed.error)
    }

    @Test
    fun `an unsigned catalog is refused unless explicitly allowed`() {
        val bytes = Samples.valid().toByteArray()

        assertEquals(
            CatalogError.SIGNATURE_MISSING,
            assertThrows<CatalogException> { CatalogLoader.load(bytes, null, null, 0, now) }.error,
        )
        assertEquals(
            CatalogError.SIGNATURE_MISSING,
            assertThrows<CatalogException> { CatalogLoader.load(bytes, signer.sign(bytes), null, 0, now) }.error,
        )
        val allowed = CatalogLoader.load(bytes, null, null, 0, now, allowUnsigned = true)
        assertFalse(allowed.isSigned)
        assertEquals("", allowed.trustedComment)
    }

    @Test
    fun `a catalog signed by another key is refused`() {
        val bytes = Samples.valid().toByteArray()

        val error = assertThrows<CatalogException> {
            CatalogLoader.load(bytes, TestSigner().sign(bytes), signer.publicKey, 0, now)
        }
        assertEquals(CatalogError.SIGNATURE_INVALID, error.error)
    }

    @Test
    fun `a synthetic signed catalog loads`() {
        val loaded = loadSigned(Samples.valid())

        assertTrue(loaded.isSigned)
        assertEquals("test catalog", loaded.trustedComment)
        assertEquals(listOf(InstallAppStep("vlc")), loaded.catalog.findRecipe("install-vlc")!!.steps)
    }

    @Test
    fun `older versions and expired catalogs are refused`() {
        assertEquals(CatalogError.ROLLBACK, errorOf(Samples.valid(version = 2), lastSeen = 5))
        assertEquals(CatalogError.EXPIRED, errorOf(Samples.valid(), at = now.plusSeconds(2L * 365 * 24 * 3600)))
        assertEquals(CatalogError.EXPIRED, errorOf(Samples.valid(), at = Instant.parse("2027-06-01T00:00:00Z")))
        // The same version as the last one seen is fine.
        assertEquals(2, loadSigned(Samples.valid(version = 2), lastSeen = 2).catalog.version)
    }

    @Test
    fun `the version store only goes up`() {
        val store = CatalogVersionStore(InMemoryCatalogVersionStorage())

        store.remember(3)
        store.remember(2)

        assertEquals(3, store.lastSeen)
    }

    @ParameterizedTest
    @ValueSource(strings = ["\"surprise\": 1,", "\"future\": {\"nested\": [1, 2]},"])
    fun `unknown members are tolerated for forward compatibility`(extra: String) {
        val json = Samples.valid().replace("\"schemaVersion\"", extra + "\"schemaVersion\"")
            .replace(Samples.INSTALL_VLC_STEP, """{"action":"install-app","appId":"vlc","hint":"x"}""")

        assertEquals(2, loadSigned(json).catalog.version)
    }

    @Test
    fun `an unknown action is refused as malformed`() {
        val json = Samples.valid().replace("\"install-app\"", "\"run-shell\"")

        assertEquals(CatalogError.MALFORMED, errorOf(json))
    }

    @Test
    fun `a step without action is refused as malformed`() {
        val json = Samples.valid().replace(Samples.INSTALL_VLC_STEP, """{"appId":"vlc"}""")

        assertEquals(CatalogError.MALFORMED, errorOf(json))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """"title":{"en":"Install VLC","en":"Again","fr":"Installer VLC"}""",
            """"title":{"en":"Install VLC","EN":"Again","fr":"Installer VLC"}""",
            """"title":{"en":"Install VLC","fr":1}""",
            """"title":"Install VLC"""",
        ],
    )
    fun `localized texts must be objects of distinct string entries`(title: String) {
        val json = Samples.valid().replace(""""title":{"en":"Install VLC","fr":"Installer VLC"}""", title)

        assertEquals(CatalogError.MALFORMED, errorOf(json))
    }

    @Test
    fun `wrong types, missing fields and bad dates are malformed`() {
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid().replace("\"version\": 2", "\"version\": \"2\"")))
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid().replace("\"version\": 2,", "")))
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid().replace("\"version\": 2", "\"version\": 2.5")))
        assertEquals(
            CatalogError.MALFORMED,
            errorOf(Samples.valid().replace("\"package\":\"org.videolan.vlc\"", "\"package\":\"org.videolan.vlc\",\"ours\":\"true\"")),
        )
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid().replace("2027-06-01T00:00:00Z", "next year")))
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid().replace("2027-06-01T00:00:00Z", "2027-06-01")))
        assertEquals(CatalogError.MALFORMED, errorOf(Samples.valid() + "{"))
    }

    @Test
    fun `invalid UTF-8 is malformed`() {
        val bytes = Samples.valid().toByteArray() + byteArrayOf(0xC3.toByte())

        val error = assertThrows<CatalogException> {
            CatalogLoader.load(bytes, signer.sign(bytes), signer.publicKey, 0, now)
        }
        assertEquals(CatalogError.MALFORMED, error.error)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"action":"disable-package","package":"com.google.android.gms"}""",
            """{"action":"disable-package","package":"com.android.providers.media"}""",
            """{"action":"disable-package","package":"not a package"}""",
            """{"action":"set-setting","namespace":"global","key":"adb_enabled","value":"1"}""",
            """{"action":"set-setting","namespace":"global","key":"private_dns_specifier","value":"a;reboot"}""",
            """{"action":"set-setting","namespace":"secure","key":"enabled_accessibility_services","value":"a/b"}""",
            """{"action":"install-app","appId":"nope"}""",
            """{"action":"open-app","appId":"vlc"}""",
        ],
    )
    fun `forbidden steps are refused as invalid`(step: String) {
        val json = Samples.valid().replace(Samples.INSTALL_VLC_STEP, step)

        assertEquals(CatalogError.INVALID, errorOf(json))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://example.org/a.apk",
            "https://example.org/a.zip",
            "https://example.org/a.apk?token=1",
            "https://user:pw@example.org/a.apk",
            "example.org/a.apk",
        ],
    )
    fun `an APK must be pinned and come from https`(url: String) {
        val app = """{"id":"x","name":"X","publisher":"P","package":"com.example.x","install":""" +
            """{"method":"apk","url":"$url","sha256":"${"a".repeat(64)}","size":10}}"""
        val json = Samples.valid().replace("\"apps\": [", "\"apps\": [$app,")

        assertEquals(CatalogError.INVALID, errorOf(json))
    }
}
