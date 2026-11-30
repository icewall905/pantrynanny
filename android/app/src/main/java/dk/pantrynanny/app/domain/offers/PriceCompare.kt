package dk.pantrynanny.app.domain.offers

import java.time.LocalDate

// Ported from LifeHub's PriceCompare.kt.
// Same product at several stores: "Netto has this for 29 kr", and the cheapest shopping trip.
//
// Two offers are the same product when their meaningful name words (no numbers, units, filler
// or chain names) are identical. An "X eller Y" bundle also matches a plain offer whose words it
// contains and whose pack is of a similar size ("KiMs chips eller snacks" can borrow the price of
// "KiMs chips"), never the other way round: a plain product isn't priced by a bundle that may mean
// another variant. "Arla mælk" never matches "Arla Lactofree mælk". Prices are compared per kg or per litre when both offers have
// one, otherwise only when the pack sizes read the same.

private val COMPARE_STOP = setOf(
    "eller", "med", "og", "til", "fra", "uden", "dansk", "danske", "flere", "varianter", "pr", "stk", "pcs", "ass", "the", "for", "per",
    "mini", "maxi", "stor", "store", "lille", "gram", "liter", "pakke", "fx", "valgfri", "forskellige", "sorter", "frit", "valg",
)
private val CHAIN_WORDS = setOf(
    "netto", "rema", "lidl", "føtex", "fotex", "bilka", "coop", "365discount", "kvickly", "superbrugsen", "brugsen", "meny", "spar", "aldi",
    "løvbjerg", "lovbjerg", "min", "købmand",
)

/**
 * Store brands: a chain's own label says nothing about the product, so "MADVÆRKET Hakket oksekød"
 * (Lidl) is compared with "REMA 1000 Hakket dansk oksekød". Removed as whole phrases.
 */
private val STORE_BRANDS = listOf(
    // Lidl
    "madværket", "deluxe", "milbona", "favorina", "freshona", "pålægsslagteren", "chef select", "tastino", "belbake", "havblå",
    "combino", "bellarom", "alesto", "primadonna", "harvest basket", "cien", "ocean sea", "formil", "crownfield", "dulano selection",
    "dulano", "fin carré", "bon gelati", "gelatelli", "snack day", "solevita", "freeway", "pilos", "nixe", "vitasia", "kania",
    "italiamo", "eridanous", "mcennedy", "sondey", "baresa", "envia", "golden bridge", "trattoria alfredo", "w5", "livarno",
    "parkside", "silvercrest", "esmara", "lupilu", "floralys",
    // Netto, Coop, Salling
    "premieur", "princip", "øgo", "änglamark", "x tra", "salling", "budget",
).map { " ${normalize(it)} " }

/** The words that identify a product across stores. */
fun compareTokens(productName: String?): Set<String> {
    var text = " ${normalize(productName)} "
    for (b in STORE_BRANDS) text = text.replace(b, " ")
    return text.trim().split(' ')
        .filter { w -> w.length >= 3 && w.none { it.isDigit() } && w !in COMPARE_STOP && w !in CHAIN_WORDS }
        .toSet()
}

private val BUNDLE_SPLIT = Regex("""\s+eller\s+|/|,""", RegexOption.IGNORE_CASE)

/** "X eller Y", "X, Y" or Lidl's "X/Y": the offer covers several products. */
private fun isBundle(productName: String?) = BUNDLE_SPLIT.split(productName.orEmpty()).count { it.isNotBlank() } > 1

/**
 * The products a bundle stands for, as token sets: "KiMs chips eller snacks" → {kims, chips},
 * {snacks}. In a two-way bundle a one-word alternative borrows the name's first and last word,
 * so "Pågen eller Signatur brød" also yields {pågen, brød}.
 */
internal fun bundleVariants(productName: String?): List<Set<String>> {
    val parts = BUNDLE_SPLIT.split(productName.orEmpty()).map(::compareTokens).filter { it.isNotEmpty() }
    if (parts.size < 2) return emptyList()
    val first = normalize(productName).split(' ').firstOrNull { it in compareTokens(productName) }
    val last = normalize(productName).split(' ').lastOrNull { it in compareTokens(productName) }
    // Only a two-way bundle shares its brand and product word ("Pågen eller Signatur brød");
    // in "CHEASY/PUCK Skyr eller græsk yoghurt" the lone "CHEASY" must not borrow "yoghurt".
    if (parts.size != 2) return parts
    return parts.map { if (it.size == 1) it + listOfNotNull(first, last) else it }
}

