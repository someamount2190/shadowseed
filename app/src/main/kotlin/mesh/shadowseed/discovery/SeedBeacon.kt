package mesh.shadowseed.discovery

import android.os.ParcelUuid
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Shared definition of the BLE seed beacon: a fixed service UUID carrying 6 bytes of service data —
 * 4 bytes IPv4 + 2 bytes port (big-endian) — so a scanner can recover the seed's HTTP endpoint
 * without ever connecting (BLE is too slow for the APK itself; it only hands off the IP:PORT).
 */
object SeedBeacon {

    /** Random app-specific 128-bit UUID; both advertiser and scanner key on this. */
    val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("8b1d0f9a-7c3e-4a21-9b6e-5f2d1c0a7e44")

    /** Encode "a.b.c.d" + port into the 6-byte service-data payload. */
    fun encode(ipv4: String, port: Int): ByteArray {
        val ip = InetAddress.getByName(ipv4)
        require(ip is Inet4Address) { "BLE beacon carries IPv4 only" }
        val a = ip.address // 4 bytes
        return byteArrayOf(a[0], a[1], a[2], a[3], (port shr 8).toByte(), port.toByte())
    }

    /** Decode the 6-byte payload back into an `http://ip:port` base URL, or null if malformed. */
    fun decode(data: ByteArray?): String? {
        if (data == null || data.size < 6) return null
        val ip = "${data[0].u()}.${data[1].u()}.${data[2].u()}.${data[3].u()}"
        val port = (data[4].u() shl 8) or data[5].u()
        if (port == 0) return null
        return "http://$ip:$port"
    }

    private fun Byte.u(): Int = toInt() and 0xFF
}
