package mesh.shadowseed.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.net.Inet4Address

/**
 * mDNS/DNS-SD discovery over `_shadowseed._tcp`. A seed node [registers] its HTTP port; a receiver
 * [discover]s peers and resolves each to an `http://ip:port` base URL.
 *
 * Wraps Android's callback-heavy [NsdManager] behind a small register/discover API.
 */
class MdnsDiscovery(context: Context) {

    private val nsd = context.applicationContext
        .getSystemService(Context.NSD_SERVICE) as NsdManager

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    /** Advertise this node's HTTP server on the LAN. */
    fun register(port: Int, instanceName: String = "shadowseed-$port") {
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = instanceName
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(s: NsdServiceInfo) { Log.i(TAG, "registered ${s.serviceName}") }
            override fun onRegistrationFailed(s: NsdServiceInfo, code: Int) { Log.w(TAG, "register failed: $code") }
            override fun onServiceUnregistered(s: NsdServiceInfo) { Log.i(TAG, "unregistered") }
            override fun onUnregistrationFailed(s: NsdServiceInfo, code: Int) { Log.w(TAG, "unregister failed: $code") }
        }
        registrationListener = listener
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun unregister() {
        registrationListener?.let { runCatching { nsd.unregisterService(it) } }
        registrationListener = null
    }

    /**
     * Start discovering peers. [onNode] is invoked with each resolved `http://ip:port` base URL.
     * Call [stopDiscovery] when done. [ownPort] (if set) filters out this device's own service.
     */
    fun discover(ownPort: Int? = null, onNode: (baseUrl: String) -> Unit) {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String, code: Int) { Log.w(TAG, "discovery start failed: $code") }
            override fun onStopDiscoveryFailed(t: String, code: Int) { Log.w(TAG, "discovery stop failed: $code") }
            override fun onDiscoveryStarted(t: String) { Log.i(TAG, "discovery started") }
            override fun onDiscoveryStopped(t: String) { Log.i(TAG, "discovery stopped") }
            override fun onServiceLost(s: NsdServiceInfo) { Log.i(TAG, "lost ${s.serviceName}") }
            override fun onServiceFound(s: NsdServiceInfo) {
                if (s.serviceType.trimEnd('.') != SERVICE_TYPE.trimEnd('.')) return
                resolve(s, ownPort, onNode)
            }
        }
        discoveryListener = listener
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopDiscovery() {
        discoveryListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discoveryListener = null
    }

    @Suppress("DEPRECATION") // resolveService is deprecated in API 34 but is the broadly-compatible path.
    private fun resolve(service: NsdServiceInfo, ownPort: Int?, onNode: (String) -> Unit) {
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, code: Int) { Log.w(TAG, "resolve failed: $code") }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val host = s.host
                val port = s.port
                if (ownPort != null && port == ownPort) return // skip our own advertisement
                if (host is Inet4Address) onNode("http://${host.hostAddress}:$port")
            }
        })
    }

    companion object {
        private const val TAG = "MdnsDiscovery"
        const val SERVICE_TYPE = "_shadowseed._tcp."
    }
}
