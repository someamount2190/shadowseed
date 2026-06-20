package mesh.shadowseed.discovery

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.util.Log

/**
 * Phase 4 fallback scanner: finds nearby seed beacons and recovers each one's `http://ip:port`
 * base URL from the advertised service data. The receiver then switches to HTTP for the transfer.
 *
 * Caller must hold BLUETOOTH_SCAN (API 31+) / location (<=30) before calling [start].
 */
class BleScanner(context: Context) {

    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var callback: ScanCallback? = null

    /**
     * Start scanning. [onSeed] is invoked (possibly repeatedly) with each distinct base URL found.
     * De-dup is left to the caller. Returns false if BLE is unavailable/disabled.
     */
    @SuppressLint("MissingPermission")
    fun start(onSeed: (baseUrl: String) -> Unit): Boolean {
        val adapter = manager.adapter ?: return false
        if (!adapter.isEnabled) return false
        val scanner = adapter.bluetoothLeScanner ?: return false

        val filters = listOf(
            ScanFilter.Builder().setServiceUuid(SeedBeacon.SERVICE_UUID).build(),
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val data = result.scanRecord?.getServiceData(SeedBeacon.SERVICE_UUID)
                SeedBeacon.decode(data)?.let(onSeed)
            }
            override fun onScanFailed(errorCode: Int) { Log.w(TAG, "scan failed: $errorCode") }
        }
        callback = cb
        scanner.startScan(filters, settings, cb)
        return true
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val cb = callback ?: return
        val scanner = manager.adapter?.bluetoothLeScanner
        runCatching { scanner?.stopScan(cb) }
        callback = null
    }

    companion object {
        private const val TAG = "BleScanner"
    }
}
