package mesh.shadowseed.node

import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Phase 5 entry point for the background seed node. Centralizes starting/stopping [SeedService] and
 * the "keep seeding across reboots" preference that [BootReceiver] consults.
 */
object NodeLifecycle {

    private const val PREFS = "shadowseed_node"
    private const val KEY_PERSIST = "persist_across_reboot"

    fun start(context: Context) {
        val intent = Intent(context, SeedService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, SeedService::class.java))
    }

    fun isPersistenceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PERSIST, false)

    fun setPersistence(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PERSIST, enabled).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
