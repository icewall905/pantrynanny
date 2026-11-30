package dk.pantrynanny.app.ui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LatestTest {
    @Test
    fun returnsResultForParamsCurrentAtTheEnd() = runBlocking {
        var filter = "30"
        val calls = mutableListOf<String>()
        val (p, r) = latest({ filter }) { f ->
            calls += f
            if (f == "30") filter = "60" // the user changed the filter while the old request ran
            "list-$f"
        }
        assertEquals("60", p)
        assertEquals("list-60", r)
        assertEquals(listOf("30", "60"), calls)
    }

    @Test
    fun singleCallWhenNothingChanges() = runBlocking {
        var n = 0
        val (_, r) = latest({ "x" }) { n++; "ok" }
        assertEquals("ok", r)
        assertEquals(1, n)
    }
}
