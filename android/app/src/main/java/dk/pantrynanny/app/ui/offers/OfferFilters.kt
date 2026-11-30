package dk.pantrynanny.app.ui.offers

import dk.pantrynanny.app.domain.offers.DateFilter
import dk.pantrynanny.app.domain.offers.IndexedOffer
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.ProductAction
import dk.pantrynanny.app.domain.offers.bestUnitPrice
import dk.pantrynanny.app.domain.offers.dateWindow
import dk.pantrynanny.app.domain.offers.isNewOffer
import dk.pantrynanny.app.domain.offers.normalize
import dk.pantrynanny.app.domain.offers.overlaps
import dk.pantrynanny.app.domain.offers.scoreOffer
import dk.pantrynanny.app.domain.offers.tokenize
import dk.pantrynanny.app.domain.offers.validity
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

// Pure browse filtering (port of LifeHub's BrowseScreen.filterOffers), kept free of Android so it is unit-tested.

enum class OfferSort { Smart, Unit, Price, Ending, Start, Newest, Name }

enum class QuickFilter { New, Ending, Upcoming, Favourites, Cheaper }

data class BrowseFilters(
    val query: String = "",
    val stores: Set<String> = emptySet(),
    val aisle: String? = null,
    val quick: Set<QuickFilter> = emptySet(),
    val sort: OfferSort = OfferSort.Smart,
    val date: DateFilter = DateFilter.Any,
    val antiInflam: Boolean = false,
    val aiGroup: String? = null,
    val nonFood: Boolean = false,
) {
    /** Nothing narrowed down: the browse front page (aisle tiles + newest). */
    val browsing: Boolean
        get() = query.isBlank() && aisle == null && aiGroup == null && quick.isEmpty() && stores.isEmpty() &&
            date == DateFilter.Any && sort == OfferSort.Smart
}

/** Favourite key: exact product name + store (LifeHub rule). */
fun favouriteKey(productName: String, storeName: String?) = "$productName|${storeName.orEmpty()}"

/** Hidden key: normalised name + normalised store, "*" for a hide that applies at every store. */
fun hiddenKey(productName: String, storeName: String?) =
    "${normalize(productName)}|${if (storeName.isNullOrBlank()) "*" else normalize(storeName)}"

fun favouriteKeys(actions: List<ProductAction>): Set<String> =
    actions.filter { it.action == ProductAction.ACTION_FAVORITE }.mapTo(HashSet()) { favouriteKey(it.productName, it.storeName) }

fun hiddenKeys(actions: List<ProductAction>): Set<String> =
    actions.filter { it.action == ProductAction.ACTION_BLACKLIST }.mapTo(HashSet()) { hiddenKey(it.productName, it.storeName) }

fun isHidden(offer: Offer, hidden: Set<String>): Boolean =
    hidden.isNotEmpty() && (hiddenKey(offer.productName, offer.storeName) in hidden || hiddenKey(offer.productName, null) in hidden)

fun isFavourite(offer: Offer, favourites: Set<String>): Boolean = favouriteKey(offer.productName, offer.storeName) in favourites

private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("da-DK"))

/**
 * Live, non-hidden offers matching [f], sorted. Search falls back to the forgiving (typo / English)
 * matcher when the strict one finds fewer than three.
 */
