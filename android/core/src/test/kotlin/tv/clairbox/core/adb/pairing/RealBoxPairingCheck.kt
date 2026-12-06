package tv.clairbox.core.adb.pairing

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import tv.clairbox.core.adb.protocol.AdbConnection
import tv.clairbox.core.adb.protocol.AdbKeyPair
import tv.clairbox.core.adb.protocol.InMemoryAdbKeyStore
import tv.clairbox.core.adb.shell
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Manual interoperability check against a real box (or any other device-side implementation), skipped unless
 * `CLAIRBOX_PAIR_ADDRESS` is set. On the TV: Settings > System > Developer options > Wireless debugging, then
 * "Pair device with pairing code".
 *
 * ```
 * CLAIRBOX_PAIR_ADDRESS=192.168.1.20:37123 CLAIRBOX_PAIR_CODE=482913 CLAIRBOX_CONNECT_ADDRESS=192.168.1.20:41005 \
 *   ./gradlew :core:test -PcoreOnly --tests '*RealBoxPairingCheck*' --rerun -i
 * ```
 *
 * It pairs a new key, connects over TLS to the "IP address & port" of the Wireless debugging screen and reads the SDK
 * level. Remove the pairing afterwards on the TV ("Paired devices").
 */
@EnabledIfEnvironmentVariable(named = "CLAIRBOX_PAIR_ADDRESS", matches = ".+")
class RealBoxPairingCheck {
    @Test
    fun `pair, then connect over TLS and run a command`() = runBlocking<Unit> {
        val pairAddress = assertNotNull(WirelessDebuggingHints.parseAddress(System.getenv("CLAIRBOX_PAIR_ADDRESS")))
        val code = assertNotNull(WirelessDebuggingHints.parseCode(System.getenv("CLAIRBOX_PAIR_CODE").orEmpty()))
        val connectAddress = assertNotNull(WirelessDebuggingHints.parseAddress(System.getenv("CLAIRBOX_CONNECT_ADDRESS").orEmpty()))
        val keyStore = InMemoryAdbKeyStore(AdbKeyPair.generate())

        val paired = AdbPairing.pair(pairAddress.host, pairAddress.port, code, keyStore)
        println("Paired: guid=${paired.deviceGuid}")

        AdbConnection.connect(connectAddress.host, connectAddress.port, keyStore).use { connection ->
            assertTrue(connection.isTls)
            println("Connected: ${connection.banner}")
            val result = connection.shell(shell("getprop", "ro.build.version.sdk"))
            println("getprop ro.build.version.sdk -> exit=${result.exitCode} output=${result.output.trim()}")
            assertTrue(result.output.isNotBlank())
        }
    }
}
