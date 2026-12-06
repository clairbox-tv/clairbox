package tv.clairbox.core.diagnostics

import kotlinx.coroutines.delay
import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.shell
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Checks from the box itself that it still reaches the Internet: the `check-internet` step that ends every private
 * DNS recipe. A broken private DNS shows as names that no longer resolve, so when this check fails the caller undoes
 * the DNS recipe ([tv.clairbox.core.setup.SetupRun] does it).
 */
public object InternetCheck {
    /** The name the box resolves and pings. */
    public const val HOST: String = "connectivitycheck.gstatic.com"

    /** Tries before giving up: a private DNS may take a few seconds to validate. */
    public const val ATTEMPTS: Int = 4

    /** Default pause between tries. */
    public val DEFAULT_RETRY_DELAY: Duration = 3.seconds

    /**
     * Sends `ping -c 1 -W 5 connectivitycheck.gstatic.com` up to [ATTEMPTS] times, [retryDelay] apart. True as soon
     * as a reply comes back or the name resolves: some networks (and emulators) drop ping itself, so a resolved name
     * counts even when no reply comes back.
     */
    public suspend fun run(adb: AdbShell, retryDelay: Duration = DEFAULT_RETRY_DELAY): Boolean {
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(retryDelay)
            val ping = adb.shell(shell("ping", "-c", "1", "-W", "5", HOST))
            if ("bytes from" in ping.output || DnsProbe.parse(HOST, ping.output).answer == DnsAnswer.RESOLVED) {
                return true
            }
        }
        return false
    }
}
