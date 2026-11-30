package dk.pantrynanny.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class RecipeSuggestCacheTest {
    private val dir = Files.createTempDirectory("suggest").toFile()

    @Test
    fun roundTripsPerKey() {
        val cache = RecipeSuggestCache(dir)
        val a = RecipeSuggestCache.key(mapOf("show_all" to "true"))
        val b = RecipeSuggestCache.key(mapOf("show_all" to "true", "max_minutes" to "30"))
        assertNull(cache.read(a))
        cache.write(a, RecipeSuggestCache.Entry("\"v1\"", "[]"))
        cache.write(b, RecipeSuggestCache.Entry(null, "[1]"))
        assertEquals(RecipeSuggestCache.Entry("\"v1\"", "[]"), cache.read(a))
        assertEquals("[1]", cache.read(b)?.body)
        cache.write(a, RecipeSuggestCache.Entry("\"v2\"", "[2]"))
        assertEquals("\"v2\"", cache.read(a)?.etag)
    }

    @Test
    fun keyIgnoresOrder() {
        assertEquals(
            RecipeSuggestCache.key(mapOf("a" to "1", "b" to "2")),
            RecipeSuggestCache.key(mapOf("b" to "2", "a" to "1")),
        )
    }

    @Test
    fun corruptFileReadsAsEmpty() {
        val cache = RecipeSuggestCache(dir)
        val k = "x=1"
        cache.write(k, RecipeSuggestCache.Entry("e", "[]"))
        dir.listFiles()!!.forEach { it.writeText("not json") }
        assertNull(cache.read(k))
    }

    @Test
    fun clearForgetsEverythingAndDropsOlderWrites() {
        val cache = RecipeSuggestCache(dir)
        cache.write("a=1", RecipeSuggestCache.Entry("e", "[]"))
        val before = cache.generation
        cache.clear()
        assertNull(cache.read("a=1"))
        // a write that started before the clear (other household) is dropped
        cache.write("a=1", RecipeSuggestCache.Entry("e", "[old]"), before)
        assertNull(cache.read("a=1"))
        cache.write("a=1", RecipeSuggestCache.Entry("e2", "[new]"))
        assertEquals("[new]", cache.read("a=1")?.body)
        assertEquals(1, dir.listFiles()!!.size) // no temp files left behind
    }
}
