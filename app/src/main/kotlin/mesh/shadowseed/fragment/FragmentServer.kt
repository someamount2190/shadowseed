package mesh.shadowseed.fragment

import java.io.File

/**
 * Server-side view of a fragmentable APK: lazily builds the manifest once and serves individual
 * chunks on demand. Held by [mesh.shadowseed.server.HttpSeedServer], which exposes it over HTTP at
 * `/manifest` and `/fragment/{index}`.
 */
class FragmentServer(
    private val apk: File,
    private val versionName: String,
    private val versionCode: Int,
    private val chunkSize: Int = ManifestBuilder.DEFAULT_CHUNK_SIZE,
) {
    /** Built once on first access; the APK is immutable for the process lifetime. */
    val manifest: FragmentManifest by lazy {
        ManifestBuilder.build(apk, versionName, versionCode, chunkSize)
    }

    val manifestJson: String get() = manifest.toJson()

    /** Raw bytes of chunk [index], or null if the index is out of range. */
    fun chunk(index: Int): ByteArray? = ManifestBuilder.readChunk(apk, manifest, index)
}
