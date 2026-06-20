package mesh.shadowseed.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mesh.shadowseed.fragment.FragmentManifest
import mesh.shadowseed.fragment.Hashing
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * Receiver-side downloader: pulls the fragment manifest from any reachable node, then fetches the
 * chunks in parallel across all known nodes, verifying each chunk's SHA-256 before keeping it.
 *
 * Resume + dedup (Phase 6): a chunk already on disk whose hash matches the manifest is not
 * re-fetched, so an interrupted download continues where it left off.
 *
 * @param workDir scratch directory where verified `chunk_{index}` files are written.
 */
class FragmentCollector(
    private val workDir: File,
    private val maxConcurrent: Int = 6,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 15_000,
) {
    data class Progress(val have: Int, val total: Int)

    init {
        workDir.mkdirs()
    }

    /** Fetch + parse the fragment manifest from the first node that answers. Null if none do. */
    suspend fun fetchManifest(nodes: List<String>): FragmentManifest? = withContext(Dispatchers.IO) {
        for (base in nodes) {
            val bytes = runCatching { httpGet("$base/manifest") }.getOrNull()
            if (bytes != null) {
                val parsed = runCatching { FragmentManifest.fromJson(String(bytes, Charsets.UTF_8)) }.getOrNull()
                if (parsed != null) return@withContext parsed
            }
        }
        null
    }

    /**
     * Download every chunk in [manifest] from [nodes], verifying hashes. Returns true if all chunks
     * are present and verified on disk afterward. Safe to call repeatedly to resume.
     */
    suspend fun collect(
        nodes: List<String>,
        manifest: FragmentManifest,
        onProgress: (Progress) -> Unit = {},
    ): Boolean = coroutineScope {
        require(nodes.isNotEmpty()) { "no nodes to fetch from" }
        val total = manifest.chunkCount
        val done = AtomicInteger(0)
        val gate = Semaphore(maxConcurrent)

        // Count chunks already satisfied so progress starts where a prior run left off.
        for (i in 0 until total) {
            if (chunkSatisfied(manifest, i)) done.incrementAndGet()
        }
        onProgress(Progress(done.get(), total))

        val jobs = (0 until total).map { index ->
            async(Dispatchers.IO) {
                if (chunkSatisfied(manifest, index)) return@async true
                gate.withPermit {
                    val ok = fetchChunkWithFailover(nodes, manifest, index)
                    if (ok) onProgress(Progress(done.incrementAndGet(), total))
                    ok
                }
            }
        }
        jobs.awaitAll().all { it }
    }

    /** Try each node in turn (offset by index for load spreading) until one yields a valid chunk. */
    private fun fetchChunkWithFailover(nodes: List<String>, manifest: FragmentManifest, index: Int): Boolean {
        val expected = manifest.chunkHashes[index]
        val n = nodes.size
        for (attempt in 0 until n) {
            val base = nodes[(index + attempt) % n]
            val bytes = runCatching { httpGet("$base/fragment/$index") }.getOrNull() ?: continue
            if (Hashing.sha256Hex(bytes).equals(expected, ignoreCase = true)) {
                val tmp = File(workDir, "chunk_${index}.part")
                tmp.writeBytes(bytes)
                tmp.renameTo(Assembler.chunkFile(workDir, index)) // atomic-ish swap into place
                return true
            }
        }
        return false
    }

    /** A chunk is satisfied if its file exists and its content hashes to the manifest value. */
    private fun chunkSatisfied(manifest: FragmentManifest, index: Int): Boolean {
        val f = Assembler.chunkFile(workDir, index)
        if (!f.exists() || f.length() != manifest.lengthOf(index).toLong()) return false
        return Hashing.sha256Hex(f.readBytes()).equals(manifest.chunkHashes[index], ignoreCase = true)
    }

    private fun httpGet(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("HTTP ${conn.responseCode} for $url")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
