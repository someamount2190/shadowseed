package mesh.shadowseed.server

import fi.iki.elonen.NanoHTTPD
import mesh.shadowseed.fragment.FragmentServer
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Embedded HTTP server. Serves this app's own APK (whole, or as verifiable fragments) so peers who
 * scan the QR or discover the node can download and install it over the LAN.
 *
 * Routes:
 *   GET /ping              -> "ok" (liveness probe)
 *   GET /bootstrap.apk     -> whole APK byte stream (application/vnd.android.package-archive)
 *   GET /hash              -> hex SHA-256 of the whole APK
 *   GET /manifest.json     -> { version, size, sha256 } (simple app manifest)
 *   GET /manifest          -> fragment manifest JSON (chunk sizes + per-chunk hashes)
 *   GET /fragment/{index}  -> raw bytes of one chunk (application/octet-stream)
 *   GET /seed.html         -> Web Bluetooth probe page (Phase 4), if an asset loader is wired
 *
 * @param onStats invoked on the server thread whenever transfer stats change; marshal to the UI
 *                thread inside the callback.
 * @param guard   optional per-request gate (rate limiting + allowlist, Phase 6); null = allow all.
 */
class HttpSeedServer(
    private val apkFile: File,
    private val versionName: String,
    private val versionCode: Int,
    port: Int = DEFAULT_PORT,
    private val assetLoader: (String) -> ByteArray? = { null },
    private val guard: RequestGuard? = null,
    private val onStats: (Stats) -> Unit = {},
) : NanoHTTPD(port) {

    /** Per-request gate; return false to reject. Implemented in Phase 6 by RateLimiter/allowlist. */
    fun interface RequestGuard {
        fun allow(clientIp: String, uri: String): Boolean
    }

    data class Stats(val activeTransfers: Int, val completedTransfers: Int, val bytesServed: Long)

    private val fragments = FragmentServer(apkFile, versionName, versionCode)

    private val active = AtomicInteger(0)
    private val completed = AtomicInteger(0)
    private val bytesServed = AtomicLong(0)

    override fun serve(session: IHTTPSession): Response {
        val clientIp = session.remoteIpAddress ?: "?"
        val uri = session.uri
        if (guard?.allow(clientIp, uri) == false) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "rejected")
        }
        return when {
            uri == "/ping" -> newFixedLengthResponse(Response.Status.OK, "text/plain", "ok")
            uri == "/hash" -> newFixedLengthResponse(Response.Status.OK, "text/plain", fragments.manifest.apkSha256)
            uri == "/manifest.json" -> newFixedLengthResponse(Response.Status.OK, "application/json", simpleManifestJson())
            uri == "/manifest" -> newFixedLengthResponse(Response.Status.OK, "application/json", fragments.manifestJson)
            uri == "/seed.html" -> serveAsset("seed.html", "text/html")
            uri.startsWith("/fragment/") -> serveFragment(uri.removePrefix("/fragment/"))
            uri == "/bootstrap.apk" || uri == "/" -> serveApk()
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found")
        }
    }

    private fun serveFragment(indexStr: String): Response {
        val index = indexStr.toIntOrNull()
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "bad index")
        val bytes = fragments.chunk(index)
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "no such fragment")
        bytesServed.addAndGet(bytes.size.toLong())
        emitStats()
        return newFixedLengthResponse(
            Response.Status.OK, "application/octet-stream", ByteArrayInputStream(bytes), bytes.size.toLong(),
        )
    }

    private fun serveAsset(name: String, mime: String): Response {
        val bytes = assetLoader(name)
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "no asset")
        return newFixedLengthResponse(Response.Status.OK, mime, ByteArrayInputStream(bytes), bytes.size.toLong())
    }

    private fun serveApk(): Response {
        if (!apkFile.canRead()) {
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "apk unavailable")
        }
        val length = apkFile.length()
        active.incrementAndGet()
        emitStats()

        val counting = object : FilterInputStream(apkFile.inputStream()) {
            private var done = false
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                if (n > 0) {
                    bytesServed.addAndGet(n.toLong())
                    emitStats()
                }
                return n
            }
            override fun close() {
                super.close()
                if (!done) {
                    done = true
                    active.decrementAndGet()
                    completed.incrementAndGet()
                    emitStats()
                }
            }
        }

        return newFixedLengthResponse(Response.Status.OK, APK_MIME, counting, length).apply {
            addHeader("Content-Disposition", "attachment; filename=\"shadowseed.apk\"")
        }
    }

    private fun simpleManifestJson(): String {
        val m = fragments.manifest
        return """{"version":"$versionName","versionCode":$versionCode,"size":${m.totalSize},"sha256":"${m.apkSha256}"}"""
    }

    private fun emitStats() {
        onStats(Stats(active.get(), completed.get(), bytesServed.get()))
    }

    companion object {
        const val DEFAULT_PORT = 8080
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
