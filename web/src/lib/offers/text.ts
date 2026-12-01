// Offer wording. The logic returns structured labels; these helpers turn them into an i18n key
// (strings in src/i18n/features/offerText.{da,en}.json, namespace "offerText") plus interpolation
// values, with dates already formatted for the language:
//
//   const { key, values } = validityText(v.label, lang)   // lang = langOf(i18n.language)
//   t(key, values)

import type { Group, GroupBy } from './list'
import type { CheaperElsewhere } from './priceCompare'
import { aisleName, type Lang } from './aisles'
import { dayOf, epochDay, type Day, type RelativeAge, type Validity, type ValidityLabel } from './dates'
import { formatKr } from './normalize'

export interface I18nText {
  key: string
  values?: Record<string, string | number>
}

const NS = 'offerText'

const DAY_FMT: Record<Lang, Intl.DateTimeFormat> = {
  da: new Intl.DateTimeFormat('da-DK', {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  }),
  en: new Intl.DateTimeFormat('en-GB', {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  }),
}
const WEEKDAY_FMT: Record<Lang, Intl.DateTimeFormat> = {
  da: new Intl.DateTimeFormat('da-DK', { weekday: 'short', timeZone: 'UTC' }),
  en: new Intl.DateTimeFormat('en-GB', { weekday: 'short', timeZone: 'UTC' }),
}

const asDate = (day: Day) => new Date(epochDay(day) * 86_400_000)

/** "9. nov." / "9 Nov". */
export function formatDay(day: Day, lang: Lang): string {
  return DAY_FMT[lang].format(asDate(day))
}

/** A backend timestamp (or bare date) as a Copenhagen day, formatted; "" when unreadable. */
export function formatOfferDate(iso: string | null | undefined, lang: Lang): string {
  const d = dayOf(iso)
  return d ? formatDay(d, lang) : ''
}

/** "tor." / "Thu". */
export function weekdayShort(day: Day, lang: Lang): string {
  return WEEKDAY_FMT[lang].format(asDate(day))
}

/** null for kind "none" (show nothing). */
export function validityText(label: ValidityLabel, lang: Lang): I18nText | null {
  const k = `${NS}.validity.${label.kind}`
  switch (label.kind) {
    case 'none':
      return null
    case 'startsOn':
      return { key: k, values: { day: weekdayShort(label.date, lang) } }
    case 'startsDate':
    case 'until':
      return { key: k, values: { date: formatDay(label.date, lang) } }
    case 'daysLeft':
      return { key: k, values: { count: label.days } }
    default:
      return { key: k }
  }
}

/** "9. nov. – 15. nov.", "Til 15. nov." or null. */
export function validityRangeText(v: Pick<Validity, 'start' | 'end'>, lang: Lang): I18nText | null {
  if (v.start && v.end)
    return {
      key: `${NS}.validity.range`,
      values: { from: formatDay(v.start, lang), to: formatDay(v.end, lang) },
    }
  if (v.end)
    return {
      key: `${NS}.validity.until`,
      values: { date: formatDay(v.end, lang) },
    }
  return null
}

export function relativeAgeText(age: RelativeAge): I18nText {
  return age.kind === 'justNow'
    ? { key: `${NS}.age.justNow` }
    : { key: `${NS}.age.${age.kind}`, values: { count: age.n } }
}

/** Keys for enum-like choices: offerText.dateFilter.*, groupBy.*, sortBy.*, offerSort.*, quick.* */
export const enumKey = (group: 'dateFilter' | 'groupBy' | 'sortBy' | 'offerSort' | 'quick', value: string) =>
  `${NS}.${group}.${value}`

/**
 * Heading for a list group: store name, "Alle butikker"/"Any store" (i18n), aisle name, or null
 * for one flat list. Plain strings come back as `{ text }`.
 */
export function groupTitle(
  group: Pick<Group, 'key' | 'isAnyStore'>,
  groupBy: GroupBy,
  lang: Lang,
): { text: string } | I18nText | null {
  if (groupBy === 'none') return null
  if (groupBy === 'aisle') return { text: aisleName(group.key, lang) }
  if (group.isAnyStore) return { key: `${NS}.anyStore` }
  return { text: group.key }
}

const unitSuffix = (unit: string | null) => (unit ? `/${unit}` : '')

/** "Netto har den til 96 kr/kg" / "Netto has this for 96 kr/kg". */
export function cheaperLabel(c: CheaperElsewhere): I18nText {
  return {
    key: `${NS}.cheaperLabel`,
    values: {
      store: c.offer.store_name,
      price: formatKr(c.price),
      unit: unitSuffix(c.unit),
    },
  }
}

/** Card-sized: "Billigere i Netto · 29 kr" / "Cheaper at Netto · 29 kr". */
export function cheaperShort(c: CheaperElsewhere): I18nText {
  return {
    key: `${NS}.cheaperShort`,
    values: {
      store: c.offer.store_name,
      price: formatKr(c.price),
      unit: unitSuffix(c.unit),
    },
  }
}
