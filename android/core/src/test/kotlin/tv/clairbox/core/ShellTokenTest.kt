package tv.clairbox.core

import tv.clairbox.core.adb.ShellToken
import tv.clairbox.core.adb.shell
import tv.clairbox.core.adb.toCommandLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ShellTokenTest {
    @Test
    fun `accepts package names and settings`() {
        assertEquals(
            "pm disable-user --user 0 com.example.app",
            shell("pm", "disable-user", "--user", "0", "com.example.app").toCommandLine(),
        )
    }

    @Test
    fun `refuses anything a shell would interpret`() {
        for (bad in listOf("", "a b", "a;b", "a|b", "\$(id)", "`id`", "a>b", "a&b", "'x'", "\"x\"", "a\nb", "*")) {
            assertFalse(ShellToken.isSafe(bad), bad)
            assertFailsWith<IllegalArgumentException> { ShellToken.of(bad) }
        }
    }
}
