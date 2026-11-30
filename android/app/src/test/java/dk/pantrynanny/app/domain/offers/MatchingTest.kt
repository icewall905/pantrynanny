package dk.pantrynanny.app.domain.offers

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

class MatchingTest {
    private val today = LocalDate.of(2026, 11, 8)

    @Test fun normalizeKeepsDanishLetters() {
        assertEquals("økologiske æg creme", normalize("ØKOLOGISKE Æg, Crème!"))
        assertEquals("cafe", normalize("Café"))
    }

    @Test fun parsesOfferTaggedNames() {
        val p = parseItemName("MAMMEN Hytteost (Lidl - 14.95kr)")
        assertEquals("MAMMEN Hytteost", p.title)
        assertEquals("Lidl", p.store)
        assertEquals(14.95, p.price!!, 0.001)
        assertNull(parseItemName("agurk").store)
        assertEquals("Agurk", parseItemName("agurk").title)
        assertEquals(12.5, parseItemName("Skyr (Netto - 12,50kr)").price!!, 0.001)
    }

    @Test fun offerItemNameMatchesServerLabel() {
        val o = Offer(productName = "Baguette", storeName = "Lidl", price = 5.0)
        assertEquals("Baguette (Lidl - 5kr)", offerItemName(o))
        assertEquals("baguette", offerListKey(offerItemName(o)))
    }

    @Test fun classifiesAisles() {
        assertEquals("dairy", classifyAisle("Skæreost 45+"))
        assertEquals("meat", classifyAisle("Hakket oksekød"))
        assertEquals("other", classifyAisle("Rystekugle"))
        assertEquals("fish", classifyAisle("Rystekugle", aiAisle = "fish"))
        assertEquals("other", classifyAisle("Rystekugle", aiAisle = "nonsense"))
    }

    @Test fun aislesHaveWalkingOrderAndBothLanguages() {
        assertEquals(ALL_AISLES.size, ALL_AISLES.map { it.order }.toSet().size)
        assertEquals(listOf("produce", "bakery", "meat"), AISLES_WALKING_ORDER.take(3).map { it.id })
        assertEquals("other", AISLES_WALKING_ORDER.last().id)
        assertEquals("Mejeri & æg", AISLE_BY_ID["dairy"]!!.name(OfferLang.Da))
        assertEquals("Dairy & eggs", AISLE_BY_ID["dairy"]!!.name(OfferLang.En))
        assertEquals(0xFF000000L, AISLE_BY_ID["dairy"]!!.color and 0xFF000000L)
        assertTrue(aisleRank("produce") < aisleRank("frozen"))
        assertEquals(99, aisleRank("nope"))
    }

    @Test fun searchUsesSynonymsAndShortWordRules() {
        val coffee = Offer(productName = "BKI Extra kaffe", storeName = "Lidl")
        val pate = Offer(productName = "Postej", storeName = "Netto")
        val idx = indexOffers(listOf(coffee, pate))
        assertTrue(scoreOffer(tokenize("coffee"), idx[0].nameNorm, idx[0].haystack) > 0)
        assertEquals(0, scoreOffer(tokenize("ost"), idx[1].nameNorm, idx[1].haystack))
    }

    @Test fun fuzzySearchToleratesTypos() {
        val idx = indexOffers(listOf(Offer(productName = "Kyllingebryst", storeName = "Netto")))[0]
        assertEquals(0, scoreOffer(tokenize("kyllimg"), idx.nameNorm, idx.haystack))
        assertTrue(scoreOffer(tokenize("kyllimg"), idx.nameNorm, idx.haystack, fuzzy = true) > 0)
        // English typo goes through the synonym list.
        val coffee = indexOffers(listOf(Offer(productName = "Kaffe", storeName = "Lidl")))[0]
        assertTrue(scoreOffer(tokenize("cofee"), coffee.nameNorm, coffee.haystack, fuzzy = true) > 0)
        assertTrue(levenshteinWithin1("mælk", "mæk"))
        assertFalse(levenshteinWithin1("mælk", "mk"))
    }

