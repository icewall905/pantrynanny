package dk.pantrynanny.app.domain

import java.text.Collator
import java.util.Locale

enum class InventorySort(val key: String) {
    STORAGE("storage"),
    CATEGORY("category"),
    NAME("name"),
    EXPIRY("expiry"),
    LOW("low");

    companion object {
        fun fromKey(key: String?): InventorySort = entries.firstOrNull { it.key == key } ?: NAME
    }
}

/** One inventory row reduced to what sorting needs (Room entities stay out of the pure logic). */
data class InvItem(
    val id: String,
    val name: String,
    val categoryId: String?,
    /** Location holding most of the stock (or the default location when empty); null = none. */
    val locationId: String?,
    /** Earliest batch expiry, ISO date (sorts lexicographically); null = none. */
    val earliestExpiry: String?,
    val quantity: Double,
    val minStock: Double?,
)

data class InvLocation(val id: String, val name: String, val sortOrder: Int)
data class InvCategory(val id: String, val name: String, val sortOrder: Int)

/** [title] null = a flat list (no header). [spices] = the trailing "Krydderier" group of the storage sort. */
data class InvSection(val key: String, val title: String?, val items: List<InvItem>, val spices: Boolean = false)

object InventorySorter {
    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("da-DK"))
    private val byName = Comparator<InvItem> { a, b -> collator.compare(a.name, b.name) }

    fun isSpiceCategory(name: String?): Boolean {
        val n = name?.trim()?.lowercase(Locale.ROOT) ?: return false
        return n == "krydderier" || n == "spices" || n == "krydderi" || n == "spice"
    }

    fun isLow(i: InvItem): Boolean = QuantityMath.isLowStock(i.quantity, i.minStock)

    fun sort(
        items: List<InvItem>,
        sort: InventorySort,
        locations: List<InvLocation>,
        categories: List<InvCategory>,
        noneTitle: String = "",
    ): List<InvSection> = when (sort) {
        InventorySort.NAME -> flat(items.sortedWith(byName))
        InventorySort.EXPIRY -> flat(
            items.sortedWith(
                compareBy<InvItem> { it.earliestExpiry == null }.thenBy { it.earliestExpiry.orEmpty() }.then(byName),
            ),
        )
        InventorySort.LOW -> flat(items.sortedWith(compareByDescending<InvItem> { isLow(it) }.then(byName)))
        InventorySort.CATEGORY -> {
            val catById = categories.associateBy { it.id }
            grouped(
                items, byName,
                order = categories.sortedWith(compareBy<InvCategory> { it.sortOrder }.thenBy { it.name.lowercase(Locale.ROOT) }).map { it.id },
                keyOf = { it.categoryId?.takeIf { id -> id in catById } },
                titleOf = { catById[it]?.name },
                prefix = "cat:", noneTitle = noneTitle,
            )
        }
        InventorySort.STORAGE -> {
            val spiceIds = categories.filter { isSpiceCategory(it.name) }.mapTo(HashSet()) { it.id }
            val (spices, rest) = items.partition { it.categoryId in spiceIds }
            val locById = locations.associateBy { it.id }
            val main = grouped(
                rest, byName,
                order = locations.sortedWith(compareBy<InvLocation> { it.sortOrder }.thenBy { it.name.lowercase(Locale.ROOT) }).map { it.id },
                keyOf = { it.locationId?.takeIf { id -> id in locById } },
                titleOf = { locById[it]?.name },
                prefix = "loc:", noneTitle = noneTitle,
            )
            if (spices.isEmpty()) main else main + InvSection("spices", null, spices.sortedWith(byName), spices = true)
        }
    }

    private fun flat(items: List<InvItem>) = if (items.isEmpty()) emptyList() else listOf(InvSection("all", null, items))

    private fun grouped(
        items: List<InvItem>,
        cmp: Comparator<InvItem>,
        order: List<String>,
        keyOf: (InvItem) -> String?,
        titleOf: (String) -> String?,
        prefix: String,
        noneTitle: String,
    ): List<InvSection> {
        val groups = items.groupBy(keyOf)
        val out = ArrayList<InvSection>()
        for (id in order) {
            val g = groups[id] ?: continue
            out += InvSection(prefix + id, titleOf(id).orEmpty(), g.sortedWith(cmp))
        }
        groups[null]?.let { out += InvSection(prefix + "none", noneTitle, it.sortedWith(cmp)) }
        return out
    }

    /** Hidden categories drop out unless a search is active; products without a category are never hidden. */
    fun filterHidden(items: List<InvItem>, hiddenCategoryIds: Set<String>, searching: Boolean): List<InvItem> =
        if (searching || hiddenCategoryIds.isEmpty()) items else items.filter { it.categoryId !in hiddenCategoryIds }

    fun hiddenCount(items: List<InvItem>, hiddenCategoryIds: Set<String>): Int =
        if (hiddenCategoryIds.isEmpty()) 0 else items.count { it.categoryId in hiddenCategoryIds }
}
