package dk.pantrynanny.app.domain.offers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceCompareTest {
    private var n = 0
    private fun offer(store: String, name: String, price: Double, kg: Double? = null, l: Double? = null, qty: String? = null) =
        Offer(id = "${n++}", storeName = store, productName = name, price = price, pricePerKg = kg, pricePerL = l, quantity = qty)

    @Test fun findsCheaperSameProduct() {
        val lidl = offer("Lidl", "KIMS Chips", 25.0, kg = 159.33)
        val netto = offer("Netto", "KiMs chips", 16.0, kg = 96.0)
        val c = SameProductIndex(listOf(lidl, netto)).cheaperElsewhere(lidl)
        assertNotNull(c)
        assertEquals("Netto", c!!.offer.storeName)
        assertEquals("Netto has this for 96 kr/kg", c.label(OfferLang.En))
        assertEquals("Netto har den til 96 kr/kg", c.label(OfferLang.Da))
        assertNull(SameProductIndex(listOf(lidl, netto)).cheaperElsewhere(netto))
    }

    @Test fun ignoresDifferentProductsAndPackSizes() {
        val milk = offer("REMA 1000", "Arla mælk", 15.0, l = 15.0)
        val lacto = offer("Netto", "Arla Lactofree mælk", 14.0, l = 14.0)
        assertNull(SameProductIndex(listOf(milk, lacto)).cheaperElsewhere(milk))
        // No unit price and different pack sizes: not comparable.
        val a = offer("Netto", "Kleenex", 12.0, qty = "8 pk")
        val b = offer("Lidl", "Kleenex", 8.0, qty = "4 pk")
        assertNull(SameProductIndex(listOf(a, b)).cheaperElsewhere(a))
    }

    @Test fun bundleMatchesSubset() {
        val rema = offer("REMA 1000", "KiMs Chips eller snacks", 20.0, kg = 100.0)
        val netto = offer("Netto", "KiMs chips", 16.0, kg = 96.0)
        assertEquals("Netto", SameProductIndex(listOf(rema, netto)).cheaperElsewhere(rema)?.offer?.storeName)
    }

    @Test fun storeBrandsAreIgnored() {
        val lidl = offer("Lidl", "MADVÆRKET Kyllingebrystfilet", 50.0, kg = 111.0, qty = "450 g")
        val netto = offer("Netto", "Kyllingebrystfilet", 25.0, kg = 62.5, qty = "400 g")
        assertEquals("Netto", SameProductIndex(listOf(lidl, netto)).cheaperElsewhere(lidl)?.offer?.storeName)
    }

    @Test fun bundleMatchesOnlyOneVariant() {
        // A store brand turned generic must not price a branded bundle variant.
        val bundle = offer("Netto", "Peter Larsen Kaffe eller Café Noir formalet kaffe", 45.0, kg = 112.5, qty = "400 g")
        val bellarom = offer("Lidl", "BELLAROM Formalet kaffe", 40.0, kg = 99.88, qty = "400 g")
        assertNull(SameProductIndex(listOf(bundle, bellarom)).cheaperElsewhere(bundle))
        // Lone brand in a three-way bundle doesn't borrow the last word.
        val cheasy = offer("Lidl", "CHEASY/PUCK Skyr eller græsk-inspireret yoghurt", 20.0, qty = "1 kg")
        val plain = offer("Netto", "Cheasy yoghurt", 8.0, qty = "1 l")
        assertNull(SameProductIndex(listOf(cheasy, plain)).cheaperElsewhere(cheasy))
        // Two-way bundle with shared brand and product word.
        val rema = offer("REMA 1000", "Pågen eller Signatur brød", 15.0, kg = 37.5, qty = "400 g")
        val lidlBread = offer("Lidl", "PÅGEN Brød", 12.0, kg = 30.0, qty = "400 g")
        assertEquals("Lidl", SameProductIndex(listOf(rema, lidlBread)).cheaperElsewhere(rema)?.offer?.storeName)
    }

    @Test fun samePackWrittenDifferently() {
        val a = offer("REMA 1000", "Coca-Cola", 10.0, qty = "33 cl")
        val b = offer("Lidl", "COCA-COLA", 6.0, qty = "330 ml")
        assertNotNull(SameProductIndex(listOf(a, b)).cheaperElsewhere(a))
    }

    @Test fun nonFoodIsNotCompared() {
        val a = offer("Netto", "Hjemmesko", 79.0)
        val b = offer("Lidl", "LUPILU Hjemmesko", 50.0)
        assertNull(SameProductIndex(listOf(a, b)).cheaperElsewhere(a))
    }

    @Test fun plansCheapestTrip() {
        val offers = listOf(
            offer("Netto", "Agurk", 5.0), offer("REMA 1000", "Agurk", 7.0),
            offer("Netto", "Kaffe", 40.0, kg = 80.0), offer("REMA 1000", "Kaffe", 30.0, kg = 60.0),
            offer("Lidl", "Bananer", 2.0),
        )
        val indexed = indexOffers(offers)
        val entries = enrichItems(listOf(ListItem("1", "Agurk"), ListItem("2", "Kaffe"), ListItem("3", "Bananer")), indexed, null)
        val plan = planTrip(entries, indexed)!!
        assertEquals(3, plan.pricedItems)
        assertEquals("REMA 1000", plan.stores.first().store) // 37 vs Netto 45, both cover 2
        assertEquals(37.0, plan.stores.first().total, 0.01)
        assertEquals(listOf("Bananer"), plan.stores.first().missing)
        assertEquals(37.0, plan.splitTotal, 0.01) // agurk 5 + kaffe 30 + bananer 2
        assertTrue(plan.splitStores == 3)
    }
}
