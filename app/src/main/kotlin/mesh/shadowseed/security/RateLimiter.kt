package mesh.shadowseed.security

import java.util.concurrent.ConcurrentHashMap

/**
 * Phase 6: per-client fixed-window rate limiter guarding the seed server. Cheap and allocation-light
 * — one counter per client IP, reset when its window rolls over.
 *
 * @param maxPerWindow max requests allowed per client within a window
 * @param windowMs     window length in milliseconds
 */
class RateLimiter(
    private val maxPerWindow: Int = 120,
    private val windowMs: Long = 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Window(var start: Long, var count: Int)

    private val windows = ConcurrentHashMap<String, Window>()

    /** Returns true if [clientIp] is under its limit for the current window (and records the hit). */
    fun allow(clientIp: String): Boolean {
        val now = clock()
        val w = windows.getOrPut(clientIp) { Window(now, 0) }
        synchronized(w) {
            if (now - w.start >= windowMs) {
                w.start = now
                w.count = 0
            }
            if (w.count >= maxPerWindow) return false
            w.count++
            return true
        }
    }
}
