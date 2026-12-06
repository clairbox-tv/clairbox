package tv.clairbox.core.devices

import kotlinx.coroutines.test.runTest
import tv.clairbox.core.testing.FakeBox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceProfilerTest {
    @Test
    fun `recognises Google TV`() {
        val props = mapOf(
            "ro.product.manufacturer" to "Google",
            "ro.product.model" to "Chromecast",
            "ro.build.version.release" to "14",
            "ro.build.version.sdk" to "34",
            "ro.build.tags" to "release-keys",
            "ro.adb.secure" to "1",
        )
        val packages = setOf(DeviceProfiler.GOOGLE_TV_LAUNCHER, DeviceProfiler.PLAY_STORE)

        val profile = DeviceProfiler.build(
            "s", props, packages, emptySet(), "",
            "priority=0\ncom.google.android.apps.tv.launcherx/.home.HomeActivity", adbWasAlreadyOpen = false,
        )

        assertEquals(DeviceFamily.GOOGLE_TV, profile.family)
        assertEquals(34, profile.sdkLevel)
        assertTrue(profile.supportsWirelessPairing)
        assertTrue(profile.supportsPrivateDns)
        assertEquals(DeviceProfiler.GOOGLE_TV_LAUNCHER, profile.currentLauncher)
        assertEquals(emptySet(), profile.suspicions)
        assertEquals("Google Chromecast", profile.displayName)
    }

    @Test
    fun `recognises Fire OS without private DNS`() {
        val props = mapOf(
            "ro.product.manufacturer" to "Amazon",
            "ro.product.model" to "AFTKA",
            "ro.build.version.sdk" to "30",
            "ro.build.version.fireos" to "8.1.0.3",
        )

        val profile = DeviceProfiler.build("s", props, emptySet(), emptySet(), "", "", false)

        assertEquals(DeviceFamily.FIRE_OS, profile.family)
        assertEquals("8.1.0.3", profile.fireOsVersion)
        assertFalse(profile.supportsPrivateDns)
        assertFalse(SuspicionSignal.NO_PLAY_STORE in profile.suspicions)
        assertNull(profile.currentLauncher)
    }

    @Test
    fun `reads the full Fire OS version`() {
        assertEquals("8.1.8.5", DeviceProfiler.fireOsVersion("Fire OS 8.1.8.5 (RS8185/3898)", "8.0"))
        assertEquals("7.7.1.3", DeviceProfiler.fireOsVersion("Fire OS 7.7.1.3 (PS7713/4625)", "7.0"))
        assertEquals("8.0", DeviceProfiler.fireOsVersion("", "8.0"))
        assertNull(DeviceProfiler.fireOsVersion("", ""))
    }

    @Test
    fun `measured Fire TV Stick 4K Max shows its full version and gets the private DNS`() {
        val props = mapOf(
            "ro.product.manufacturer" to "Amazon",
            "ro.product.model" to "AFTKRT",
            "ro.build.version.sdk" to "30",
            "ro.build.version.fireos" to "8.0",
            "ro.build.version.name" to "Fire OS 8.1.8.5 (RS8185/3898)",
        )

        val profile = DeviceProfiler.build("s", props, emptySet(), emptySet(), "", "", false)

        assertEquals("8.1.8.5", profile.fireOsVersion)
        assertTrue(profile.supportsPrivateDns)
        assertTrue(profile.privateDnsMayBeResetByUpdates)
    }

    @Test
    fun `recognises Android TV by the leanback feature`() {
        val profile = DeviceProfiler.build(
            "s", mapOf("ro.build.version.sdk" to "28"), setOf(DeviceProfiler.PLAY_STORE),
            setOf(DeviceProfiler.LEANBACK_FEATURE), "", "", false,
        )

        assertEquals(DeviceFamily.ANDROID_TV, profile.family)
        assertFalse(profile.supportsWirelessPairing)
    }

    @Test
    fun `raises suspicion signals`() {
        val props = mapOf(
            "ro.product.manufacturer" to "Generic",
            "ro.build.tags" to "test-keys",
            "ro.adb.secure" to "0",
        )

        val profile = DeviceProfiler.build("s", props, emptySet(), emptySet(), "", "", true)

        assertEquals(
            setOf(
                SuspicionSignal.TEST_KEYS,
                SuspicionSignal.ADB_WITHOUT_AUTHORIZATION,
                SuspicionSignal.NO_PLAY_STORE,
                SuspicionSignal.ADB_ALREADY_OPEN,
            ),
            profile.suspicions,
        )
        assertEquals(DeviceFamily.OTHER_ANDROID, profile.family)
        assertEquals(0, profile.sdkLevel)
    }

    @Test
    fun `home component keeps the package of the last line`() {
        assertEquals("com.vendor.home", DeviceProfiler.parseHomeComponent("priority=0\r\ncom.vendor.home/.Main\r\n"))
        assertNull(DeviceProfiler.parseHomeComponent("No activity found"))
        assertNull(DeviceProfiler.parseHomeComponent(""))
    }

    @Test
    fun `reads everything through read-only commands, in order`() = runTest {
        val box = FakeBox()
        box.props["ro.product.model"] = "MIBOX3"
        box.props["ro.product.device"] = "once"
        box.props["ro.build.version.sdk"] = "28"
        box.installed += "com.android.vending"
        box.features += "android.software.leanback"

        val profile = DeviceProfiler(box).read("192.168.1.85:5555", adbWasAlreadyOpen = false)

        assertEquals("MIBOX3", profile.model)
        assertEquals("once", profile.device)
        assertEquals("192.168.1.85:5555", profile.serial)
        assertEquals(DeviceFamily.ANDROID_TV, profile.family)
        assertEquals("com.google.android.tvlauncher", profile.currentLauncherPackage)
        assertEquals(
            listOf(
                listOf("getprop"),
                listOf("pm", "list", "packages"),
                listOf("pm", "list", "features"),
                listOf("df", "-k", "/data"),
                listOf(
                    "cmd", "package", "resolve-activity", "--brief",
                    "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME",
                ),
            ),
            box.commands,
        )
    }

    @Test
    fun `free storage comes from df`() {
        val profile = DeviceProfiler.build(
            "s", emptyMap(), emptySet(), emptySet(),
            "Filesystem 1K-blocks Used Available Use% Mounted\n/dev/x 100 50 50 50% /data", "", false,
        )

        assertEquals(50L * 1024, profile.freeStorageBytes)
    }
}
