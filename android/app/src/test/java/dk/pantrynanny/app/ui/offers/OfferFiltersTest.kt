package dk.pantrynanny.app.ui.offers

import dk.pantrynanny.app.domain.offers.DateFilter
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.ProductAction
import dk.pantrynanny.app.domain.offers.indexOffers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class OfferFiltersTest {
    private val today = LocalDate.parse("2026-11-30") // Monday
    private val now = Instant.parse("2026-11-30T12:00:00Z")

    private fun offer(
        id: String, name: String, store: String = "Netto", price: Double = 10.0,
        start: String? = "2026-11-28", end: String? = "2026-12-05", created: String? = "2026-11-20T00:00:00Z",
    ) = Offer(id = id, offerId = id, storeName = store, productName = name, price = price,
        validityStart = start, validityEnd = end, createdAt = created)

    private val all = indexOffers(
        listOf(
            offer("1", "Hakket oksekød 8-12%", price = 40.0),
            offer("2", "Agurk", store = "Lidl", price = 5.0, created = "2026-11-30T08:00:00Z"),
            offer("3", "Kaffe bønner", store = "Føtex", price = 50.0, end = "2026-12-01"),
            offer("4", "Gammel ost", end = "2026-11-29"),
            offer("5", "Julebryg", start = "2026-12-03", end = "2026-12-10"),
            offer("6", "Vaskemiddel", store = "Lidl", price = 30.0),
        ),
    )

    private fun run(f: BrowseFilters, hidden: Set<String> = emptySet(), fav: Set<String> = emptySet()) =
        filterOffers(all, f, hidden, fav, today = today, now = now).map { it.offer.id }

    @Test fun endedOffersAreLeftOut() {
        assertFalse("4" in run(BrowseFilters()))
    }

    @Test fun searchAndStores() {
        assertEquals(listOf("2"), run(BrowseFilters(query = "agurk")))
        assertEquals(setOf("2", "6"), run(BrowseFilters(stores = setOf("Lidl"))).toSet())
    }

    @Test fun quickFilters() {
        assertEquals(listOf("2"), run(BrowseFilters(quick = setOf(QuickFilter.New))))
        assertEquals(listOf("5"), run(BrowseFilters(quick = setOf(QuickFilter.Upcoming))))
        assertTrue("3" in run(BrowseFilters(quick = setOf(QuickFilter.Ending))))
        assertEquals(listOf("1"), run(BrowseFilters(quick = setOf(QuickFilter.Favourites)), fav = setOf(favouriteKey("Hakket oksekød 8-12%", "Netto"))))
    }

    @Test fun nonFoodAndDate() {
        assertEquals(listOf("6"), run(BrowseFilters(nonFood = true)))
        assertEquals(listOf("5"), run(BrowseFilters(date = DateFilter.Next)).filter { it == "5" })
        assertFalse("5" in run(BrowseFilters(date = DateFilter.Today)))
    }

    @Test fun hiddenAtStoreOrEverywhere() {
        assertFalse("2" in run(BrowseFilters(), hidden = setOf(hiddenKey("agurk", "lidl"))))
        assertFalse("2" in run(BrowseFilters(), hidden = setOf(hiddenKey("Agurk", null))))
        assertTrue("2" in run(BrowseFilters(), hidden = setOf(hiddenKey("Agurk", "Netto"))))
    }

    @Test fun sortByPrice() {
        // 5 (upcoming) is live too: prices 2:5, 5:10, 6:30, 1:40, 3:50.
        assertEquals(listOf("2", "5", "6", "1", "3"), run(BrowseFilters(sort = OfferSort.Price)))
    }

    @Test fun savedSplit() {
        val actions = listOf(
            ProductAction("a", "Agurk", "Lidl", ProductAction.ACTION_FAVORITE),
            ProductAction("b", "Rugbrød", "Netto", ProductAction.ACTION_FAVORITE),
            ProductAction("c", "Agurk", "Lidl", ProductAction.ACTION_BLACKLIST),
        )
        val s = splitSaved(all, actions, today)
        assertEquals(listOf("2"), s.live.map { it.offer.id })
        assertEquals(listOf("b"), s.offOffer.map { it.id })
    }

    @Test fun percentUnderLimit() {
        assertEquals(25, percentUnder(75.0, 100.0))
        assertEquals(0, percentUnder(120.0, 100.0))
        assertEquals(null, percentUnder(10.0, null))
    }
}
