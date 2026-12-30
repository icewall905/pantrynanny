package dk.pantrynanny.app.domain.offers

import java.text.Collator
import java.time.LocalDate
import java.util.Locale

// Port of LifeHub's ListUtils.kt (web: src/shoppinglist/listUtils.js), adapted to PantryNanny's
// structured shopping items: store, price and the linked offer are fields, not a "(Store - 12kr)"
// tag in the name. Tagged names are still parsed, since items synced from LifeHub arrive that way.

/** [Group.key] for items without a store. The UI shows it as "Any store" / "Alle butikker". */
const val ANY_STORE_KEY = "*"

/** Store value meaning "buy it anywhere", overriding a store in a tagged name (LifeHub convention). */
const val ANY_STORE_VALUE = "*"

private val DA = Locale.forLanguageTag("da-DK")

/** A PantryNanny shopping-list row, as much as the matching needs of it. */
data class ListItem(
    val id: String,
    val name: String,
    val store: String? = null,
    val price: Double? = null,
    /** PantryNanny offer uuid ([Offer.id]) the item was added from. */
    val offerId: String? = null,
    val icon: String? = null,
    val checked: Boolean = false,
    val createdAt: String? = null,
    /** The linked offer's last day (ShoppingItemOut.offer_valid_until), for when the offer is gone from browse. */
    val offerValidUntil: String? = null,
    /** Server estimate, set only while [price] is null. */
    val estimatedPrice: Double? = null,
    /** 'offer' | 'manual' | 'verified' | 'web' | 'offers' | 'ai' | null. */
    val priceSource: String? = null,
    /** Server line total (price or estimate x quantity). */
    val lineTotal: Double? = null,
    /** [price] is an old sale price whose offer is over; treated as if there were no price. */
    val saleEnded: Boolean = false,
    /** Current offer of the same name at [store] (server); it beats [price] while it runs. */
    val storeOfferId: String? = null,
    val storeOfferPrice: Double? = null,
    val storeOfferUntil: String? = null,
    /** What a price is multiplied by: the quantity for pieces and packages, 1 for weights and volumes. */
    val pieces: Double = 1.0,
)

// Offers in LifeHub add items as "Name (Store - 12.50kr)"; split that back into its parts.
private val OFFER_TAG = Regex("^(.*?)\\s*\\(([^()]*?)\\s*-\\s*([\\d.,]+)\\s*kr\\)\\s*$", RegexOption.IGNORE_CASE)
private val OFFER_TAG_TAIL = Regex("\\s*\\([^)]*-\\s*[\\d.,]+\\s*kr\\)\\s*$", RegexOption.IGNORE_CASE)
private val SPACES = Regex("\\s+")

fun capitalize(text: String?): String {
    val t = text.orEmpty().trim()
    return if (t.isEmpty()) "" else t.substring(0, 1).uppercase(DA) + t.substring(1)
}

data class ParsedName(val title: String, val store: String?, val price: Double?, val tagged: Boolean)

/** "MAMMEN Hytteost (Lidl - 14.95kr)" → title, store, price; plain names come back capitalised. */
fun parseItemName(raw: String?): ParsedName {
    val name = raw.orEmpty().trim()
    val m = OFFER_TAG.find(name) ?: return ParsedName(capitalize(name), null, null, false)
    val price = m.groupValues[3].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    return ParsedName(
        title = capitalize(m.groupValues[1].trim().ifEmpty { name }),
        store = m.groupValues[2].trim().ifEmpty { null },
        price = price,
        tagged = true,
    )
}

/** Price as typed in an edit field: plain digits with a decimal comma, no grouping ("1234,5"). */
fun plainPrice(value: Double): String =
    java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',')

/** Parses a typed price (comma or dot decimal); null when blank, invalid or not positive. */
fun parsePrice(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }

/** LifeHub's label for one-tap adds from offers (for matching items that came from LifeHub). */
fun offerItemName(offer: Offer): String {
    val price = offer.price
    val label = if (price != null && price > 0) {
        if (price == Math.floor(price)) price.toLong().toString() else String.format(Locale.ROOT, "%.2f", price)
    } else ""
    return if (offer.storeName.isNotBlank() && label.isNotEmpty()) "${offer.productName} (${offer.storeName} - ${label}kr)" else offer.productName
}

/** Product name without a "(Store - price)" tag, lower-cased and single-spaced. */
fun offerListKey(name: String?): String = name.orEmpty()
    .replace(OFFER_TAG_TAIL, "")
    .replace(SPACES, " ")
    .trim()
    .lowercase(Locale.ROOT)

data class IconChoice(val emoji: String, val aisle: String)

