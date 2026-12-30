package dk.pantrynanny.app.domain.offers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** PantryNanny's structured shopping items against offers. */
class ListUtilsTest {
    private val today = LocalDate.of(2026, 11, 8)

    private fun offer(id: String, store: String, name: String, price: Double, end: String = "2026-11-14", start: String = "2026-11-02") =
        Offer(id = id, storeName = store, productName = name, price = price, validityStart = start, validityEnd = end)

    private val agurkNetto = offer("o1", "Netto", "Agurk", 5.0)
    private val agurkRema = offer("o2", "REMA 1000", "Agurk", 4.0)
    private val skyr = offer("o3", "Lidl", "MADVÆRKET Skyr naturel", 12.5, end = "2026-11-09")
    private val oldKaffe = offer("o4", "Netto", "Kaffe", 30.0, end = "2026-11-07")
    private val offers = indexOffers(listOf(agurkNetto, agurkRema, skyr, oldKaffe))

    private fun enrich(vararg items: ListItem, atStore: String? = null) = enrichItems(items.toList(), offers, atStore, today)

    @Test fun linksByOfferId() {
        val e = enrich(ListItem("1", "MADVÆRKET Skyr naturel", store = "Lidl", price = 12.5, offerId = "o3")).single()
        assertSame(skyr, e.offer)
        assertNull(e.deal)
        assertEquals("Lidl", e.store)
        assertEquals("dairy", e.aisle)
        assertTrue(e.endsSoon)
        assertFalse(e.ended)
        assertEquals(ValidityLabel.EndsTomorrow, e.validityLabel)
    }

    @Test fun linkedOfferTakesStoreAndPriceWhenItemHasNone() {
        val e = enrich(ListItem("1", "Skyr", offerId = "o3")).single()
        assertEquals("Lidl", e.store)
        assertEquals(12.5, e.price!!, 0.0)
    }

    @Test fun itemPriceWins() {
        assertEquals(10.0, enrich(ListItem("1", "Skyr", price = 10.0, offerId = "o3")).single().price!!, 0.0)
    }

    @Test fun endedOfferIsFlagged() {
        val e = enrich(ListItem("1", "Kaffe", store = "Netto", offerId = "o4")).single()
        assertTrue(e.ended)
        assertFalse(e.endsSoon)
    }

    @Test fun vanishedOfferUsesValidUntilOrCountsAsEnded() {
        val withDate = enrich(ListItem("1", "Mælk", store = "Netto", offerId = "gone", offerValidUntil = "2026-11-10T00:00:00Z")).single()
        assertNull(withDate.offer)
        assertFalse(withDate.ended)
        assertTrue(withDate.endsSoon)
        val noDate = enrich(ListItem("2", "Mælk", store = "Netto", offerId = "gone")).single()
        assertTrue(noDate.ended)
        // Offers not loaded yet: don't claim anything.
        assertFalse(enrichItems(listOf(ListItem("3", "Mælk", offerId = "gone")), emptyList(), null, today).single().ended)
    }

    @Test fun unlinkDropsTheOffersStoreAndPrice() {
        val linked = enrich(ListItem("1", "MADVÆRKET Skyr naturel", store = "Lidl", price = 12.5, offerId = "o3")).single()
        assertTrue(isLinked(linked, priceIsSale = true))
        assertEquals(UnlinkPlan(name = null, clearStore = true, clearPrice = true), unlinkPlan(linked, priceIsSale = true))
        // a store of the user's own stays
        val ownStore = enrich(ListItem("2", "Skyr", store = "Netto", price = 12.5, offerId = "o3")).single()
        assertFalse(unlinkPlan(ownStore, priceIsSale = true).clearStore)
        // LifeHub's tag goes too
        val tagged = enrich(ListItem("3", "Agurk (Netto - 5kr)")).single()
        assertTrue(isLinked(tagged, priceIsSale = false))
        assertEquals(UnlinkPlan(name = "Agurk", clearStore = true, clearPrice = true), unlinkPlan(tagged, priceIsSale = false))
        assertFalse(isLinked(enrich(ListItem("4", "agurk")).single(), priceIsSale = false))
    }

    @Test fun plainItemGetsCheapestDeal() {
        val e = enrich(ListItem("1", "agurk")).single()
        assertEquals("Agurk", e.title)
        assertSame(agurkRema, e.deal)
        assertNull(e.store)
        assertEquals(ANY_STORE_KEY, e.storeKey)
        assertSame(agurkNetto, enrich(ListItem("1", "agurk"), atStore = "Netto").single().deal)
    }

    @Test fun dealRules() {
        // A store on the item: no deal hunting.
        assertNull(enrich(ListItem("1", "Agurk", store = "Lidl")).single().deal)
        // Every word must match.
        assertNull(enrich(ListItem("1", "Agurk snack")).single().deal)
        // More than three words is a description, not a product.
        assertNull(enrich(ListItem("1", "agurk agurk agurk agurk")).single().deal)
        // Ended offers don't count.
        assertNull(enrich(ListItem("1", "kaffe")).single().deal)
        assertSame(agurkRema, findDeal("Agurk", offers, today = today))
        assertSame(skyr, findDeal("skyr naturel", offers, today = today))
    }

