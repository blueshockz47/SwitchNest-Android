package com.switchnest.android
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.InetAddress
import java.net.URL
import java.net.URLConnection

object NetworkRoutes {
    @Volatile private var manager: ConnectivityManager? = null
    private val boundInternet = ThreadLocal<Network>()
    fun initialize(context: Context) { manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) }
    fun wifi(source: InetAddress): Network? {
        val cm = manager ?: return null
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                cm.getLinkProperties(n)?.linkAddresses?.any { it.address == source } == true
        }
    }
    /** Hold background catalog requests to the network checked at job start. */
    fun <T> onInternetNetwork(network: Network, block: () -> T): T {
        val previous = boundInternet.get()
        boundInternet.set(network)
        return try { block() } finally {
            if (previous == null) boundInternet.remove() else boundInternet.set(previous)
        }
    }
    fun internet(url: URL): URLConnection {
        boundInternet.get()?.let { return it.openConnection(url) }
        val cm = manager ?: return url.openConnection()
        val networks = cm.allNetworks.filter { n ->
            val c = cm.getNetworkCapabilities(n)
            c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val selected = cm.activeNetwork?.takeIf { it in networks }
            ?: networks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true }
            ?: networks.firstOrNull()
        return selected?.openConnection(url) ?: url.openConnection()
    }
}
