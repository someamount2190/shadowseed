package mesh.shadowseed.transport

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pManager
import android.util.Log

/**
 * Phase 6: Wi-Fi Direct fallback so two phones can transfer without any router/AP. The seeder forms
 * a group (becoming the group owner, reachable at the well-known GO address); the receiver discovers
 * and connects, then learns the group-owner IP and pulls fragments over HTTP as usual.
 *
 * This wires the [WifiP2pManager] state machine; callers must hold the Wi-Fi/nearby-devices
 * permissions before invoking. Transfer itself still rides the existing HTTP server.
 */
class WifiDirectTransport(private val context: Context) {

    private val manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
    private val channel = manager.initialize(context, context.mainLooper, null)
    private var receiver: BroadcastReceiver? = null

    /** Group owner's fixed address in a Wi-Fi Direct group (clients reach the GO here). */
    val groupOwnerAddress: String get() = GO_ADDRESS

    /** Seeder side: create a group and become the group owner. [onReady] gets the GO host address. */
    @SuppressLint("MissingPermission")
    fun startGroup(onReady: (hostIp: String) -> Unit, onError: (Int) -> Unit = {}) {
        manager.createGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onReady(GO_ADDRESS)
            override fun onFailure(reason: Int) {
                Log.w(TAG, "createGroup failed: $reason")
                onError(reason)
            }
        })
    }

    /** Receiver side: discover peers, connect to the first, and report the group-owner IP. */
    @SuppressLint("MissingPermission")
    fun connect(onHost: (hostIp: String) -> Unit, onError: (Int) -> Unit = {}) {
        registerConnectionReceiver(onHost)
        manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { Log.i(TAG, "peer discovery started") }
            override fun onFailure(reason: Int) {
                Log.w(TAG, "discoverPeers failed: $reason")
                onError(reason)
            }
        })
        manager.requestPeers(channel) { peers ->
            val device = peers.deviceList.firstOrNull() ?: return@requestPeers
            val config = android.net.wifi.p2p.WifiP2pConfig().apply { deviceAddress = device.deviceAddress }
            manager.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { Log.i(TAG, "connect requested to ${device.deviceAddress}") }
                override fun onFailure(reason: Int) = onError(reason)
            })
        }
    }

    private fun registerConnectionReceiver(onHost: (String) -> Unit) {
        unregister()
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action != WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION) return
                manager.requestConnectionInfo(channel) { info ->
                    if (info.groupFormed) {
                        val host = info.groupOwnerAddress?.hostAddress ?: GO_ADDRESS
                        onHost(host)
                    }
                }
            }
        }
        receiver = rx
        context.registerReceiver(rx, IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION))
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        unregister()
        runCatching { manager.removeGroup(channel, null) }
    }

    private fun unregister() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    companion object {
        private const val TAG = "WifiDirectTransport"
        /** Android assigns the Wi-Fi Direct group owner this fixed address. */
        private const val GO_ADDRESS = "192.168.49.1"
    }
}
