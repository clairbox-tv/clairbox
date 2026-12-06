package tv.clairbox.android.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.clairbox.core.adb.protocol.AdbException
import java.io.IOException

class ConnectProblemTest {
    @Test
    fun `each connection failure maps to its problem`() {
        val cases = mapOf(
            AdbException.ConnectionRefused("192.168.1.20", 5555) to ConnectProblem.DEBUGGING_OFF,
            AdbException.Unreachable("192.168.1.20", 5555) to ConnectProblem.UNREACHABLE,
            AdbException.NotApproved(timedOut = true) to ConnectProblem.NOT_ACCEPTED_IN_TIME,
            AdbException.NotApproved(timedOut = false) to ConnectProblem.REFUSED_ON_TV,
            AdbException.PairingRequired() to ConnectProblem.PAIRING_REQUIRED,
            AdbException.Timeout("handshake") to ConnectProblem.NO_ANSWER,
            AdbException.ProtocolError("bad") to ConnectProblem.UNEXPECTED_ANSWER,
            AdbException.ConnectionLost() to ConnectProblem.CONNECTION_LOST,
        )
        cases.forEach { (error, problem) -> assertEquals(error.javaClass.simpleName, problem, ConnectProblem.from(error)) }
    }

    @Test
    fun `each pairing failure maps to its problem`() {
        val cases = mapOf(
            AdbException.PairingFailed(wrongCode = true, detail = "wrong") to PairProblem.WRONG_CODE,
            AdbException.PairingFailed(wrongCode = false, detail = "tls") to PairProblem.FAILED,
            AdbException.ConnectionRefused("192.168.1.20", 37123) to PairProblem.WINDOW_CLOSED,
            AdbException.Unreachable("192.168.1.20", 37123) to PairProblem.UNREACHABLE,
            AdbException.Timeout("pairing") to PairProblem.NO_ANSWER,
            AdbException.ConnectionLost() to PairProblem.FAILED,
        )
        cases.forEach { (error, problem) -> assertEquals(error.javaClass.simpleName, problem, PairProblem.from(error)) }
    }

    @Test
    fun `anything else is unknown`() {
        assertEquals(ConnectProblem.UNKNOWN, ConnectProblem.from(IOException("disk")))
        assertEquals(ConnectProblem.UNKNOWN, ConnectProblem.from(IllegalStateException()))
    }

    @Test
    fun `every problem offers at least one action, debugging off points to the guide, TLS to pairing`() {
        ConnectProblem.entries.forEach { assertTrue(it.name, it.actions.isNotEmpty()) }
        assertEquals(ConnectAction.OPEN_GUIDE, ConnectProblem.DEBUGGING_OFF.primaryAction)
        assertEquals(ConnectAction.PAIR_WITH_CODE, ConnectProblem.PAIRING_REQUIRED.primaryAction)
        assertEquals(ConnectAction.RETRY, ConnectProblem.NOT_ACCEPTED_IN_TIME.primaryAction)
        assertTrue(ConnectAction.CHANGE_ADDRESS in ConnectProblem.UNREACHABLE.actions)
    }
}
