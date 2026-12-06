package tv.clairbox.core.diagnostics

import tv.clairbox.core.adb.AdbShell
import tv.clairbox.core.adb.shell

/** How the box's resolver answered for one name. */
public enum class DnsAnswer {
    /** The name resolved to a real address. */
    RESOLVED,

    /** The resolver answered with a blocking address (0.0.0.0 or ::). */
    BLOCKED,

    /** The name did not resolve at all. */
    NOT_FOUND,

    /** The output could not be read. */
    UNKNOWN,
}

/** The answer for [domain]; [address] is the address `ping` printed, if any. */
public data class DnsProbeResult(val domain: String, val answer: DnsAnswer, val address: String?)

/**
 * Tells whether the box really uses a filtering DNS, not only whether the setting is stored: it asks the box to
 * resolve a name that the chosen resolver blocks. Uses the box's own `ping` (no root, no app). Port of the desktop
 * `DnsProbe`.
 */
public object DnsProbe {
    /**
     * Names each catalog resolver is documented to block, by DNS-over-TLS host name (compared without case), in order
     * of preference. The check uses the first one the box still resolves before the change, so a network that already
     * filters some names (a router or an ad filter) does not hide the result.
     */
    public val TEST_DOMAINS: Map<String, List<String>> = mapOf(
        // AdGuard DNS default filter: ad and tracking servers answer 0.0.0.0.
        "dns.adguard-dns.com" to listOf("doubleclick.net", "googleadservices.com", "app-measurement.com", "adsrvr.org"),
        // Cloudflare 1.1.1.2 family: its documented malware test name answers 0.0.0.0.
        "security.cloudflare-dns.com" to listOf("malware.testcategory.com"),
    )

    /** The test names for a resolver host name (case ignored), or an empty list for an unknown resolver. */
    public fun testDomainsFor(resolverHost: String): List<String> =
        TEST_DOMAINS.entries.firstOrNull { it.key.equals(resolverHost, ignoreCase = true) }?.value.orEmpty()

    /**
     * Probes [candidates] in order and returns the first that resolves, or the first candidate's answer when every one
     * is already blocked.
     */
    public suspend fun baseline(adb: AdbShell, candidates: List<String>): DnsProbeResult {
        require(candidates.isNotEmpty()) { "No test name." }
        var first: DnsProbeResult? = null
        for (candidate in candidates) {
            val result = run(adb, candidate)
            if (result.answer == DnsAnswer.RESOLVED) return result
            if (first == null) first = result
        }
        return first!!
    }

    /** Resolves [domain] on the box: `ping -c 1 -W 3 <domain>`. */
    public suspend fun run(adb: AdbShell, domain: String): DnsProbeResult {
        val result = adb.shell(shell("ping", "-c", "1", "-W", "3", domain))
        return parse(domain, result.output)
    }

    private val PING_HEADER = Regex("""PING6?\s+\S+\s+\(([0-9a-fA-F:.]+)\)""")
    private val BLOCKING_ADDRESSES = setOf("0.0.0.0", "::", "0:0:0:0:0:0:0:0", "127.0.0.1", "::1")

    /** Reads `ping` output. */
    public fun parse(domain: String, output: String): DnsProbeResult {
        val header = PING_HEADER.find(output)
        if (header != null) {
            val address = header.groupValues[1]
            // Resolvers block with 0.0.0.0 (or ::), which Android's ping prints as the loopback address. A public
            // name never resolves to loopback, so both mean blocked.
            val answer = if (address in BLOCKING_ADDRESSES) DnsAnswer.BLOCKED else DnsAnswer.RESOLVED
            return DnsProbeResult(domain, answer, address)
        }
        val notFound = output.contains("unknown host", ignoreCase = true) ||
            output.contains("Name or service not known", ignoreCase = true)
        return DnsProbeResult(domain, if (notFound) DnsAnswer.NOT_FOUND else DnsAnswer.UNKNOWN, null)
    }
}
