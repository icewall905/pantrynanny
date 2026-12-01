package dk.pantrynanny.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventorySortTest {
    private val locs = listOf(InvLocation("fridge", "Køleskab", 2), InvLocation("pantry", "Skab", 1))
    private val cats = listOf(InvCategory("dairy", "Mejeri", 2), InvCategory("spice", "Krydderier", 1), InvCategory("dry", "Tørvarer", 3))

    private fun item(id: String, cat: String? = null, loc: String? = null, exp: String? = null, qty: Double = 1.0, min: Double? = null) =
        InvItem(id, id, cat, loc, exp, qty, min)

    private fun ids(s: List<InvSection>) = s.map { it.key to it.items.map { i -> i.id } }

    @Test
    fun storageGroupsByLocationOrderWithSpicesLast() {
        val items = listOf(
            item("a", "dairy", "fridge"), item("b", "dry", "pantry"), item("pepper", "spice", "pantry"),
            item("c", "dry", "pantry"), item("x", "dry", null),
        )
        val s = InventorySorter.sort(items, InventorySort.STORAGE, locs, cats, "Ingen")
        assertEquals(
            listOf("loc:pantry" to listOf("b", "c"), "loc:fridge" to listOf("a"), "loc:none" to listOf("x"), "spices" to listOf("pepper")),
            ids(s),
        )
        assertTrue(s.last().spices)
        assertEquals("Skab", s.first().title)
    }

    @Test
    fun categoryGroupsBySortOrder() {
        val items = listOf(item("a", "dairy"), item("b", "spice"), item("c", "dry"), item("d", null))
        assertEquals(
            listOf("cat:spice" to listOf("b"), "cat:dairy" to listOf("a"), "cat:dry" to listOf("c"), "cat:none" to listOf("d")),
            ids(InventorySorter.sort(items, InventorySort.CATEGORY, locs, cats)),
        )
    }

    @Test
    fun expirySortsEarliestFirstUndatedLast() {
        val items = listOf(item("n"), item("late", exp = "2026-12-30"), item("soon", exp = "2026-12-02"))
        assertEquals(listOf("soon", "late", "n"), InventorySorter.sort(items, InventorySort.EXPIRY, locs, cats)[0].items.map { it.id })
    }

    @Test
    fun lowStockFirstThenName() {
        val items = listOf(item("b"), item("a", qty = 0.0, min = 2.0), item("c", qty = 1.0, min = 2.0))
        assertEquals(listOf("a", "c", "b"), InventorySorter.sort(items, InventorySort.LOW, locs, cats)[0].items.map { it.id })
    }

    @Test
    fun nameSortUsesDanishCollation() {
        val items = listOf(item("Øl"), item("Ål"), item("Apple"), item("Zebra"))
        assertEquals(listOf("Apple", "Zebra", "Øl", "Ål"), InventorySorter.sort(items, InventorySort.NAME, locs, cats)[0].items.map { it.id })
    }

    @Test
    fun hiddenCategoriesFilteredUnlessSearching() {
        val items = listOf(item("a", "dairy"), item("b", "dry"), item("c", null))
        val hidden = setOf("dry")
        assertEquals(listOf("a", "c"), InventorySorter.filterHidden(items, hidden, false).map { it.id })
        assertEquals(3, InventorySorter.filterHidden(items, hidden, true).size)
        assertEquals(1, InventorySorter.hiddenCount(items, hidden))
    }

    @Test
    fun emptyInputGivesNoSections() {
        assertTrue(InventorySorter.sort(emptyList(), InventorySort.STORAGE, locs, cats).isEmpty())
    }

    @Test
    fun sortKeyRoundTrip() {
        InventorySort.entries.forEach { assertEquals(it, InventorySort.fromKey(it.key)) }
        assertEquals(InventorySort.NAME, InventorySort.fromKey("bogus"))
    }
}
