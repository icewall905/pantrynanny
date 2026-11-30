package dk.pantrynanny.app.domain.offers

import java.text.Normalizer
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Port of LifeHub's OfferUtils.kt (itself a port of the web app's offerUtils.js): same matching,
// aisles and labels, so every client agrees on what is "on offer" and where it goes. Pure Kotlin:
// user-facing text is returned as enums / sealed labels and turned into Danish or English by
// OfferText.kt or the UI.

private val DIACRITICS = Regex("\\p{Mn}+")
private val NON_WORD = Regex("[^a-z0-9æøå%]+")

/** Lowercase, strip accents but keep æ/ø/å so Danish words stay distinct. */
fun normalize(value: String?): String {
    if (value.isNullOrEmpty()) return ""
    val lower = value.lowercase(Locale.ROOT)
        .replace('æ', '\u0001').replace('ø', '\u0002').replace('å', '\u0003')
    val stripped = DIACRITICS.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
        .replace('\u0001', 'æ').replace('\u0002', 'ø').replace('\u0003', 'å')
    return NON_WORD.replace(stripped, " ").trim()
}

fun tokenize(query: String?): List<String> = normalize(query).split(' ').filter { it.isNotEmpty() }

private val DA = Locale.forLanguageTag("da-DK")

/** "12", "12,50" (Danish number format); "–" for no price. */
fun formatKr(value: Double?, decimals: Int? = null): String {
    if (value == null || !value.isFinite()) return "–"
    val d = decimals ?: if (value == floor(value)) 0 else 2
    return NumberFormat.getNumberInstance(DA).apply {
        minimumFractionDigits = d
        maximumFractionDigits = d
    }.format(value)
}

/** [unit] is "kg", "l" or "stk". */
data class UnitPrice(val value: Double, val unit: String)

/** The most useful comparable price: per kg, per litre, then per item for multipacks. */
fun bestUnitPrice(offer: Offer): UnitPrice? {
    offer.pricePerKg?.let { return UnitPrice(it, "kg") }
    offer.pricePerL?.let { return UnitPrice(it, "l") }
    val each = offer.pricePerItem
    val price = offer.price
    if (each != null && price != null && each < price - 0.005) return UnitPrice(each, "stk")
    return null
}

// --- Dates -------------------------------------------------------------------------------

/** Offers are Danish: their timestamps are read as calendar days in this zone. */
val OFFER_ZONE: ZoneId = ZoneId.of("Europe/Copenhagen")

/**
 * A timestamp with an offset ("2026-12-04T23:00:00+00:00", "…Z", Postgres' "2026-12-04 23:00:00+00")
 * as an instant. OffsetDateTime first: Instant.parse rejects "+00:00" on older Android runtimes.
 */
fun parseInstant(iso: String?): Instant? {
    if (iso.isNullOrBlank()) return null
    val s = iso.trim().let { if (it.length > 10 && it[10] == ' ') it.substring(0, 10) + "T" + it.substring(11) else it }
    return runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(s) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(s.replace(Regex("([+-]\\d{2})$"), "$1:00")).toInstant() }.getOrNull()
}

/**
 * The calendar day of an offer date. Timestamps (the backend sends timestamptz in UTC, so Dec 5
 * arrives as "2026-12-04T23:00:00+00:00") are converted to [zone]; bare dates are taken as is.
 */
fun dayOf(iso: String?, zone: ZoneId = OFFER_ZONE): LocalDate? {
    if (iso.isNullOrBlank() || iso.length < 10) return null
    val s = iso.trim()
    if (s.length > 10) {
        parseInstant(s)?.let { return it.atZone(zone).toLocalDate() }
        runCatching { LocalDateTime.parse(s.replace(' ', 'T')).toLocalDate() }.getOrNull()?.let { return it }
    }
    return runCatching { LocalDate.parse(s.substring(0, 10)) }.getOrNull()
}

enum class Tone { Neutral, Upcoming, Urgent }