/** Never compared across stores: generic non-food names ("Hjemmesko", "Lanterne") are different products. */
private val NO_COMPARE_AISLES = setOf("home", "clothes", "tech", "toys", "flowers")

private val PACK = Regex("""(\d+(?:[.,]\d+)?)\s*(kg|g|l|cl|ml)\b""")

/** Pack size in grams or millilitres, when the quantity text says it. */
internal fun packAmount(quantity: String?): Double? {
    val m = PACK.find(quantity.orEmpty().lowercase()) ?: return null
    val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    return n * when (m.groupValues[2]) { "kg", "l" -> 1000.0; "cl" -> 10.0; else -> 1.0 }
}

/** Packs within a factor of two of each other (unknown sizes don't block a match). */
private fun similarPack(a: String?, b: String?): Boolean {
    val x = packAmount(a) ?: return true
    val y = packAmount(b) ?: return true
    return maxOf(x, y) <= 2 * minOf(x, y)
}

data class ComparablePrice(val mine: Double, val theirs: Double, val unit: String?)

/** Prices of two offers on the same footing, or null when they can't be compared fairly. */
fun comparePrices(a: Offer, b: Offer): ComparablePrice? {
    if (a.pricePerKg != null && b.pricePerKg != null) return ComparablePrice(a.pricePerKg, b.pricePerKg, "kg")
    if (a.pricePerL != null && b.pricePerL != null) return ComparablePrice(a.pricePerL, b.pricePerL, "l")
    val pa = a.price ?: return null
    val pb = b.price ?: return null
    val qa = packAmount(a.quantity)
    val qb = packAmount(b.quantity)
    val samePack = if (qa != null && qb != null) kotlin.math.abs(qa - qb) < 0.5 else normalize(a.quantity) == normalize(b.quantity)
    if (!samePack) return null
    return ComparablePrice(pa, pb, null)
}

/**
 * A cheaper offer for the same product at another store. [unit] is "kg", "l" or null (same pack).
 * Text: [CheaperElsewhere.label] / [CheaperElsewhere.short] in OfferText.kt.
 */
data class CheaperElsewhere(val offer: Offer, val price: Double, val unit: String?, val saving: Double)

/** Same-product lookups over the current offers. [today] decides which offers are still live. */
class SameProductIndex(offers: List<Offer>, private val today: LocalDate = LocalDate.now()) {
    private class Item(val offer: Offer, val tokens: Set<String>)

    private fun comparable(o: Offer) = o.validity(today).live && (o.price ?: 0.0) > 0 && o.aisle() !in NO_COMPARE_AISLES

    private val items = offers.filter(::comparable)
        .map { Item(it, compareTokens(it.productName)) }
        .filter { it.tokens.isNotEmpty() }
    private val byWord = HashMap<String, MutableList<Item>>().apply {
        for (i in items) for (w in i.tokens) getOrPut(w) { mutableListOf() }.add(i)
    }

    /** Does [other] count as the same product as an offer with these tokens (or bundle variants)? */
    private fun same(mine: Set<String>, variants: List<Set<String>>, mineOffer: Offer, other: Item): Boolean {
        if (mine == other.tokens) return true
        return other.tokens.size >= 2 && variants.any { it == other.tokens } && !isBundle(other.offer.productName) &&
            similarPack(mineOffer.quantity, other.offer.quantity)
    }

    /** Offers for the same product at other stores than [offer]'s (any price). */
    fun matches(offer: Offer): List<Offer> {
        val tokens = compareTokens(offer.productName)
        if (tokens.isEmpty() || offer.aisle() in NO_COMPARE_AISLES) return emptyList()
        val variants = bundleVariants(offer.productName)
        val seen = HashSet<Item>()
        val out = ArrayList<Offer>()
        for (w in tokens) for (c in byWord[w].orEmpty()) {
            if (!seen.add(c) || c.offer.storeName == offer.storeName) continue
            if (same(tokens, variants, offer, c)) out += c.offer
        }
        return out
    }

