package mesh.shadowseed.security

import android.content.Context

/**
 * Phase 6: optional allowlist of peer IPs permitted to pull from this seed. An empty allowlist means
 * "open" (serve anyone) — the default for a public seed. Populate it to restrict to known devices.
 */
class PeerAllowlist(private val allowed: Set<String>) {

    /** True if the list is open (empty) or [clientIp] is explicitly allowed. */
    fun isAllowed(clientIp: String): Boolean = allowed.isEmpty() || clientIp in allowed

    companion object {
        private const val PREFS = "shadowseed_node"
        private const val KEY_ALLOWED = "peer_allowlist"

        fun fromPrefs(context: Context): PeerAllowlist {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_ALLOWED, emptySet()) ?: emptySet()
            return PeerAllowlist(raw)
        }

        fun save(context: Context, ips: Set<String>) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_ALLOWED, ips).apply()
        }
    }
}