/** What to say about an offer's dates; localise with [ValidityLabel.text]. */
sealed interface ValidityLabel {
    data object None : ValidityLabel
    data object StartsTomorrow : ValidityLabel
    /** Starts within the week: "Starts Thu". */
    data class StartsOn(val day: DayOfWeek) : ValidityLabel
    data class StartsDate(val date: LocalDate) : ValidityLabel
    data object LastDay : ValidityLabel
    data object EndsTomorrow : ValidityLabel
    data class DaysLeft(val days: Long) : ValidityLabel
    /** Ends more than 60 days away. */
    data object LongRunning : ValidityLabel
    data class Until(val date: LocalDate) : ValidityLabel
}

data class Validity(
    val upcoming: Boolean,
    val daysLeft: Long?,
    val start: LocalDate?,
    val end: LocalDate?,
    val endsSoon: Boolean,
    val label: ValidityLabel,
    val tone: Tone,
) {
    /** Not yet ended (upcoming offers count as live). */
    val live: Boolean get() = (daysLeft ?: 0) >= 0
    val ended: Boolean get() = daysLeft != null && daysLeft < 0
}

fun validity(start: String?, end: String?, today: LocalDate = LocalDate.now()): Validity {
    val s = dayOf(start)
    val e = dayOf(end)
    val upcoming = s != null && s.isAfter(today)
    val daysLeft = e?.let { it.toEpochDay() - today.toEpochDay() }
    var label: ValidityLabel = ValidityLabel.None
    var tone = Tone.Neutral
    if (upcoming) {
        val until = s!!.toEpochDay() - today.toEpochDay()
        label = when {
            until == 1L -> ValidityLabel.StartsTomorrow
            until < 7 -> ValidityLabel.StartsOn(s.dayOfWeek)
            else -> ValidityLabel.StartsDate(s)
        }
        tone = Tone.Upcoming
    } else if (daysLeft != null) {
        when {
            daysLeft <= 0 -> { label = ValidityLabel.LastDay; tone = Tone.Urgent }
            daysLeft == 1L -> { label = ValidityLabel.EndsTomorrow; tone = Tone.Urgent }
            daysLeft < 7 -> { label = ValidityLabel.DaysLeft(daysLeft); tone = if (daysLeft <= 2) Tone.Urgent else Tone.Neutral }
            daysLeft > 60 -> label = ValidityLabel.LongRunning
            else -> label = ValidityLabel.Until(e)
        }
    }
    return Validity(upcoming, daysLeft, s, e, !upcoming && daysLeft != null && daysLeft <= 2, label, tone)
}

fun Offer.validity(today: LocalDate = LocalDate.now()) = validity(validityStart, validityEnd, today)

enum class DateFilter { Any, Today, Week, Next }

