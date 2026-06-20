package mesh.shadowseed.fragment

import mesh.shadowseed.fragment.Hashing.toHex
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Builds a [FragmentManifest] for an APK by splitting it into fixed-size chunks and hashing each.
 * Pure JVM logic (no Android APIs) so it is unit-testable off-device.
 */
object ManifestBuilder {

    const val DEFAULT_CHUNK_SIZE = 256 * 1024 // 256 KB

    /**
     * Read [apk] once, computing the whole-file SHA-256 and a per-chunk SHA-256 in a single pass.
     */
    fun build(
        apk: File,
        versionName: String,
        versionCode: Int,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ): FragmentManifest {
        require(chunkSize > 0) { "chunkSize must be positive" }
        val totalSize = apk.length()
        val whole = MessageDigest.getInstance("SHA-256")
        val chunkDigest = MessageDigest.getInstance("SHA-256")
        val hashes = ArrayList<String>()

        apk.inputStream().buffered().use { input ->
            val buf = ByteArray(chunkSize)
            while (true) {
                val read = input.readNBytesCompat(buf, chunkSize)
                if (read <= 0) break
                whole.update(buf, 0, read)
                chunkDigest.update(buf, 0, read)
                hashes += chunkDigest.digest().toHex() // digest() also resets the instance
            }
        }

        return FragmentManifest(
            versionName = versionName,
            versionCode = versionCode,
            totalSize = totalSize,
            chunkSize = chunkSize,
            apkSha256 = whole.digest().toHex(),
            chunkHashes = hashes,
        )
    }

    /** Read exactly one chunk ([index]) of [apk] as a byte array, or null if [index] is out of range. */
    fun readChunk(apk: File, manifest: FragmentManifest, index: Int): ByteArray? {
        if (index < 0 || index >= manifest.chunkCount) return null
        val length = manifest.lengthOf(index)
        val out = ByteArray(length)
        RandomAccessFile(apk, "r").use { raf ->
            raf.seek(manifest.offsetOf(index))
            raf.readFully(out)
        }
        return out
    }

    /**
     * Fill [buf] with up to [len] bytes, looping until EOF or full. Returns bytes read.
     * (Equivalent to InputStream.readNBytes, which is API 33+ on Android.)
     */
    private fun java.io.InputStream.readNBytesCompat(buf: ByteArray, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = read(buf, total, len - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
