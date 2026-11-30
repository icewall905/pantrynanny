package dk.pantrynanny.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Last "what can we make" response (raw JSON body + ETag) per query string, kept in the app's
 * files dir so the Food tab can show it instantly and then revalidate with If-None-Match.
 * Household data: [clear] on logout / server change. Blocking file IO: call from a background dispatcher.
 */
class RecipeSuggestCache(private val dir: File) {
    @Serializable
    data class Entry(val etag: String? = null, val body: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    /** Bumped by [clear]; a write started under an older generation is dropped (no cross-household leak). */
    @Volatile
    var generation: Long = 0
        private set

    fun read(key: String): Entry? = try {
        val f = file(key)
        if (f.isFile) json.decodeFromString(Entry.serializer(), f.readText()) else null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null // corrupt / old format: treat as empty
    }

    /** Stores [entry] unless the cache was cleared since [expectedGeneration] was read. */
    fun write(key: String, entry: Entry, expectedGeneration: Long = generation) {
        synchronized(lock) {
            if (expectedGeneration != generation) return
            try {
                dir.mkdirs()
                val tmp = File.createTempFile("suggest", ".tmp", dir)
                try {
                    tmp.writeText(json.encodeToString(Entry.serializer(), entry))
                    val target = file(key)
                    if (!tmp.renameTo(target)) {
                        target.delete()
                        tmp.renameTo(target)
                    }
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            } catch (_: IOException) {
                // a cache: losing a write only costs one full download
            }
        }
    }

    /** Forgets every stored list (logout / other server or household). */
    fun clear() {
        synchronized(lock) {
            generation++
            dir.deleteRecursively()
        }
    }

    private fun file(key: String): File = File(dir, sha1(key) + ".json")

    companion object {
        /** Stable key for a query map (order-independent). */
        fun key(query: Map<String, String>): String =
            query.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
