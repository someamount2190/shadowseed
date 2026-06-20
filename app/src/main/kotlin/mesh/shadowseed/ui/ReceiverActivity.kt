package mesh.shadowseed.ui

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import mesh.shadowseed.client.ApkVerifier
import mesh.shadowseed.client.Assembler
import mesh.shadowseed.client.FragmentCollector
import mesh.shadowseed.client.InstallTrigger
import mesh.shadowseed.databinding.ActivityReceiverBinding
import mesh.shadowseed.discovery.BleScanner
import mesh.shadowseed.discovery.MdnsDiscovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Phase 2/3 receiver flow, driven from one screen:
 *   discover nodes (mDNS, BLE fallback) -> pull manifest -> fetch + verify fragments in parallel ->
 *   assemble -> verify signing cert -> hand the APK to the installer.
 */
class ReceiverActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReceiverBinding
    private val mdns by lazy { MdnsDiscovery(this) }
    private val ble by lazy { BleScanner(this) }

    // De-duplicated set of discovered `http://ip:port` base URLs (written from discovery callbacks).
    private val nodes = Collections.synchronizedSet(LinkedHashSet<String>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReceiverBinding.inflate(layoutInflater)
        setContentView(binding.root)
        requestRuntimePermissions()
        binding.findButton.setOnClickListener { startBootstrap() }
    }

    private fun startBootstrap() {
        binding.findButton.isEnabled = false
        binding.progress.visibility = View.VISIBLE
        binding.progress.isIndeterminate = true
        nodes.clear()

        lifecycleScope.launch {
            status("Searching for nearby nodes…")
            startDiscovery()
            // Discovery window: let mDNS resolve and BLE beacons arrive.
            delay(DISCOVERY_WINDOW_MS)
            stopDiscovery()

            val found = nodes.toList()
            if (found.isEmpty()) {
                fail("No nodes found. Make sure a seed is nearby and on the same network.")
                return@launch
            }
            status("Found ${found.size} node(s). Fetching manifest…")
            downloadAndInstall(found)
        }
    }

    private suspend fun downloadAndInstall(found: List<String>) {
        val workDir = File(cacheDir, "apk/work").apply { mkdirs() }
        val collector = FragmentCollector(workDir)

        val manifest = collector.fetchManifest(found)
        if (manifest == null) {
            fail("Could not read the fragment manifest from any node.")
            return
        }

        binding.progress.isIndeterminate = false
        val ok = collector.collect(found, manifest) { p ->
            runOnUiThread {
                binding.progress.progress = (p.have * 100 / p.total.coerceAtLeast(1))
                binding.statusText.text = "Downloading ${p.have}/${p.total} fragments…"
            }
        }
        if (!ok) {
            fail("Some fragments failed to download or verify.")
            return
        }

        status("Assembling…")
        val outApk = File(cacheDir, "apk/shadowseed.apk")
        val result = withContext(Dispatchers.IO) { Assembler.assemble(workDir, manifest, outApk) }
        when (result) {
            is Assembler.Result.Ok -> verifyAndInstall(result.apk)
            is Assembler.Result.MissingChunks -> fail("Missing fragments: ${result.indices.take(5)}…")
            is Assembler.Result.HashMismatch -> fail("Assembled APK hash mismatch — discarded.")
        }
    }

    private fun verifyAndInstall(apk: File) {
        // Pin to our own signer: a seed serves copies of itself, so a valid download must match.
        val pinned = ApkVerifier.ownSigningCertSha256(this)
        if (!ApkVerifier.verify(this, apk, pinned)) {
            fail("Downloaded APK is not signed by the expected key — refusing to install.")
            return
        }
        if (!InstallTrigger.canRequestInstalls(this)) {
            status("Allow installs from this app, then tap again.")
            binding.findButton.isEnabled = true
            return
        }
        status("Verified. Launching installer…")
        InstallTrigger.install(this, apk)
        binding.findButton.isEnabled = true
    }

    private fun startDiscovery() {
        runCatching { mdns.discover(onNode = { nodes.add(it) }) }
            .onFailure { Log.w(TAG, "mDNS discovery failed", it) }
        runCatching { ble.start(onSeed = { nodes.add(it) }) }
            .onFailure { Log.w(TAG, "BLE scan failed", it) }
    }

    private fun stopDiscovery() {
        runCatching { mdns.stopDiscovery() }
        runCatching { ble.stop() }
    }

    private fun status(msg: String) = runOnUiThread { binding.statusText.text = msg }

    private fun fail(msg: String) = runOnUiThread {
        binding.statusText.text = msg
        binding.progress.visibility = View.INVISIBLE
        binding.findButton.isEnabled = true
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += android.Manifest.permission.BLUETOOTH_SCAN
            perms += android.Manifest.permission.BLUETOOTH_CONNECT
        } else {
            perms += android.Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += android.Manifest.permission.POST_NOTIFICATIONS
        }
        val needed = perms.filter {
            checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), REQ_PERMS)
    }

    override fun onDestroy() {
        stopDiscovery()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ReceiverActivity"
        private const val DISCOVERY_WINDOW_MS = 5_000L
        private const val REQ_PERMS = 42
    }
}
