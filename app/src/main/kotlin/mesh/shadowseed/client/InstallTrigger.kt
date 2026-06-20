package mesh.shadowseed.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Hands an assembled APK to the system package installer via a FileProvider content uri. */
object InstallTrigger {

    private const val APK_MIME = "application/vnd.android.package-archive"

    /** Authority must match the FileProvider declared in the manifest. */
    private fun authority(context: Context) = "${context.packageName}.fileprovider"

    /**
     * Launch the system installer for [apk]. The file must live under a path exported by
     * `res/xml/file_paths.xml` (e.g. cacheDir/apk). Adds a NEW_TASK flag so it can be called from a
     * non-Activity context (e.g. the background node service).
     */
    fun install(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(context, authority(context), apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Whether this build is allowed to request package installs (Android 8+ per-source setting). */
    fun canRequestInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()
}
