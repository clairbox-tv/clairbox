package tv.clairbox.android.scan

/** The phone's IPv4 address on its local network (Wi-Fi or Ethernet) and the network's prefix length. */
data class LocalIpv4(val address: Int, val prefixLength: Int)

/** Tells which local network the phone is on. */
fun interface LocalNetwork {
    /** The phone's address on Wi-Fi or Ethernet, or null when it is on neither (mobile data only, offline). */
    fun current(): LocalIpv4?
}
