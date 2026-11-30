package dk.pantrynanny.app.domain.offers

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// Danish and English wording for the offer labels. Kept beside the logic (not in strings.xml) so
// it stays testable on the JVM; pick the language from the app locale with [OfferLang.from].

enum class OfferLang {
    Da, En;

    val locale: Locale get() = if (this == Da) DA_LOCALE else Locale.UK

    companion object {
        /** Danish unless the locale is English (the app's default language is Danish). */
        fun from(locale: Locale): OfferLang = if (locale.language == "en") En else Da
    }
}

private val DA_LOCALE = Locale.forLanguageTag("da-DK")
private val SHORT_DATE_DA = DateTimeFormatter.ofPattern("d. MMM", DA_LOCALE)
private val SHORT_DATE_EN = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

/** "9. nov." / "9 Nov". */
fun formatDay(date: LocalDate, lang: OfferLang): String =
    date.format(if (lang == OfferLang.Da) SHORT_DATE_DA else SHORT_DATE_EN)

fun formatDay(iso: String?, lang: OfferLang): String = dayOf(iso)?.let { formatDay(it, lang) } ?: ""

fun DayOfWeek.shortName(lang: OfferLang): String = getDisplayName(TextStyle.SHORT, lang.locale)

/** "" for [ValidityLabel.None]. */
fun ValidityLabel.text(lang: OfferLang): String {
    val da = lang == OfferLang.Da
    return when (this) {
        ValidityLabel.None -> ""
        ValidityLabel.StartsTomorrow -> if (da) "Starter i morgen" else "Starts tomorrow"
        is ValidityLabel.StartsOn -> (if (da) "Starter " else "Starts ") + day.shortName(lang)
        is ValidityLabel.StartsDate -> (if (da) "Starter " else "Starts ") + formatDay(date, lang)
        ValidityLabel.LastDay -> if (da) "Sidste dag" else "Last day"
        ValidityLabel.EndsTomorrow -> if (da) "Slutter i morgen" else "Ends tomorrow"
        is ValidityLabel.DaysLeft -> if (da) "$days dage tilbage" else "$days days left"
        ValidityLabel.LongRunning -> if (da) "Løber længe" else "Long-running"
        is ValidityLabel.Until -> (if (da) "Til " else "Until ") + formatDay(date, lang)
    }
}

/** "9. nov. – 15. nov.", "Til 15. nov." or "". */
fun Validity.rangeText(lang: OfferLang): String = when {
    start != null && end != null -> "${formatDay(start, lang)} – ${formatDay(end, lang)}"
    end != null -> (if (lang == OfferLang.Da) "Til " else "Until ") + formatDay(end, lang)
    else -> ""
}

fun RelativeAge.text(lang: OfferLang): String {
    val da = lang == OfferLang.Da
    return when (this) {
        RelativeAge.JustNow -> if (da) "lige nu" else "just now"
        is RelativeAge.Minutes -> if (da) "for $n min. siden" else "${n}m ago"
        is RelativeAge.Hours -> if (da) "for $n t. siden" else "${n}h ago"
        is RelativeAge.Days -> if (da) "for $n d. siden" else "${n}d ago"
    }
}

fun DateFilter.text(lang: OfferLang): String {
    val da = lang == OfferLang.Da
    return when (this) {
        DateFilter.Any -> if (da) "Alle datoer" else "Any date"
        DateFilter.Today -> if (da) "Gælder i dag" else "Valid today"
        DateFilter.Week -> if (da) "Denne uge" else "This week"
        DateFilter.Next -> if (da) "Næste uge" else "Next week"
    }
}

fun GroupBy.text(lang: OfferLang): String {
    val da = lang == OfferLang.Da
    return when (this) {
        GroupBy.Store -> if (da) "Butik" else "Store"
        GroupBy.Aisle -> if (da) "Afdeling" else "Aisle"
        GroupBy.None -> if (da) "Liste" else "List"
    }
}

fun SortBy.text(lang: OfferLang): String {
    val da = lang == OfferLang.Da
    return when (this) {
        SortBy.Aisle -> if (da) "Gårute" else "Walking order"
        SortBy.Newest -> if (da) "Nyeste først" else "Newest first"
        SortBy.Az -> if (da) "A–Å" else "A–Z"
        SortBy.Price -> if (da) "Pris" else "Price"
    }
}

fun Aisle.name(lang: OfferLang): String = if (lang == OfferLang.Da) nameDa else nameEn

fun AntiInflamGroup.name(lang: OfferLang): String = if (lang == OfferLang.Da) nameDa else nameEn

fun AntiInflamGroup.why(lang: OfferLang): String = if (lang == OfferLang.Da) whyDa else whyEn

fun antiInflamExcluded(lang: OfferLang): String = if (lang == OfferLang.Da) ANTI_INFLAM_EXCLUDED_DA else ANTI_INFLAM_EXCLUDED_EN

/** Heading for a list group: store name, "Alle butikker"/"Any store", aisle name, or "" for one flat list. */
fun Group.title(groupBy: GroupBy, lang: OfferLang): String = when {
    groupBy == GroupBy.None -> ""
    groupBy == GroupBy.Aisle -> AISLE_BY_ID[key]?.name(lang) ?: key
    isAnyStore -> if (lang == OfferLang.Da) "Alle butikker" else "Any store"
    else -> key
}

private fun unitSuffix(unit: String?) = unit?.let { "/$it" }.orEmpty()

/** "Netto har den til 96 kr/kg" / "Netto has this for 96 kr/kg". */
fun CheaperElsewhere.label(lang: OfferLang): String =
    if (lang == OfferLang.Da) "${offer.storeName} har den til ${formatKr(price)} kr${unitSuffix(unit)}"
    else "${offer.storeName} has this for ${formatKr(price)} kr${unitSuffix(unit)}"

/** Card-sized: "Billigere i Netto · 29 kr" / "Cheaper at Netto · 29 kr". */
fun CheaperElsewhere.short(lang: OfferLang): String =
    if (lang == OfferLang.Da) "Billigere i ${offer.storeName} · ${formatKr(price)} kr${unitSuffix(unit)}"
    else "Cheaper at ${offer.storeName} · ${formatKr(price)} kr${unitSuffix(unit)}"

/** "96 kr/kg", "12,50 kr/stk" (Danish "stk" is kept in English too, as on the price tags). */
fun UnitPrice.text(): String = "${formatKr(value)} kr/$unit"