/** Day window [from, to] for a date filter; weeks run Monday–Sunday. */
fun dateWindow(filter: DateFilter, today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate>? {
    val monday = today.with(DayOfWeek.MONDAY)
    return when (filter) {
        DateFilter.Any -> null
        DateFilter.Today -> today to today
        DateFilter.Week -> today to monday.plusDays(6)
        DateFilter.Next -> monday.plusDays(7) to monday.plusDays(13)
    }
}

fun Validity.overlaps(window: Pair<LocalDate, LocalDate>?): Boolean {
    if (window == null) return true
    if (start != null && start.isAfter(window.second)) return false
    if (end != null && end.isBefore(window.first)) return false
    return true
}

fun isNewOffer(offer: Offer, hours: Long = 48, now: Instant = Instant.now()): Boolean {
    val t = parseInstant(offer.createdAt) ?: return false
    return now.toEpochMilli() - t.toEpochMilli() < hours * 3_600_000
}

/** How long ago something happened; localise with [RelativeAge.text]. */
sealed interface RelativeAge {
    data object JustNow : RelativeAge
    data class Minutes(val n: Long) : RelativeAge
    data class Hours(val n: Long) : RelativeAge
    data class Days(val n: Long) : RelativeAge
}

fun relativeAge(iso: String?, now: Instant = Instant.now()): RelativeAge? {
    val t = parseInstant(iso) ?: return null
    val mins = ((now.toEpochMilli() - t.toEpochMilli()) / 60000.0).roundToLong()
    if (mins < 1) return RelativeAge.JustNow
    if (mins < 60) return RelativeAge.Minutes(mins)
    val hours = (mins / 60.0).roundToLong()
    if (hours < 36) return RelativeAge.Hours(hours)
    return RelativeAge.Days((hours / 24.0).roundToLong())
}

// --- Aisles ------------------------------------------------------------------------------

/**
 * A supermarket aisle. [color] is ARGB; [order] is the walking order through a typical Danish
 * supermarket (lower first).
 */
data class Aisle(
    val id: String,
    val color: Long,
    val nameDa: String,
    val nameEn: String,
    val emoji: String,
    val order: Int,
    val words: List<String> = emptyList(),
)

// Keyword rules: "=x" whole word, "x$" word ending, plain "x" substring of a word.
// First matching aisle wins, so the order of this list matters (it is not the walking order).
val AISLES = listOf(
    Aisle("produce", 0xFF4ADE80, "Frugt & grønt", "Fruit & veg", "🥦", 0, listOf("æble", "banan", "pære", "appelsin", "citron", "lime", "tomat", "agurk", "=salat", "salathoved", "rucola", "snacktomat", "snackpeber", "snackpebre", "snackgulerod", "snackagurk", "hjertesalat", "icebergsalat", "babysalat", "bladsalat", "salatmix", "salatblanding", "kartof", "gulerød", "gulerødder", "=løg", "rødløg", "peberfrugt", "avocado", "jordbær", "blåbær", "hindbær", "vindrue", "druer", "melon", "broccoli", "champignon", "svampe", "frugt", "grønt", "mango", "ananas", "kiwi", "squash", "porre", "hvidløg", "spinat", "clementin", "mandarin", "blomkål", "rosenkål", "spidskål", "hvidkål", "grøntsag", "krydderurter", "basilikum", "persille", "ingefær", "fersken", "nektarin", "blommer", "radiser", "selleri", "rødbede", "græskar", "aubergine", "dadler")),
    Aisle("meat", 0xFFFB7185, "Kød", "Meat", "🥩", 2, listOf("okse", "kylling", "svine", "gris", "flæsk", "bacon", "pølse", "skinke", "hakket", "=fars", "bøf", "steak", "kalkun", "frikadelle", "kebab", "=lam", "lamme", "andebryst", "andelår", "medister", "leverpostej", "pålæg", "salami", "kotelet", "mørbrad", "culotte", "entrecote", "spegepølse", "rullepølse", "hamburgerryg", "nakkefilet", "ribben", "kød$", "vildt", "hjort", "kalve", "tyksteg", "porchetta", "sucuk")),
    Aisle("fish", 0xFF60A5FA, "Fisk & skaldyr", "Fish & seafood", "🐟", 3, listOf("laks", "fisk", "rejer", "torsk", "=tun", "tunfisk", "makrel", "krabbe", "sild", "rødspætte", "muslinger", "hummer", "kammusling", "rogn")),
    Aisle("dairy", 0xFFFDE047, "Mejeri & æg", "Dairy & eggs", "🧀", 4, listOf("mælk", "=ost", "ost$", "oste", "yoghurt", "skyr", "=smør", "smørbar", "fløde", "=æg", "æg$", "creme fraiche", "cremefraiche", "kærnemælk", "ymer", "danbo", "mozzarella", "cheddar", "feta", "parmesan", "margarine", "kvark", "brie", "havarti", "=lurpak", "ayran")),
    Aisle("bakery", 0xFFFBBF24, "Brød & bagning", "Bread & baking", "🥐", 1, listOf("brød", "bolle", "rugbrød", "toast", "croissant", "kage", "wienerbrød", "=mel", "hvedemel", "rugmel", "=gær", "baguette", "knækbrød", "=pita", "tortilla", "flute", "kanelsnegl", "muffin", "donut", "boller$", "pandekage", "vafler", "rundstykke", "ciabatta", "surdej", "bagels", "kammerjunkere", "filodej", "butterdej")),
    Aisle("pantry", 0xFFFB923C, "Kolonial", "Pantry", "🥫", 6, listOf("pasta", "spaghetti", "=ris", "basmati", "havregryn", "müsli", "musli", "mysli", "cornflakes", "konserves", "sauce", "ketchup", "mayonnaise", "remoulade", "sennep", "=olie", "rapsolie", "olivenolie", "eddike", "krydderi", "sukker", "honning", "marmelade", "syltetøj", "nutella", "bouillon", "=fond", "suppe", "nudler", "bønner", "linser", "kikærter", "tomatpuré", "pesto", "dressing", "=salt", "kakao", "cerealier", "granola", "oliven", "pickles", "asier", "taco", "peanutbutter", "morgenmad", "marcipan")),
    Aisle("ready", 0xFFF87171, "Færdigretter", "Ready meals", "🍕", 5, listOf("pizza", "færdigret", "lasagne", "risret", "nudelret", "salat$", "sandwich", "wrap", "måltidskasse", "falafel", "grydesteg")),
    Aisle("frozen", 0xFF67E8F9, "Frost", "Frozen", "🧊", 10, listOf("dybfrost", "frost$", "frossen", "frosne", "pommes", "=is", "isvaffel", "vaffelis", "ispind", "isbæger", "flødeis", "=magnum")),
    Aisle("snacks", 0xFFC084FC, "Snacks & slik", "Snacks & sweets", "🍫", 7, listOf("chips", "=slik", "slikpose", "chokolade", "kiks", "småkager", "nødder", "peanuts", "mandler", "popcorn", "vingummi", "lakrids", "snack", "bolsjer", "marabou", "haribo", "toms", "kinder", "pringles", "flødeboller", "karamel", "cookies", "bars$", "pretzels", "peanutflips", "smarties", "pocky")),
    Aisle("drinks", 0xFFF472B6, "Drikkevarer", "Drinks", "🧃", 8, listOf("sodavand", "=cola", "=coca", "juice", "saft", "kildevand", "=vand", "danskvand", "kaffe", "=te", "energidrik", "smoothie", "=pepsi", "=fanta", "=sprite", "kakaomælk", "cocio", "=nescafe", "mocktail", "solbærdrik", "proteindrik")),
    Aisle("alcohol", 0xFFE879F9, "Øl & vin", "Beer & wine", "🍷", 9, listOf("øl$", "=øl", "pilsner", "=vin", "vin$", "rosé", "prosecco", "champagne", "cava", "cider", "spiritus", "vodka", "whisky", "=gin", "=rom", "likør", "=tuborg", "=carlsberg", "=faxe", "=lager", "=ipa", "stout", "chablis", "riesling", "breezer", "somersby", "baileys", "smirnoff", "bacardi", "budweiser", "sparkling", "bourgogne", "sauvignon", "grigio")),
    Aisle("household", 0xFF38BDF8, "Husholdning", "Household", "🧽", 11, listOf("vaskemiddel", "vaskepulver", "pletfjerner", "opvask", "toiletpapir", "køkkenrulle", "skyllemiddel", "rengøring", "affaldspose", "servietter", "klude", "opvasketabs", "maskinopvask", "kalkfjerner", "=ajax", "=neutral", "støvsugerposer", "brillerens", "duftkugler")),
    Aisle("care", 0xFFF9A8D4, "Pleje & baby", "Care & baby", "🧴", 12, listOf("shampoo", "balsam", "tandpasta", "tandbørste", "sæbe", "deodorant", "bleer", "barber", "bodylotion", "håndsprit", "vatpinde", "plaster", "hudpleje", "solcreme", "ansigtspleje", "kropspleje", "hårpleje", "hårstyling", "makeup", "mascara", "libero", "pampers")),
    Aisle("pets", 0xFFA78BFA, "Dyr", "Pets", "🐾", 13, listOf("kattemad", "hundemad", "kattegrus", "hundesnack", "dyrefoder", "kattefoder", "hundefoder", "tørfoder", "=whiskas", "=pedigree", "=felix", "=sheba")),
    Aisle("flowers", 0xFF86EFAC, "Blomster & have", "Flowers & garden", "💐", 14, listOf("blomst", "buket", "roser", "tulipan", "orkide", "orkidé", "potteplante", "plante", "=lyng", "krysantemum", "blomsterløg", "knolde", "calathea", "have$", "krukke")),
    Aisle("home", 0xFFD6D3D1, "Bolig & køkken", "Home & kitchen", "🏠", 15, listOf("sengesæt", "lagen", "dyne", "pude", "tæppe", "håndklæde", "gardin", "badeforhæng", "pande", "gryde", "bageform", "bagemåtte", "bageringe", "bagestål", "madkasse", "drikkedunk", "opbevaring", "madopbevaring", "hylde", "stearinlys", "knæklys", "dekoration", "strygejern", "shaker", "termokande", "kniv", "skærebræt")),
    Aisle("clothes", 0xFF93C5FD, "Tøj & tasker", "Clothes & bags", "👕", 16, listOf("strømpe", "sokker", "boxershorts", "trusser", "bh$", "trøje", "bukser", "jakke", "kjole", "flyverdragt", "sko$", "støvler", "hjemmesko", "såler", "taske", "kuffert", "trolley", "pyjamas", "hue", "handsker")),
    Aisle("tech", 0xFF94A3B8, "Elektronik & værktøj", "Tech & tools", "🔌", 17, listOf("powerbank", "batterier", "knapcelle", "oplader", "kabel", "høretelefoner", "højttaler", "led", "lampe", "boremaskine", "skruetrækker", "værktøj", "symaskine", "støvsuger", "cykel", "bil$")),
    Aisle("toys", 0xFFFCD34D, "Legetøj & hobby", "Toys & hobby", "🧸", 18, listOf("legetøj", "puslespil", "spil$", "bog$", "=bog", "bøger", "malebog", "akvarel", "maling", "garn", "strømpegarn", "perler", "lego", "dukke", "bamse", "halloween", "kostume", "pensler")),
)

val OTHER_AISLE = Aisle("other", 0xFFA1A1AA, "Alt andet", "Everything else", "🛍️", 19)
val ALL_AISLES = AISLES + OTHER_AISLE
val AISLE_BY_ID: Map<String, Aisle> = ALL_AISLES.associateBy { it.id }

/** Aisles in walking order (produce first, "other" last). */
val AISLES_WALKING_ORDER: List<Aisle> = ALL_AISLES.sortedBy { it.order }

/** Walking-order rank of an aisle id; unknown ids go last. */
fun aisleRank(id: String?): Int = AISLE_BY_ID[id]?.order ?: 99

/**
 * Aisles that hold nothing edible. Drink aisles (incl. alcohol) count as food here:
 * the Non-Food filter is for the "what else is on offer" shop, not for diet.
 */
val NON_FOOD_AISLES = setOf("household", "care", "pets", "flowers", "home", "clothes", "tech", "toys")

fun isNonFoodAisle(aisle: String?): Boolean = aisle != null && aisle in NON_FOOD_AISLES

private enum class RuleKind { Exact, Suffix, Contains }
private data class Rule(val kind: RuleKind, val term: String)

private val COMPILED: List<Pair<String, List<Rule>>> = AISLES.map { aisle ->
    aisle.id to aisle.words.map { raw ->
        when {
            raw.startsWith("=") -> Rule(RuleKind.Exact, normalize(raw.drop(1)))
            raw.endsWith("$") -> Rule(RuleKind.Suffix, normalize(raw.dropLast(1)))
            else -> Rule(RuleKind.Contains, normalize(raw))
        }
    }
}

/** Aisle id for a product name; a known [aiAisle] from the server wins. */
fun classifyAisle(productName: String?, aiAisle: String? = null): String {
    if (aiAisle != null && AISLE_BY_ID.containsKey(aiAisle)) return aiAisle
    val name = normalize(productName)
    val text = " $name "
    val words = name.split(' ')
    for ((id, rules) in COMPILED) {
        for (rule in rules) {
            if (' ' in rule.term) {
                if (text.contains(" ${rule.term} ")) return id
                continue
            }
            for (w in words) {
                when (rule.kind) {
                    RuleKind.Exact -> if (w == rule.term) return id
                    RuleKind.Suffix -> if (w.endsWith(rule.term)) return id
                    RuleKind.Contains -> if (w.contains(rule.term)) return id
                }
            }
        }
    }
    return OTHER_AISLE.id
}

fun Offer.aisle(): String = classifyAisle(productName, aiAisle)

fun Offer.isNonFood(): Boolean = isNonFoodAisle(aisle())

// --- Stores --------------------------------------------------------------------------------

private val STORE_COLORS = mapOf(
    "netto" to 0xFFFACC15, "lidl" to 0xFF2563EB, "rema 1000" to 0xFF1D4ED8, "rema" to 0xFF1D4ED8,
    "føtex" to 0xFF0EA5E9, "fotex" to 0xFF0EA5E9, "bilka" to 0xFF0284C7, "coop" to 0xFFE11D48,
    "coop 365" to 0xFF16A34A, "365discount" to 0xFF16A34A, "kvickly" to 0xFFDC2626,
    "superbrugsen" to 0xFFEF4444, "brugsen" to 0xFFEF4444, "meny" to 0xFFB91C1C, "spar" to 0xFF16A34A,
    "min købmand" to 0xFF16A34A, "aldi" to 0xFF0369A1, "lovbjerg" to 0xFFF59E0B, "løvbjerg" to 0xFFF59E0B,
)

/** ARGB colour for a store chip; unknown stores get a stable hue. */
fun storeColor(storeName: String?): Long {
    val key = storeName.orEmpty().lowercase(Locale.ROOT).trim()
    STORE_COLORS[key]?.let { return it }
    var hash = 0
    for (ch in key) hash = (hash * 31 + ch.code) % 360
    return hsvToArgb(hash.toFloat(), 0.62f, 0.86f)
}

/** Opaque ARGB from hue (0–360), saturation and value (0–1), like android.graphics.Color.HSVToColor. */
internal fun hsvToArgb(hue: Float, saturation: Float, value: Float): Long {
    val h = ((hue % 360f) + 360f) % 360f
    val c = value * saturation
    val x = c * (1 - abs((h / 60f) % 2f - 1))
    val m = value - c
    val (r, g, b) = when ((h / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255).toLong()
    return 0xFF000000L or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

// --- Search --------------------------------------------------------------------------------

// English (and a few everyday) words mapped to the Danish words used in the catalogue.
private val SYNONYMS: Map<String, List<String>> = mapOf(
    "coffee" to listOf("kaffe"), "tea" to listOf("te"), "chicken" to listOf("kylling"), "beef" to listOf("okse"),
    "pork" to listOf("svin", "gris", "flæsk"), "mince" to listOf("hakket"), "minced" to listOf("hakket"),
    "meat" to listOf("kød"), "fish" to listOf("fisk"), "salmon" to listOf("laks"), "shrimp" to listOf("rejer"),
    "prawns" to listOf("rejer"), "cod" to listOf("torsk"), "tuna" to listOf("tun"), "ham" to listOf("skinke"),
    "sausage" to listOf("pølse"), "sausages" to listOf("pølse"), "bacon" to listOf("bacon"), "turkey" to listOf("kalkun"),
    "lamb" to listOf("lam"), "cheese" to listOf("ost"), "milk" to listOf("mælk"), "butter" to listOf("smør"),
    "cream" to listOf("fløde"), "egg" to listOf("æg"), "eggs" to listOf("æg"), "yogurt" to listOf("yoghurt"),
    "yoghurt" to listOf("yoghurt"), "bread" to listOf("brød"), "rye" to listOf("rugbrød"), "flour" to listOf("mel"),
    "sugar" to listOf("sukker"), "rice" to listOf("ris"), "pasta" to listOf("pasta"), "noodles" to listOf("nudler"),
    "oil" to listOf("olie"), "salt" to listOf("salt"), "honey" to listOf("honning"), "jam" to listOf("syltetøj", "marmelade"),
    "beer" to listOf("øl"), "wine" to listOf("vin"), "soda" to listOf("sodavand"), "water" to listOf("vand"),
    "juice" to listOf("juice"), "chocolate" to listOf("chokolade"), "candy" to listOf("slik"), "sweets" to listOf("slik"),
    "crisps" to listOf("chips"), "nuts" to listOf("nødder"), "cookies" to listOf("kiks", "småkager"), "cake" to listOf("kage"),
    "icecream" to listOf("is"), "apple" to listOf("æble"), "apples" to listOf("æble"), "banana" to listOf("banan"),
    "bananas" to listOf("banan"), "orange" to listOf("appelsin"), "lemon" to listOf("citron"), "tomato" to listOf("tomat"),
    "tomatoes" to listOf("tomat"), "potato" to listOf("kartof"), "potatoes" to listOf("kartof"),
    "carrot" to listOf("gulerod", "gulerød"), "carrots" to listOf("gulerød"), "onion" to listOf("løg"), "onions" to listOf("løg"),
    "garlic" to listOf("hvidløg"), "cucumber" to listOf("agurk"), "lettuce" to listOf("salat"), "salad" to listOf("salat"),
    "pepper" to listOf("peber"), "mushrooms" to listOf("champignon", "svampe"), "berries" to listOf("bær"),
    "strawberries" to listOf("jordbær"), "grapes" to listOf("vindruer", "druer"), "fruit" to listOf("frugt"),
    "vegetables" to listOf("grønt", "grøntsager"), "frozen" to listOf("frost", "frossen"), "pizza" to listOf("pizza"),
    "diapers" to listOf("bleer"), "nappies" to listOf("bleer"), "detergent" to listOf("vaskemiddel"),
    "toothpaste" to listOf("tandpasta"), "soap" to listOf("sæbe"), "shampoo" to listOf("shampoo"),
    "toilet" to listOf("toiletpapir"), "cat" to listOf("kat"), "dog" to listOf("hund"), "flowers" to listOf("blomster", "buket"),
    "candles" to listOf("lys"), "breakfast" to listOf("morgenmad", "havregryn", "müsli"), "oatmeal" to listOf("havregryn"),
    "oats" to listOf("havregryn"), "cereal" to listOf("müsli", "cornflakes"), "baby" to listOf("baby"),
    "organic" to listOf("øko", "økologisk"), "cheap" to emptyList(), "deal" to emptyList(), "offer" to emptyList(),
)

/** True when [a] and [b] differ by at most one insertion, deletion or substitution. */
fun levenshteinWithin1(a: String, b: String): Boolean {
    if (a == b) return true
    val la = a.length
    val lb = b.length
    if (abs(la - lb) > 1) return false
    var i = 0
    var j = 0
    var edits = 0
    while (i < la && j < lb) {
        if (a[i] == b[j]) { i++; j++; continue }
        if (++edits > 1) return false
        when {
            la > lb -> i++
            lb > la -> j++
            else -> { i++; j++ }
        }
    }
    return edits + (la - i) + (lb - j) <= 1
}

private fun expandToken(token: String, fuzzy: Boolean): List<String> {
    var syn = SYNONYMS[token]
    if (syn == null && fuzzy && token.length >= 4) {
        val key = SYNONYMS.keys.firstOrNull { it.length >= 4 && levenshteinWithin1(token, it) }
        if (key != null) syn = SYNONYMS[key]
    }
    return if (!syn.isNullOrEmpty()) listOf(token) + syn.map(::normalize) else listOf(token)
}

// Short words ("ost", "øl", "is") only count at the start or end of a word in the name.
private fun variantMatches(variant: String, haystack: String, nameWords: List<String>): Boolean {
    if (!haystack.contains(variant)) return false
    if (variant.length > 3) return true
    return nameWords.any { it.startsWith(variant) || it.endsWith(variant) }
}

fun buildSearchIndex(offer: Offer): String =
    normalize("${offer.productName} ${offer.description.orEmpty()} ${offer.storeName} ${offer.quantity.orEmpty()}")

/**
 * Every query token must appear (directly or via synonym); product-name hits score higher. With
 * [fuzzy], one-letter typos match and up to half the tokens may miss. 0 = no match.
 */
fun scoreOffer(tokens: List<String>, nameNorm: String, haystack: String, fuzzy: Boolean = false): Int {
    if (tokens.isEmpty()) return 1
    var score = 0
    var missed = 0
    val hayWords = nameNorm.split(' ')
    for (token in tokens) {
        val syn = SYNONYMS[token]
        if (syn != null && syn.isEmpty()) continue
        var best = 0
        for (variant in expandToken(token, fuzzy)) {
            if (!variantMatches(variant, haystack, hayWords)) continue
            val s = when {
                nameNorm.startsWith(variant) -> 6
                nameNorm.contains(" $variant") -> 4
                nameNorm.contains(variant) -> 2
                else -> 1
            }
            if (s > best) best = s
        }
        if (best == 0 && fuzzy && token.length >= 4) {
            if (hayWords.any { w -> w.length >= 4 && (levenshteinWithin1(token, w) || levenshteinWithin1(token, w.take(token.length))) }) best = 1
        }
        if (best == 0) {
            if (!fuzzy) return 0
            missed++
            continue
        }
        score += best
    }
    if (missed * 2 > tokens.size) return 0
    return maxOf(score, 1)
}

/** An offer with its search text precomputed, so typing stays smooth over ~1000 offers. */
data class IndexedOffer(
    val offer: Offer,
    val nameNorm: String,
    val haystack: String,
    val aisle: String,
    /** Anti-inflammatory group id (see [ANTI_INFLAM_GROUPS]), or null when the offer isn't one. */
    val antiInflam: String? = null,
) {
    val nonFood: Boolean get() = isNonFoodAisle(aisle)
}

fun indexOffers(offers: List<Offer>): List<IndexedOffer> = offers.map {
    val aisle = it.aisle()
    IndexedOffer(it, normalize(it.productName), buildSearchIndex(it), aisle, it.antiInflammatoryGroup(aisle)?.id)
}

val POPULAR_SEARCHES = listOf("kaffe", "kylling", "hakket", "ost", "laks", "smør", "æg", "frugt", "chokolade", "øl", "vin", "pizza", "is", "bleer", "vaskemiddel", "blomster")

private val STOP_WORDS = setOf("eller", "med", "og", "til", "fra", "uden", "dansk", "danske", "flere", "varianter", "pr", "stk", "pcs", "ass", "the", "for", "per", "mini", "maxi", "stor", "store", "lille", "gram", "liter", "pakke")

/** Autocomplete vocabulary: product-name words with how many offers mention them, most common first. */
fun buildVocabulary(offers: List<IndexedOffer>): List<Pair<String, Int>> {
    val counts = HashMap<String, Int>()
    for (o in offers) {
        for (w in o.nameNorm.split(' ').toSet()) {
            if (w.length < 3 || w.any { it.isDigit() } || w in STOP_WORDS) continue
            counts[w] = (counts[w] ?: 0) + 1
        }
    }
    return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
}