    @Test fun validityLabels() {
        assertEquals(ValidityLabel.LastDay, validity("2026-11-01T00:00:00.000Z", "2026-11-08T00:00:00.000Z", today).label)
        assertEquals(ValidityLabel.StartsTomorrow, validity("2026-11-09T00:00:00.000Z", "2026-11-15T00:00:00.000Z", today).label)
        assertTrue(validity(null, "2026-11-07T00:00:00.000Z", today).daysLeft!! < 0)
        assertEquals(ValidityLabel.DaysLeft(3), validity(null, "2026-11-11", today).label)
        assertEquals(ValidityLabel.StartsOn(DayOfWeek.WEDNESDAY), validity("2026-11-11", null, today).label)
        assertEquals(ValidityLabel.LongRunning, validity(null, "2027-02-01", today).label)
        assertEquals(Tone.Urgent, validity(null, "2026-11-09", today).tone)
        assertTrue(validity(null, "2026-11-10", today).endsSoon)
    }

    @Test fun offerDaysAreReadInDanishTime() {
        val dec5 = LocalDate.of(2026, 12, 5)
        assertEquals(dec5, dayOf("2026-12-04T23:00:00+00:00"))
        assertEquals(dec5, dayOf("2026-12-05T00:00:00+01:00"))
        assertEquals(dec5, dayOf("2026-12-04 23:00:00+00"))
        assertEquals(dec5, dayOf("2026-12-05"))
        assertEquals(dec5, dayOf("2026-12-05T00:00:00.000Z"))
        assertEquals(LocalDate.of(2026, 7, 5), dayOf("2026-07-04T22:00:00+00:00"))
        assertEquals(LocalDate.of(2026, 12, 4), dayOf("2026-12-04T23:00:00+00:00", java.time.ZoneOffset.UTC))
        assertNull(dayOf("nonsense-date"))
        // Ends Dec 5 (sent as UTC the evening before): on Dec 5 it is the last day, not ended.
        val v = validity(null, "2026-12-04T23:00:00+00:00", dec5)
        assertEquals(ValidityLabel.LastDay, v.label)
        assertFalse(v.ended)
        val e = enrichItems(
            listOf(ListItem("1", "Mælk", store = "Netto", offerId = "gone", offerValidUntil = "2026-12-04T23:00:00+00:00")),
            emptyList(), null, dec5,
        ).single()
        assertFalse(e.ended)
        assertTrue(e.endsSoon)
    }

    @Test fun timestampsWithOffsets() {
        val now = Instant.parse("2026-11-08T12:00:00Z")
        assertEquals(RelativeAge.Hours(2), relativeAge("2026-11-08T10:00:00+00:00", now))
        assertEquals(RelativeAge.Hours(2), relativeAge("2026-11-08T11:00:00+01:00", now))
        assertTrue(isNewOffer(Offer(createdAt = "2026-11-08T00:00:00+00:00"), now = now))
        assertTrue(isNewOffer(Offer(createdAt = "2026-11-08T01:00:00+01:00"), now = now))
        assertFalse(isNewOffer(Offer(createdAt = "2026-11-01T00:00:00+01:00"), now = now))
        assertEquals(Instant.parse("2026-11-08T00:00:00Z"), parseInstant("2026-11-08T01:00:00.123456+01:00")!!.minusNanos(123_456_000))
    }

    @Test fun validityTextInBothLanguages() {
        assertEquals("Sidste dag", ValidityLabel.LastDay.text(OfferLang.Da))
        assertEquals("Last day", ValidityLabel.LastDay.text(OfferLang.En))
        assertEquals("3 dage tilbage", ValidityLabel.DaysLeft(3).text(OfferLang.Da))
        assertEquals("Until 20 Nov", ValidityLabel.Until(LocalDate.of(2026, 11, 20)).text(OfferLang.En))
        assertTrue(ValidityLabel.Until(LocalDate.of(2026, 11, 20)).text(OfferLang.Da).startsWith("Til 20."))
        assertEquals("", ValidityLabel.None.text(OfferLang.Da))
        assertEquals(OfferLang.En, OfferLang.from(java.util.Locale.UK))
        assertEquals(OfferLang.Da, OfferLang.from(java.util.Locale.GERMANY))
    }

