package mesh.shadowseed.fragment

import mesh.shadowseed.client.Assembler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Exercises the device-independent core of the A -> B -> C chain: split an APK-like blob into
 * chunks, write each chunk out (as a node would serve it), then reassemble + verify on the receiver.
 */
class FragmentRoundTripTest {

    private fun tempDir(): File = Files.createTempDirectory("shadowseed").toFile()

    @Test
    fun splitThenAssembleReproducesOriginal() {
        val work = tempDir()
        val src = File(work, "source.apk")
        // Deterministic, not chunk-aligned (3.5 chunks at 1 KB) to exercise the short final chunk.
        val payload = ByteArray(3584) { (it * 31 + 7).toByte() }
        src.writeBytes(payload)

        val manifest = ManifestBuilder.build(src, "1.0", 1, chunkSize = 1024)
        assertEquals(4, manifest.chunkCount)
        assertEquals(512, manifest.lengthOf(3)) // last chunk is the remainder

        // Simulate the receiver writing each fetched, hash-verified chunk to disk.
        val received = tempDir()
        for (i in 0 until manifest.chunkCount) {
            val chunk = ManifestBuilder.readChunk(src, manifest, i)!!
            assertEquals(manifest.chunkHashes[i], Hashing.sha256Hex(chunk))
            Assembler.chunkFile(received, i).writeBytes(chunk)
        }

        val out = File(received, "assembled.apk")
        val result = Assembler.assemble(received, manifest, out)
        assertTrue("expected Ok but was $result", result is Assembler.Result.Ok)
        assertArrayEquals(payload, out.readBytes())
    }

    @Test
    fun missingChunkIsReported() {
        val work = tempDir()
        val src = File(work, "source.apk")
        src.writeBytes(ByteArray(2048) { it.toByte() })
        val manifest = ManifestBuilder.build(src, "1.0", 1, chunkSize = 1024)

        val received = tempDir()
        Assembler.chunkFile(received, 0).writeBytes(ManifestBuilder.readChunk(src, manifest, 0)!!)
        // Deliberately omit chunk 1.

        val result = Assembler.assemble(received, manifest, File(received, "out.apk"))
        assertTrue(result is Assembler.Result.MissingChunks)
        assertEquals(listOf(1), (result as Assembler.Result.MissingChunks).indices)
    }
}
