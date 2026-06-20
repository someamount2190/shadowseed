package mesh.shadowseed.client

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Phase 6: verify a downloaded APK's signing certificate before installing, so a tampered or
 * substituted APK is rejected. The receiver pins the expected signer (typically the running app's
 * own signature, since a seed serves copies of itself) and checks the download matches.
 */
object ApkVerifier {

    /** SHA-256 (hex) of the signing certificate(s) of the APK at [apkPath], or empty if unsigned. */
    @Suppress("DEPRECATION") // GET_SIGNATURES / info.signatures are the pre-API-28 path.
    fun signingCertSha256(context: Context, apkPath: String): List<String> {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apkPath, flags) ?: return emptyList()
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptyList()
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures ?: return emptyList()
        }
        return signatures.map { sha256Hex(it.toByteArray()) }
    }

    /** Signing certificate SHA-256(s) of the currently-running app — used as the pin. */
    fun ownSigningCertSha256(context: Context): List<String> =
        signingCertSha256(context, context.applicationInfo.sourceDir)

    /**
     * True if [apk] is signed by at least one of [expectedCertSha256]. If [expectedCertSha256] is
     * empty, verification is skipped (returns true) — caller decides whether to allow that.
     */
    fun verify(context: Context, apk: File, expectedCertSha256: List<String>): Boolean {
        if (expectedCertSha256.isEmpty()) return true
        val actual = signingCertSha256(context, apk.absolutePath)
        if (actual.isEmpty()) return false
        val expected = expectedCertSha256.map { it.lowercase() }.toSet()
        return actual.any { it.lowercase() in expected }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