fun filterOffers(
    all: List<IndexedOffer>,
    f: BrowseFilters,
    hidden: Set<String>,
    favourites: Set<String>,
    hasCheaper: (Offer) -> Boolean = { false },
    today: LocalDate = LocalDate.now(),
    now: Instant = Instant.now(),
): List<IndexedOffer> {
    val tokens = tokenize(f.query)
    val window = dateWindow(f.date, today)
    fun pass(o: IndexedOffer): Boolean {
        val offer = o.offer
        val v = offer.validity(today)
        if (!v.live) return false
        if (isHidden(offer, hidden)) return false
        if (f.stores.isNotEmpty() && offer.storeName !in f.stores) return false
        if (f.aisle != null && o.aisle != f.aisle) return false
        if (f.antiInflam && o.antiInflam == null) return false
        if (f.nonFood && !o.nonFood) return false
        if (f.antiInflam && f.aiGroup != null && o.antiInflam != f.aiGroup) return false
        if (!v.overlaps(window)) return false
        if (QuickFilter.New in f.quick && !isNewOffer(offer, now = now)) return false
        if (QuickFilter.Ending in f.quick && !v.endsSoon) return false
        if (QuickFilter.Upcoming in f.quick && !v.upcoming) return false
        if (QuickFilter.Favourites in f.quick && !isFavourite(offer, favourites)) return false
        if (QuickFilter.Cheaper in f.quick && !hasCheaper(offer)) return false
        return true
    }
    data class Hit(val o: IndexedOffer, val score: Int)
    val base = all.filter(::pass)
    var hits = base.mapNotNull { o -> scoreOffer(tokens, o.nameNorm, o.haystack).takeIf { it > 0 }?.let { Hit(o, it) } }
    if (tokens.isNotEmpty() && hits.size < 3) {
        val fuzzy = base.mapNotNull { o -> scoreOffer(tokens, o.nameNorm, o.haystack, fuzzy = true).takeIf { it > 0 }?.let { Hit(o, it) } }
        if (fuzzy.size > hits.size) hits = fuzzy
    }
    val byNewest = compareByDescending<Hit> { it.o.offer.createdAt ?: "" }
    val sorted = when (f.sort) {
        OfferSort.Price -> hits.sortedBy { it.o.offer.price ?: Double.MAX_VALUE }
        OfferSort.Unit -> hits.sortedBy { h -> bestUnitPrice(h.o.offer)?.takeIf { it.unit != "stk" }?.value ?: Double.MAX_VALUE }
        OfferSort.Ending -> hits.sortedBy { it.o.offer.validity(today).daysLeft ?: 9999 }
        OfferSort.Start -> hits.sortedWith(
            compareBy<Hit> { it.o.offer.validity(today).start?.toEpochDay() ?: Long.MIN_VALUE }
                .thenBy { it.o.offer.validity(today).end?.toEpochDay() ?: Long.MAX_VALUE },
        )
        OfferSort.Newest -> hits.sortedWith(byNewest)
        OfferSort.Name -> hits.sortedWith { a, b -> collator.compare(a.o.offer.productName, b.o.offer.productName) }
        OfferSort.Smart -> if (tokens.isNotEmpty()) hits.sortedWith(compareByDescending<Hit> { it.score }.then(byNewest)) else hits.sortedWith(byNewest)
    }
    return sorted.map { it.o }
}

/** Live, visible offers per aisle id (aisle tile counts). */
fun aisleCounts(all: List<IndexedOffer>, hidden: Set<String>, today: LocalDate = LocalDate.now()): Map<String, Int> =
    all.filter { it.offer.validity(today).live && !isHidden(it.offer, hidden) }.groupingBy { it.aisle }.eachCount()

/** Live, visible anti-inflammatory offers per group id. */
fun antiInflamCounts(all: List<IndexedOffer>, hidden: Set<String>, today: LocalDate = LocalDate.now()): Map<String, Int> =
    all.filter { it.antiInflam != null && it.offer.validity(today).live && !isHidden(it.offer, hidden) }
        .groupingBy { it.antiInflam!! }.eachCount()

/** Saved tab: favourites currently on offer, and favourites with no live offer this week. */
data class SavedSplit(val live: List<IndexedOffer>, val offOffer: List<ProductAction>)

fun splitSaved(all: List<IndexedOffer>, actions: List<ProductAction>, today: LocalDate = LocalDate.now()): SavedSplit {
    val favourites = actions.filter { it.action == ProductAction.ACTION_FAVORITE }
    val keys = favourites.mapTo(HashSet()) { favouriteKey(it.productName, it.storeName) }
    val live = all.filter { isFavourite(it.offer, keys) && it.offer.validity(today).live }
    val liveNames = live.mapTo(HashSet()) { normalize(it.offer.productName) }
    return SavedSplit(live, favourites.filter { normalize(it.productName) !in liveNames })
}

/** Store names, most offers first. */
fun storeNames(all: List<IndexedOffer>): List<String> =
    all.groupingBy { it.offer.storeName }.eachCount().filterKeys { it.isNotBlank() }
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }

/** First logo seen per store. */
fun storeLogos(all: List<IndexedOffer>): Map<String, String> {
    val out = HashMap<String, String>()
    for (o in all) {
        val logo = o.offer.logoUrl ?: continue
        out.putIfAbsent(o.offer.storeName, logo)
    }
    return out
}

/** Deal row: how far under the monitor's limit (0–100), or null without a limit. */
fun percentUnder(price: Double?, limit: Double?): Int? {
    if (price == null || limit == null || limit <= 0) return null
    return ((1 - price / limit) * 100).toInt().coerceIn(0, 100)
}