/** Pickable icons. Each belongs to an aisle, so choosing one also fixes the walking order. */
val ICONS: List<IconChoice> = listOf(
    "🥦" to "produce", "🍎" to "produce", "🍌" to "produce", "🥕" to "produce", "🥔" to "produce", "🧅" to "produce", "🍅" to "produce", "🥒" to "produce", "🥑" to "produce", "🍋" to "produce", "🍓" to "produce", "🌿" to "produce",
    "🍞" to "bakery", "🥐" to "bakery", "🥖" to "bakery", "🍰" to "bakery",
    "🥩" to "meat", "🍗" to "meat", "🥓" to "meat", "🌭" to "meat",
    "🐟" to "fish", "🦐" to "fish",
    "🥛" to "dairy", "🧀" to "dairy", "🥚" to "dairy", "🧈" to "dairy",
    "🍕" to "ready", "🥗" to "ready",
    "🥫" to "pantry", "🍝" to "pantry", "🍚" to "pantry", "🫒" to "pantry", "🧂" to "pantry", "🍯" to "pantry", "🥣" to "pantry",
    "🍫" to "snacks", "🍪" to "snacks", "🥜" to "snacks", "🍿" to "snacks", "🍬" to "snacks",
    "🧃" to "drinks", "☕" to "drinks", "🫖" to "drinks", "🥤" to "drinks",
    "🍷" to "alcohol", "🍺" to "alcohol",
    "🧊" to "frozen", "🍦" to "frozen",
    "🧻" to "household", "🧽" to "household", "🧺" to "household", "🗑️" to "household",
    "🧴" to "care", "🪥" to "care", "💊" to "care", "👶" to "care",
    "🐾" to "pets", "💐" to "flowers", "🕯️" to "home", "🔋" to "tech", "👕" to "clothes", "🧸" to "toys", "🎁" to "other", "🛍️" to "other",
).map { IconChoice(it.first, it.second) }

private val ICON_AISLE = ICONS.associate { it.emoji to it.aisle }

/** Aisle id of a picked icon, or null for an unknown / no icon. */
fun iconAisle(icon: String?): String? = icon?.let { ICON_AISLE[it] }

/** A list item matched up with what is on offer. */
data class Entry(
    val item: ListItem,
    /** Display name (tag stripped, capitalised). */
    val title: String,
    val price: Double?,
    /** null = any store. */
    val store: String?,
    /** The exact offer the item was added from, when it is still in the catalogue. */
    val offer: Offer?,
    /** For plain items without a store: the cheapest current offer matching every word. */
    val deal: Offer?,
    val aisle: String,
    /** The linked offer has ended. */
    val ended: Boolean,
    /** The linked offer ends within two days (and hasn't ended). */
    val endsSoon: Boolean,
    /** The linked offer's dates, when known. */
    val validity: Validity?,
    /** Line total counted in sums: server line_total, else [price] x pieces; null = unknown. */
    val lineTotal: Double? = null,
    /** Set when [price] is null and the server's estimate is shown ("~25 kr"). */
    val estimate: Double? = null,
    /** The stale sale price of an item whose sale ended (shown struck through), else null. */
    val endedPrice: Double? = null,
) {
    /** Price confirmed as a normal price ("verified"): shown with a check. */
    val verified: Boolean get() = price != null && item.priceSource == "verified"
    val storeKey: String get() = store ?: ANY_STORE_KEY
    val validityLabel: ValidityLabel get() = validity?.label ?: ValidityLabel.None
}

private class OfferIndex(offers: List<IndexedOffer>, private val today: LocalDate) {
    val byId = HashMap<String, Offer>()
    val byNameStore = HashMap<String, Offer>()
    val byWord = HashMap<String, MutableList<IndexedOffer>>()

    init {
        for (o in offers) {
            if (o.offer.id.isNotEmpty()) byId[o.offer.id] = o.offer
            if (o.nameNorm.isEmpty()) continue
            byNameStore[nameStoreKey(o.nameNorm, o.offer.storeName)] = o.offer
            for (w in o.nameNorm.split(' ').toSet()) {
                if (w.length < 3) continue
                byWord.getOrPut(w) { mutableListOf() }.add(o)
            }
        }
    }

    /** Plain items ("Agurk") get the cheapest current offer whose name contains every word (at most 3 words). */
    fun findDeal(title: String, store: String?): Offer? {
        val words = normalize(title).split(' ').filter { it.length >= 3 }
        if (words.isEmpty() || words.size > 3) return null
        var candidates: List<IndexedOffer> = byWord[words[0]] ?: return null
        for (w in words.drop(1)) candidates = candidates.filter { w in it.nameNorm.split(' ') }
        return candidates.asSequence()
            .map { it.offer }
            .filter { it.validity(today).live && (it.price ?: 0.0) > 0 && (store.isNullOrEmpty() || it.storeName == store) }
            .minByOrNull { it.price!! }
    }
}