    @Test fun relativeAges() {
        val now = Instant.parse("2026-11-08T12:00:00Z")
        assertEquals(RelativeAge.Minutes(5), relativeAge("2026-11-08T11:55:00Z", now))
        assertEquals(RelativeAge.Hours(2), relativeAge("2026-11-08T10:00:00Z", now))
        assertEquals(RelativeAge.Days(3), relativeAge("2026-11-05T12:00:00Z", now))
        assertNull(relativeAge("garbage", now))
        assertTrue(isNewOffer(Offer(createdAt = "2026-11-08T00:00:00Z"), now = now))
    }

    @Test fun unitPriceAndKr() {
        assertEquals(UnitPrice(96.0, "kg"), bestUnitPrice(Offer(price = 16.0, pricePerKg = 96.0)))
        assertEquals(UnitPrice(5.0, "stk"), bestUnitPrice(Offer(price = 20.0, pricePerItem = 5.0)))
        assertNull(bestUnitPrice(Offer(price = 20.0, pricePerItem = 20.0)))
        assertEquals("12,50", formatKr(12.5))
        assertEquals("12", formatKr(12.0))
        assertEquals("–", formatKr(null))
    }

    @Test fun storeColours() {
        assertEquals(0xFFFACC15, storeColor("Netto"))
        val unknown = storeColor("Some Shop")
        assertEquals(unknown, storeColor("some shop "))
        assertEquals(0xFF000000L, unknown and 0xFF000000L)
        assertEquals(0xFFFF0000L, hsvToArgb(0f, 1f, 1f))
        assertEquals(0xFF0000FFL, hsvToArgb(240f, 1f, 1f))
    }

    @Test fun nonFoodAndAntiInflammatory() {
        assertTrue(Offer(productName = "Toiletpapir").isNonFood())
        assertFalse(Offer(productName = "Kildevand").isNonFood())
        assertTrue(Offer(productName = "Laksefileter").isAntiInflammatory())
        assertFalse(Offer(productName = "Bacon i skiver").isAntiInflammatory())
        assertEquals("Fisk & skaldyr", ANTI_INFLAM_BY_ID["fish"]!!.name(OfferLang.Da))
        assertTrue(ANTI_INFLAM_GROUPS.all { it.whyDa != it.whyEn })
    }

    @Test fun decodesContractJson() {
        val json = Json { ignoreUnknownKeys = true }
        val body = """
            {"offers":[{"id":"5b0c1d2e-0000-4000-8000-000000000001","offer_id":"abc123","store_name":"Netto",
              "product_name":"Agurk","description":null,"price":"5.00","quantity":"1 stk",
              "validity_start":"2026-11-02T00:00:00Z","validity_end":"2026-11-08T00:00:00Z","created_at":null,
              "image_url":"/api/offers/image?url=x","logo_url":null,"price_per_kg":null,"price_per_l":null,
              "price_per_can":null,"price_per_item":5,"ai_aisle":"produce","extra":1}],
             "freshness":{"Netto":"2026-11-08T06:00:00Z"},"fetchedAt":null}
        """.trimIndent()
        val r = json.decodeFromString(BrowseResponse.serializer(), body)
        val o = r.offers.single()
        assertEquals("5b0c1d2e-0000-4000-8000-000000000001", o.id)
        assertEquals("abc123", o.offerId)
        assertEquals(5.0, o.price!!, 0.0)
        assertEquals(5.0, o.pricePerItem!!, 0.0)
        assertEquals("produce", o.aisle())
        val deal = json.decodeFromString(Deal.serializer(), """{"id":12,"monitor_id":3,"product_name":"Kaffe","raw_price_dkk":"39.95"}""")
        assertEquals("12", deal.id)
        assertEquals("3", deal.monitorId)
        assertEquals(39.95, deal.asOffer().price!!, 0.001)
        val action = json.decodeFromString(
            ProductAction.serializer(),
            """{"id":"u1","product_name":"Kaffe","store_name":null,"action":"blacklist","created_at":"2026-11-08T00:00:00Z"}""",
        )
        assertEquals(ProductAction.ACTION_BLACKLIST, action.action)
        val monitor = json.decodeFromString(Monitor.serializer(), """{"id":7,"name":"Kaffe","enabled":false,"maxPriceDkk":"40"}""")
        assertEquals(40.0, monitor.maxPriceDkk!!, 0.0)
    }
}