    /** The cheapest same-product offer elsewhere, when it is at least 3 % and 1 kr cheaper. */
    fun cheaperElsewhere(offer: Offer): CheaperElsewhere? {
        if ((offer.price ?: 0.0) <= 0) return null
        var best: CheaperElsewhere? = null
        for (other in matches(offer)) {
            val c = comparePrices(offer, other) ?: continue
            if (c.theirs < c.mine * 0.97 && c.mine - c.theirs >= 1.0 && (best == null || c.theirs < best.price)) {
                best = CheaperElsewhere(other, c.theirs, c.unit, c.mine - c.theirs)
            }
        }
        return best
    }

    /**
     * What [offer]'s pack would cost at each store (its own store included): another store's price
     * is scaled by the per-kg / per-litre ratio, so a 500 g pack isn't compared with a 1 kg one.
     */
    fun pricesByStore(offer: Offer): Map<String, Double> {
        val base = offer.price ?: return emptyMap()
        val out = HashMap<String, Double>()
        if (offer.validity(today).live) out[offer.storeName] = base
        for (o in matches(offer)) {
            val c = comparePrices(offer, o) ?: continue
            val equiv = if (c.mine > 0) base * c.theirs / c.mine else continue
            if (equiv < (out[o.storeName] ?: Double.MAX_VALUE)) out[o.storeName] = equiv
        }
        return out
    }
}

// --- Cheapest trip ---------------------------------------------------------------------------

data class StoreTrip(val store: String, val total: Double, val covered: Int, val missing: List<String>)

data class TripPlan(
    /** Items on the list that are on offer somewhere. */
    val pricedItems: Int,
    /** Best first: most items covered, then lowest total. */
    val stores: List<StoreTrip>,
    /** Buying each item where it is cheapest. */
    val splitTotal: Double,
    val splitStores: Int,
)

/**
 * What the open list costs at each store, based on current offers. An item tied to a specific
 * offer is priced at the same product's offers in other stores; a plain item ("Agurk") at each
 * store's cheapest offer containing its words.
 */
fun planTrip(entries: List<Entry>, offers: List<IndexedOffer>, today: LocalDate = LocalDate.now()): TripPlan? {
    val open = entries.filter { !it.item.checked }
    if (open.isEmpty() || offers.isEmpty()) return null
    val same = SameProductIndex(offers.map { it.offer }, today)
    val live = offers.filter { it.offer.validity(today).live && (it.offer.price ?: 0.0) > 0 }
    val byWord = HashMap<String, MutableList<IndexedOffer>>().apply {
        for (o in live) for (w in o.nameNorm.split(' ').toSet()) if (w.length >= 3) getOrPut(w) { mutableListOf() }.add(o)
    }

    fun plainPrices(title: String): Map<String, Double> {
        val words = normalize(title).split(' ').filter { it.length >= 3 }
        if (words.isEmpty() || words.size > 3) return emptyMap()
        var candidates: List<IndexedOffer> = byWord[words[0]] ?: return emptyMap()
        for (w in words.drop(1)) candidates = candidates.filter { w in it.nameNorm.split(' ') }
        return candidates.groupBy { it.offer.storeName }.mapValues { (_, l) -> l.minOf { it.offer.price!! } }
    }

    val perItem: List<Pair<String, Map<String, Double>>> = open.map { e ->
        val prices = when {
            e.offer != null -> same.pricesByStore(e.offer)
            else -> plainPrices(e.title)
        }
        e.title to prices
    }.filter { it.second.isNotEmpty() }
    if (perItem.isEmpty()) return null

    val stores = perItem.flatMap { it.second.keys }.toSet()
    val trips = stores.map { s ->
        val have = perItem.filter { s in it.second }
        StoreTrip(s, have.sumOf { it.second[s]!! }, have.size, perItem.filter { s !in it.second }.map { it.first })
    }.sortedWith(compareByDescending<StoreTrip> { it.covered }.thenBy { it.total })
    val splitPicks = perItem.map { it.second.minBy { e -> e.value } }
    return TripPlan(
        pricedItems = perItem.size,
        stores = trips,
        splitTotal = splitPicks.sumOf { it.value },
        splitStores = splitPicks.map { it.key }.toSet().size,
    )
}
