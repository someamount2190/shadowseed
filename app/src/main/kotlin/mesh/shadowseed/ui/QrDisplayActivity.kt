package mesh.shadowseed.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import mesh.shadowseed.BuildConfig
import mesh.shadowseed.databinding.ActivityQrDisplayBinding
import mesh.shadowseed.node.NodeLifecycle
import mesh.shadowseed.server.HttpSeedServer
import mesh.shadowseed.server.SelfLocator
import java.util.Locale

/**
 * Phase 1 single screen: starts the embedded seed server, then shows a fullscreen QR of the
 * `http://{ip}:{port}/bootstrap.apk` download URL plus a live transfer counter.
 */
class QrDisplayActivity : AppCompatActivity() {

    private lateinit var binding: ActivityQrDisplayBinding
    private var server: HttpSeedServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityQrDisplayBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Keep the screen on so a peer always has the QR to scan.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.receiveButton.setOnClickListener {
            startActivity(Intent(this, ReceiverActivity::class.java))
        }
        binding.seedBackgroundButton.setOnClickListener {
            NodeLifecycle.setPersistence(this, true)
            NodeLifecycle.start(this)
            binding.statusText.text = "Seeding in the background. You can close the app."
        }

        startSeeding()
    }

    private fun startSeeding() {
        val ip = SelfLocator.lanIpv4()
        if (ip == null) {
            binding.statusText.text = "No Wi-Fi / LAN connection. Join a network and reopen."
            return
        }

        val apk = SelfLocator.ownApkFile(this)
        val srv = HttpSeedServer(
            apkFile = apk,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            assetLoader = { name -> runCatching { assets.open(name).readBytes() }.getOrNull() },
            onStats = ::onStats,
        )

        try {
            srv.start(NanoTimeoutMillis, /* daemon = */ true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start seed server", e)
            binding.statusText.text = "Could not start server: ${e.message}"
            return
        }
        server = srv

        val url = "http://$ip:${srv.listeningPort}/bootstrap.apk"
        binding.urlText.text = url
        binding.qrImage.setImageBitmap(QrEncoder.encode(url))
        binding.statusText.text = "Serving ${apk.length() / 1024} KB · 0 downloads"
    }

    private fun onStats(stats: HttpSeedServer.Stats) {
        runOnUiThread {
            val mb = stats.bytesServed / 1_000_000.0
            binding.statusText.text = String.format(
                Locale.US,
                "%d active · %d done · %.1f MB sent",
                stats.activeTransfers, stats.completedTransfers, mb,
            )
        }
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "QrDisplayActivity"
        /** NanoHTTPD socket read timeout (ms). */
        private const val NanoTimeoutMillis = 10_000
    }
}
