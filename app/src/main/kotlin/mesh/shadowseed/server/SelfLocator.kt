package mesh.shadowseed.server

import android.content.Context
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Phase 1 helper: answers the two questions the seed needs before it can serve itself —
 * "where is my own APK on disk?" and "what IP can a peer on the same LAN reach me at?".
 */
object SelfLocator {

    /**
     * Absolute path to this app's installed base APK.
     *
     * [android.content.pm.ApplicationInfo.sourceDir] is the canonical, reliable source for the
     * installed APK location (more so than getPackageCodePath, which returns the same value but is
     * documented less precisely). For a split-APK install this is the base split only; Phase 1
     * assumes a single non-split APK, which is what a freshly built debug/release artifact is.
     */
    fun ownApkFile(context: Context): File = File(context.applicationInfo.sourceDir)

    /**
     * Best-guess LAN IPv4 address for this device, or null if none is up.
     *
     * Walks every non-loopback network interface and returns the first site-local IPv4 it finds.
     * Wi-Fi (wlan0) is preferred over other interfaces so a tethering/cellular interface doesn't
     * win when the phone is actually on Wi-Fi.
     */
    fun lanIpv4(): String? {
        val candidates = mutableListOf<Pair<String, String>>() // (interfaceName, address)
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates += nif.name to addr.hostAddress.orEmpty()
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (candidates.isEmpty()) return null
        // Prefer a wlan* interface; otherwise take the first site-local address found.
        return (candidates.firstOrNull { it.first.startsWith("wlan") } ?: candidates.first()).second
    }
}