    @Test fun legacyTaggedNamesStillLink() {
        val e = enrich(ListItem("1", "MADVÆRKET Skyr naturel (Lidl - 12.50kr)")).single()
        assertSame(skyr, e.offer)
        assertEquals("MADVÆRKET Skyr naturel", e.title)
        assertEquals("Lidl", e.store)
        assertEquals(12.5, e.price!!, 0.0)
        // "*" overrides the tag's store.
        assertNull(enrich(ListItem("2", "Agurk (Netto - 5kr)", store = ANY_STORE_VALUE)).single().store)
    }

    @Test fun iconFixesAisle() {
        assertEquals("frozen", enrich(ListItem("1", "Agurk", icon = "🧊")).single().aisle)
        assertEquals("produce", enrich(ListItem("1", "Agurk", icon = "❓")).single().aisle)
    }

    @Test fun groupsByStoreAnyStoreFirstTickedLast() {
        val entries = enrich(
            ListItem("1", "Skyr", store = "Lidl", price = 12.0),
            ListItem("2", "Æbler", store = "Lidl", price = 20.0, checked = true),
            ListItem("3", "Agurk"),
            ListItem("4", "Brød", store = "Netto", price = 15.0),
            ListItem("5", "Mel", store = "Netto", price = 8.0),
        )
        val groups = groupEntries(entries, GroupBy.Store, SortBy.Az)
        assertEquals(listOf(ANY_STORE_KEY, "Netto", "Lidl"), groups.map { it.key })
        assertTrue(groups[0].isAnyStore)
        val lidl = groups[2]
        assertEquals(listOf("Skyr", "Æbler"), lidl.entries.map { it.title })
        assertEquals(1, lidl.open)
        assertEquals(2, lidl.total)
        assertEquals(1, lidl.done)
        assertEquals(0.5f, lidl.progress, 0f)
        assertEquals(12.0, lidl.sum, 0.0)
        assertEquals(23.0, groups[1].sum, 0.0)
        assertEquals("Alle butikker", groups[0].title(GroupBy.Store, OfferLang.Da))
        assertEquals("Netto", groups[1].title(GroupBy.Store, OfferLang.En))
        assertEquals(1 to 5, listProgress(entries))
    }

    @Test fun groupsByAisleInWalkingOrder() {
        val entries = enrich(ListItem("1", "Mælk"), ListItem("2", "Rugbrød"), ListItem("3", "Bananer"), ListItem("4", "Rystekugle"))
        val groups = groupEntries(entries, GroupBy.Aisle, SortBy.Aisle)
        assertEquals(listOf("produce", "bakery", "dairy", "other"), groups.map { it.key })
        assertEquals("Brød & bagning", groups[1].title(GroupBy.Aisle, OfferLang.Da))
    }

    @Test fun sortModes() {
        val entries = enrich(
            ListItem("1", "Æbler", price = 20.0, createdAt = "2026-11-01T10:00:00Z"),
            ListItem("2", "Agurk", price = 5.0, createdAt = "2026-11-03T10:00:00Z"),
            ListItem("3", "Mælk", createdAt = "2026-11-02T10:00:00Z"),
            ListItem("4", "Brød", price = 30.0, createdAt = "2026-11-04T10:00:00Z", checked = true),
        )
        fun order(sort: SortBy) = groupEntries(entries, GroupBy.None, sort).single().entries.map { it.title }
        // Danish collation: Æ after Z; ticked always last.
        assertEquals(listOf("Agurk", "Mælk", "Æbler", "Brød"), order(SortBy.Az))
        assertEquals(listOf("Agurk", "Mælk", "Æbler", "Brød"), order(SortBy.Newest))
        assertEquals(listOf("Æbler", "Agurk", "Mælk", "Brød"), order(SortBy.Price))
        assertEquals(listOf("Agurk", "Æbler", "Mælk", "Brød"), order(SortBy.Aisle))
    }

    @Test fun offersOnListMatchesByIdNameOrTag() {
        val items = listOf(
            ListItem("1", "Skyr", offerId = "o3"),
            ListItem("2", "agurk", store = "Netto"),
            ListItem("3", "Agurk (REMA 1000 - 4kr)", checked = true),
        )
        assertEquals(setOf("o3", "o1"), offersOnList(items, offers))
        assertEquals(setOf("o2"), offersOnList(listOf(ListItem("4", "Agurk (REMA 1000 - 4kr)")), offers))
    }

    @Test fun searchSkipsEndedAndPrefersStore() {
        assertEquals(listOf(agurkRema, agurkNetto), searchOffers(offers, "agurk", today = today))
        assertEquals(listOf(agurkNetto, agurkRema), searchOffers(offers, "agurk", store = "Netto", today = today))
        assertTrue(searchOffers(offers, "kaffe", today = today).isEmpty())
        assertEquals(listOf(agurkRema, agurkNetto), searchOffers(offers, "cucumber", today = today))
    }

