package tv.clairbox.android.scan

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address

/** [LocalNetwork] from [ConnectivityManager] (needs ACCESS_NETWORK_STATE only). */
class AndroidLocalNetwork(private val connectivity: ConnectivityManager) : LocalNetwork {
    override fun current(): LocalIpv4? {
        val active = connectivity.activeNetwork
        if (active != null && isLocal(active)) addressOf(connectivity.getLinkProperties(active))?.let { return it }
        // Wi-Fi without Internet is often not the active network (the phone keeps mobile data for Internet).
        @Suppress("DEPRECATION")
        val all = connectivity.allNetworks
        for (network in all) {
            if (network != active && isLocal(network)) addressOf(connectivity.getLinkProperties(network))?.let { return it }
        }
        return null
    }

    private fun isLocal(network: Network): Boolean {
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun addressOf(properties: LinkProperties?): LocalIpv4? {
        val link = properties?.linkAddresses?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
            ?: return null
        val bytes = link.address.address
        val value = ((bytes[0].toInt() and 0xff) shl 24) or ((bytes[1].toInt() and 0xff) shl 16) or
            ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
        return LocalIpv4(value, link.prefixLength)
    }
}
