package mesh.shadowseed.fragment

import org.json.JSONArray
import org.json.JSONObject

/**
 * Describes how a full APK is split into fixed-size chunks so a receiver can fetch the pieces from
 * many nodes in parallel and reassemble + verify the whole.
 *
 * @property versionName  human-readable app version of the APK this manifest describes
 * @property versionCode  monotonic version code (used by the receiver to reject downgrades)
 * @property totalSize    total APK size in bytes
 * @property chunkSize    nominal chunk size in bytes (the final chunk may be smaller)
 * @property apkSha256    hex SHA-256 of the whole assembled APK
 * @property chunkHashes  hex SHA-256 of each chunk, in index order; [chunkHashes].size == chunk count
 */
data class FragmentManifest(
    val versionName: String,
    val versionCode: Int,
    val totalSize: Long,
    val chunkSize: Int,
    val apkSha256: String,
    val chunkHashes: List<String>,
) {
    val chunkCount: Int get() = chunkHashes.size

    /** Byte offset of chunk [index] within the APK. */
    fun offsetOf(index: Int): Long = index.toLong() * chunkSize

    /** Actual byte length of chunk [index] (last chunk is the remainder). */
    fun lengthOf(index: Int): Int {
        val start = offsetOf(index)
        return minOf(chunkSize.toLong(), totalSize - start).toInt()
    }

    fun toJson(): String = JSONObject().apply {
        put("versionName", versionName)
        put("versionCode", versionCode)
        put("totalSize", totalSize)
        put("chunkSize", chunkSize)
        put("apkSha256", apkSha256)
        put("chunkHashes", JSONArray(chunkHashes))
    }.toString()

    companion object {
        fun fromJson(text: String): FragmentManifest {
            val o = JSONObject(text)
            val arr = o.getJSONArray("chunkHashes")
            val hashes = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) hashes += arr.getString(i)
            return FragmentManifest(
                versionName = o.getString("versionName"),
                versionCode = o.getInt("versionCode"),
                totalSize = o.getLong("totalSize"),
                chunkSize = o.getInt("chunkSize"),
                apkSha256 = o.getString("apkSha256"),
                chunkHashes = hashes,
            )
        }
    }
}