    @Test fun estimateShownWhenNoPriceAndNoOffer() {
        val e = enrich(ListItem("1", "Kaffe bønner", estimatedPrice = 25.0, priceSource = "ai", lineTotal = 50.0)).single()
        assertNull(e.price)
        assertEquals(25.0, e.estimate!!, 0.0)
        assertEquals(50.0, e.lineTotal!!, 0.0)
        assertFalse(e.verified)
    }

    @Test fun ownPriceBeatsEstimateAndVerifiedIsFlagged() {
        val e = enrich(ListItem("1", "Brød", price = 20.0, priceSource = "verified", lineTotal = 40.0, estimatedPrice = 99.0)).single()
        assertEquals(20.0, e.price!!, 0.0)
        assertNull(e.estimate)
        assertEquals(40.0, e.lineTotal!!, 0.0)
        assertTrue(e.verified)
    }

    @Test fun localOfferPriceKeepsPrecedenceOverServerEstimate() {
        val e = enrich(ListItem("1", "Agurk", offerId = "o1", estimatedPrice = 30.0, lineTotal = 30.0, priceSource = "ai")).single()
        assertEquals(5.0, e.price!!, 0.0)
        assertNull(e.estimate)
        assertEquals(5.0, e.lineTotal!!, 0.0)
    }

    @Test fun lineTotalFallsBackToPrice() {
        val e = enrich(ListItem("1", "Smør", price = 15.0)).single()
        assertEquals(15.0, e.lineTotal!!, 0.0)
    }

    @Test fun pricesCountPerPiece() {
        assertEquals(12.0, enrich(ListItem("1", "Ginger ale", price = 3.0, pieces = 4.0)).single().lineTotal!!, 0.0)
        assertEquals(12.0, enrich(ListItem("1", "Ginger ale (Netto - 3kr)", pieces = 4.0)).single().lineTotal!!, 0.0)
        assertEquals(12.0, enrich(ListItem("1", "Ginger ale", estimatedPrice = 3.0, pieces = 4.0)).single().lineTotal!!, 0.0)
    }

    @Test fun totalsSumLineTotalsAndFlagEstimates() {
        val exact = enrich(ListItem("1", "Brød", price = 20.0, lineTotal = 40.0), ListItem("2", "Smør", price = 15.0))
        assertEquals(55.0 to false, sumTotals(exact))
        val mixed = enrich(ListItem("1", "Brød", price = 20.0, lineTotal = 40.0), ListItem("2", "Kaffe bønner", estimatedPrice = 25.0, lineTotal = 25.0), ListItem("3", "Salt"))
        assertEquals(65.0 to true, sumTotals(mixed))
        val groups = groupEntries(mixed, GroupBy.None, SortBy.Az)
        assertEquals(65.0, groups.single().sum, 0.0)
        assertTrue(groups.single().estimated)
    }

    @Test fun priceFormatParseRoundTrips() {
        for (v in listOf(1234.5, 25.0, 0.99, 1234567.25, 19.95)) {
            val t = plainPrice(v)
            assertFalse(t.contains('.'))
            assertEquals(v, parsePrice(t)!!, 0.0)
        }
        assertEquals("1234,5", plainPrice(1234.5))
        assertEquals("25", plainPrice(25.0))
        assertEquals(1234.5, parsePrice("1234.5")!!, 0.0)
        assertNull(parsePrice(""))
        assertNull(parsePrice("0"))
    }

    @Test fun endedSalePriceIsIgnoredForTheEstimate() {
        val e = enrich(
            ListItem("1", "Bacon (Netto - 10kr)", store = "Netto", price = 10.0, estimatedPrice = 25.0, priceSource = "ai", lineTotal = 50.0, saleEnded = true),
        ).single()
        assertNull(e.price)
        assertEquals(25.0, e.estimate!!, 0.0)
        assertEquals(50.0, e.lineTotal!!, 0.0)
        assertEquals(10.0, e.endedPrice!!, 0.0)
        assertFalse(e.verified)
        assertTrue(sumTotals(listOf(e)).second)
    }

    @Test fun activeSaleKeepsOfferPrice() {
        val e = enrich(
            ListItem("1", "MADVÆRKET Skyr naturel", store = "Lidl", price = 12.5, offerId = "o3", priceSource = "offer", lineTotal = 12.5),
        ).single()
        assertEquals(12.5, e.price!!, 0.0)
        assertNull(e.estimate)
        assertNull(e.endedPrice)
        assertEquals(12.5, e.lineTotal!!, 0.0)
    }

    @Test fun storeOfferBeatsSetPrice() {
        val e = enrich(
            ListItem("1", "Netto hakket oksekød 8-12%", store = "Netto", price = 55.0, priceSource = "offer", lineTotal = 35.0, storeOfferPrice = 35.0),
        ).single()
        assertEquals(35.0, e.price!!, 0.0)
        assertEquals(55.0, e.endedPrice!!, 0.0)
        assertEquals(35.0, e.lineTotal!!, 0.0)
        assertNull(e.estimate)
    }
}
