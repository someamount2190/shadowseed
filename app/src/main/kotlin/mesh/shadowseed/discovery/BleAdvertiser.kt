package mesh.shadowseed.discovery

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.util.Log

/**
 * Phase 4 fallback: when two phones share no LAN, the seed advertises its `IP:PORT` over BLE so a
 * nearby receiver can recover the HTTP endpoint and switch to Wi-Fi/hotspot for the actual transfer.
 *
 * Caller must hold BLUETOOTH_ADVERTISE (API 31+) / BLUETOOTH_ADMIN (<=30) before calling [start].
 */
class BleAdvertiser(context: Context) {

    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private var advertiser: BluetoothLeAdvertiser? = null
    private var callback: AdvertiseCallback? = null

    val isSupported: Boolean
        get() = manager.adapter?.isMultipleAdvertisementSupported == true

    @SuppressLint("MissingPermission")
    fun start(ipv4: String, port: Int): Boolean {
        val adapter = manager.adapter ?: return false
        if (!adapter.isEnabled) return false
        val adv = adapter.bluetoothLeAdvertiser ?: return false

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(SeedBeacon.SERVICE_UUID)
            .addServiceData(SeedBeacon.SERVICE_UUID, SeedBeacon.encode(ipv4, port))
            .build()

        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) { Log.i(TAG, "advertising $ipv4:$port") }
            override fun onStartFailure(errorCode: Int) { Log.w(TAG, "advertise failed: $errorCode") }
        }
        callback = cb
        advertiser = adv
        adv.startAdvertising(settings, data, cb)
        return true
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val cb = callback ?: return
        runCatching { advertiser?.stopAdvertising(cb) }
        callback = null
        advertiser = null
    }

    companion object {
        private const val TAG = "BleAdvertiser"
    }
}