private fun nameStoreKey(nameNorm: String, store: String?) = "$nameNorm|${normalize(store)}"

/**
 * The cheapest current offer for a plain item name, optionally at one [store]: every word of
 * [title] (words of 3+ letters, at most 3 of them) must be in the offer's product name.
 */
fun findDeal(title: String, offers: List<IndexedOffer>, store: String? = null, today: LocalDate = LocalDate.now()): Offer? =
    OfferIndex(offers, today).findDeal(title, store)

/**
 * Match list items with offers. An item with [ListItem.offerId] links to that offer; a legacy tagged
 * name ("Skyr (Lidl - 12kr)") links by name + store. Plain items without a store get the cheapest
 * matching [Entry.deal], at [atStore] when given.
 */
fun enrichItems(
    items: List<ListItem>,
    offers: List<IndexedOffer>,
    atStore: String? = null,
    today: LocalDate = LocalDate.now(),
): List<Entry> {
    val index = OfferIndex(offers, today)
    return items.map { item ->
        val parsed = parseItemName(item.name)
        val linked = item.offerId?.let { index.byId[it] }
        val storeOffer = item.storeOfferPrice != null
        val offer = linked ?: (if (storeOffer) item.storeOfferId?.let { index.byId[it] } else null) ?: if (parsed.tagged && parsed.store != null) {
            index.byNameStore[nameStoreKey(normalize(parsed.title), parsed.store)]
        } else null
        val store = if (item.store == ANY_STORE_VALUE) null
        else item.store?.ifBlank { null } ?: parsed.store ?: offer?.storeName?.ifBlank { null }
        val deal = if (offer == null && store == null && offers.isNotEmpty()) index.findDeal(parsed.title, atStore) else null
        val aisle = iconAisle(item.icon) ?: classifyAisle(parsed.title, offer?.aiAisle)
        val v = offer?.validity(today)
            ?: (if (storeOffer) item.storeOfferUntil else item.offerValidUntil?.takeIf { item.offerId != null })?.let { validity(null, it, today) }
        // Browse only lists current and upcoming offers: a linked offer that is gone has ended.
        val vanished = !storeOffer && v == null && item.offerId != null && linked == null && offers.isNotEmpty()
        val ownPrice = item.storeOfferPrice ?: if (item.saleEnded) null else item.price
        val price = ownPrice ?: (if (item.saleEnded) null else parsed.price) ?: offer?.price
        val estimate = if (price == null) item.estimatedPrice else null
        val lineTotal = when {
            ownPrice != null -> item.lineTotal ?: (ownPrice * item.pieces)
            price != null -> price * item.pieces // local offer / tag price: offer precedence over an estimate
            else -> item.lineTotal ?: estimate?.let { it * item.pieces }
        }
        Entry(
            item = item,
            title = parsed.title,
            price = price,
            store = store,
            offer = offer,
            deal = deal,
            aisle = aisle,
            ended = vanished || v?.ended == true,
            endsSoon = v != null && v.endsSoon && v.live,
            validity = v,
            lineTotal = lineTotal,
            estimate = estimate,
            endedPrice = when {
                item.saleEnded -> item.price
                storeOffer -> item.price?.takeIf { it != item.storeOfferPrice }
                else -> null
            },
        )
    }
}

/** The item follows an offer: linked by id, by LifeHub's tag, by a sale price, or by name at its store. */
fun isLinked(entry: Entry, priceIsSale: Boolean): Boolean =
    entry.offer != null || entry.item.offerId != null || priceIsSale || parseItemName(entry.item.name).tagged

/** What to change to make a linked item a plain one, besides dropping the offer. [name] null = keep. */
data class UnlinkPlan(val name: String?, val clearStore: Boolean, val clearPrice: Boolean)

/**
 * The offer's store and price go with the link. A store the user chose that isn't the offer's stays,
 * and so does their own price on an item that only follows its store's offer.
 */
fun unlinkPlan(entry: Entry, priceIsSale: Boolean): UnlinkPlan {
    val tagged = parseItemName(entry.item.name).tagged
    val own = entry.item.store?.ifBlank { null }
    val offerStore = entry.offer?.storeName
    val keepStore = own != null && offerStore != null && normalize(own) != normalize(offerStore)
    return UnlinkPlan(
        name = if (tagged) entry.title else null,
        clearStore = !keepStore,
        clearPrice = entry.item.offerId != null || priceIsSale || tagged,
    )
}

/** Sum of the entries' line totals and whether any of them is only an estimate (show "~"). */
fun sumTotals(entries: List<Entry>): Pair<Double, Boolean> {
    var sum = 0.0
    var estimated = false
    for (e in entries) {
        val t = e.lineTotal ?: continue
        sum += t
        if (e.price == null) estimated = true
    }
    return sum to estimated
}

