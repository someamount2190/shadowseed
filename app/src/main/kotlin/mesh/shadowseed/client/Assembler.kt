package mesh.shadowseed.client

import mesh.shadowseed.fragment.FragmentManifest
import mesh.shadowseed.fragment.Hashing
import java.io.File

/**
 * Reassembles downloaded chunks into a single APK and verifies the whole-file hash.
 *
 * Chunks are expected on disk as `chunk_{index}` files in [workDir] (see [FragmentCollector]).
 * Pure JVM logic so it is unit-testable off-device.
 */
object Assembler {

    sealed interface Result {
        data class Ok(val apk: File) : Result
        data class MissingChunks(val indices: List<Int>) : Result
        data class HashMismatch(val expected: String, val actual: String) : Result
    }

    fun chunkFile(workDir: File, index: Int): File = File(workDir, "chunk_$index")

    /**
     * Concatenate `chunk_0..chunk_{n-1}` from [workDir] into [outApk] and verify against
     * [manifest].apkSha256. Returns [Result.MissingChunks] before writing if any chunk is absent.
     */
    fun assemble(workDir: File, manifest: FragmentManifest, outApk: File): Result {
        val missing = (0 until manifest.chunkCount).filter { !chunkFile(workDir, it).exists() }
        if (missing.isNotEmpty()) return Result.MissingChunks(missing)

        outApk.parentFile?.mkdirs()
        outApk.outputStream().buffered().use { out ->
            for (i in 0 until manifest.chunkCount) {
                chunkFile(workDir, i).inputStream().use { it.copyTo(out) }
            }
        }

        val actual = outApk.inputStream().let(Hashing::sha256Hex)
        if (!actual.equals(manifest.apkSha256, ignoreCase = true)) {
            outApk.delete()
            return Result.HashMismatch(manifest.apkSha256, actual)
        }
        return Result.Ok(outApk)
    }
}
