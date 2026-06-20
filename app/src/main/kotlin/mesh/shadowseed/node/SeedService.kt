package mesh.shadowseed.node

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import mesh.shadowseed.BuildConfig
import mesh.shadowseed.R
import mesh.shadowseed.discovery.BleAdvertiser
import mesh.shadowseed.discovery.MdnsDiscovery
import mesh.shadowseed.security.PeerAllowlist
import mesh.shadowseed.security.RateLimiter
import mesh.shadowseed.server.HttpSeedServer
import mesh.shadowseed.server.SelfLocator

/**
 * Phase 5: a once-installed device becomes a seed node. This foreground service runs the HTTP
 * server, registers the node over mDNS, and advertises its endpoint over BLE — so every installed
 * phone can in turn seed the next one. Started on demand and (if the user opted in) on boot.
 */
class SeedService : Service() {

    private var server: HttpSeedServer? = null
    private var mdns: MdnsDiscovery? = null
    private var ble: BleAdvertiser? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        runCatching { startSeeding() }.onFailure { Log.e(TAG, "seed start failed", it) }
        return START_STICKY
    }

    private fun startSeeding() {
        if (server != null) return
        val apk = SelfLocator.ownApkFile(this)
        val ip = SelfLocator.lanIpv4()

        // Port 0 = ephemeral/obfuscated; the real port is advertised via mDNS + BLE (Phase 6).
        val srv = HttpSeedServer(
            apkFile = apk,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            port = 0,
            assetLoader = { name -> runCatching { assets.open(name).readBytes() }.getOrNull() },
            guard = buildGuard(),
        )
        srv.start(SOCKET_TIMEOUT_MS, true)
        server = srv
        val port = srv.listeningPort
        Log.i(TAG, "seeding on port $port (ip=$ip)")

        mdns = MdnsDiscovery(this).also { it.register(port) }

        if (ip != null) {
            ble = BleAdvertiser(this).also {
                if (it.isSupported) runCatching { it.start(ip, port) }
            }
        }
    }

    private fun buildGuard(): HttpSeedServer.RequestGuard {
        val limiter = RateLimiter()
        val allowlist = PeerAllowlist.fromPrefs(this)
        return HttpSeedServer.RequestGuard { clientIp, _ ->
            allowlist.isAllowed(clientIp) && limiter.allow(clientIp)
        }
    }

    private fun startForegroundCompat() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Seeding", NotificationManager.IMPORTANCE_LOW)
            mgr.createNotificationChannel(channel)
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Sharing the app with nearby devices")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onDestroy() {
        runCatching { ble?.stop() }
        runCatching { mdns?.unregister() }
        runCatching { server?.stop() }
        ble = null; mdns = null; server = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SeedService"
        private const val CHANNEL_ID = "shadowseed.node"
        private const val NOTIF_ID = 1
        private const val SOCKET_TIMEOUT_MS = 10_000
    }
}