/**
 * Ids ([Offer.id]) of offers already on the open list: linked by offer id, by a legacy tagged name,
 * or by the same product name and store (the server's "exists" rule for POST /shopping/from-offer).
 */
fun offersOnList(items: List<ListItem>, offers: List<IndexedOffer>): Set<String> {
    val open = items.filter { !it.checked }
    if (open.isEmpty()) return emptySet()
    val linked = open.mapNotNull { it.offerId }.toSet()
    val keys = open.mapTo(HashSet()) { item ->
        val parsed = parseItemName(item.name)
        val store = item.store?.takeIf { it.isNotBlank() && it != ANY_STORE_VALUE } ?: parsed.store
        nameStoreKey(normalize(parsed.title), store)
    }
    return offers.filter { it.offer.id in linked || nameStoreKey(it.nameNorm, it.offer.storeName) in keys }
        .mapTo(HashSet()) { it.offer.id }
}

enum class GroupBy { Store, Aisle, None }

/** [Aisle] = walking order (then A–Z). */
enum class SortBy { Aisle, Newest, Az, Price }

/** [key] is a store name, [ANY_STORE_KEY], an aisle id, or "all" for [GroupBy.None]. */
data class Group(
    val key: String,
    /** Open entries first, then ticked ones, each sorted. */
    val entries: List<Entry>,
    val open: Int,
    val total: Int,
    /** Sum of known line totals of the open entries. */
    val sum: Double,
    /** The sum includes estimates. */
    val estimated: Boolean = false,
) {
    val done: Int get() = total - open
    /** 0..1, ticked share of the group. */
    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total
    val isAnyStore: Boolean get() = key == ANY_STORE_KEY
}

private val collator: Collator = Collator.getInstance(DA)

private fun sorter(sort: SortBy): Comparator<Entry> = when (sort) {
    SortBy.Aisle -> compareBy<Entry> { aisleRank(it.aisle) }.thenComparator { a, b -> collator.compare(a.title, b.title) }
    SortBy.Newest -> compareByDescending { it.item.createdAt ?: "" }
    SortBy.Az -> Comparator { a, b -> collator.compare(a.title, b.title) }
    SortBy.Price -> compareByDescending { it.price ?: -1.0 }
}

/**
 * Group and sort list entries; ticked entries go last in each group. Aisle groups follow the
 * walking order; store groups put "any store" first, then the most open items, then by name.
 */
fun groupEntries(entries: List<Entry>, groupBy: GroupBy, sort: SortBy): List<Group> {
    val cmp = sorter(sort)
    val groups = LinkedHashMap<String, MutableList<Entry>>()
    for (e in entries) {
        val key = when (groupBy) {
            GroupBy.Store -> e.storeKey
            GroupBy.Aisle -> e.aisle
            GroupBy.None -> "all"
        }
        groups.getOrPut(key) { mutableListOf() }.add(e)
    }
    val out = groups.map { (key, list) ->
        val open = list.filter { !it.item.checked }.sortedWith(cmp)
        val done = list.filter { it.item.checked }.sortedWith(cmp)
        val (sum, estimated) = sumTotals(open)
        Group(key, open + done, open.size, list.size, sum, estimated)
    }
    return if (groupBy == GroupBy.Aisle) out.sortedBy { aisleRank(it.key) }
    else out.sortedWith(
        compareByDescending<Group> { it.key == ANY_STORE_KEY }.thenByDescending { it.open }.thenBy { it.key },
    )
}

/** Overall list progress: (ticked, total). */
fun listProgress(entries: List<Entry>): Pair<Int, Int> = entries.count { it.item.checked } to entries.size

/** Live offer search: current offers only, the chosen store first, then best match, then cheapest. */
fun searchOffers(
    offers: List<IndexedOffer>,
    query: String,
    store: String? = null,
    limit: Int = 8,
    fuzzy: Boolean = false,
    today: LocalDate = LocalDate.now(),
): List<Offer> {
    val tokens = tokenize(query)
    if (tokens.isEmpty() || offers.isEmpty()) return emptyList()
    data class Hit(val offer: Offer, val score: Int)
    val hits = ArrayList<Hit>()
    for (o in offers) {
        if (!o.offer.validity(today).live) continue
        val s = scoreOffer(tokens, o.nameNorm, o.haystack, fuzzy)
        if (s > 0) hits.add(Hit(o.offer, s))
    }
    return hits.sortedWith(
        compareByDescending<Hit> { !store.isNullOrEmpty() && it.offer.storeName == store }
            .thenByDescending { it.score }
            .thenBy { it.offer.price ?: Double.MAX_VALUE },
    ).take(limit).map { it.offer }
}
