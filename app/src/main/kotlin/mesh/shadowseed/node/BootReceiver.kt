package mesh.shadowseed.node

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Phase 5: restart the seed node after a reboot, but only if the user opted into persistence
 * (see [NodeLifecycle.setPersistence]). Without that opt-in this receiver does nothing.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!NodeLifecycle.isPersistenceEnabled(context)) return
        Log.i("BootReceiver", "restarting seed node after boot")
        NodeLifecycle.start(context)
    }
}
