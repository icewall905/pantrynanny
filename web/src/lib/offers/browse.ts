// Browse-page filtering and sorting (port of the Android ui/offers/OfferFilters.kt).

import type { Offer, ProductAction } from '../../api/offers'
import { favouriteKey, isFavourite, isHidden } from './actions'
import { dateWindow, isNewOffer, offerValidity, overlaps, todayDay, type DateFilter, type Day } from './dates'
import { daCollator, normalize, tokenize } from './normalize'
import { scoreOffer, type IndexedOffer } from './search'
import { bestUnitPrice } from './unitPrice'

/** smart = best match (when searching) then newest. */
export type OfferSort = 'smart' | 'unit' | 'price' | 'ending' | 'start' | 'newest' | 'name'
export const OFFER_SORTS: readonly OfferSort[] = ['smart', 'unit', 'price', 'ending', 'start', 'newest', 'name']

export type QuickFilter = 'new' | 'ending' | 'upcoming' | 'favourites' | 'cheaper'
export const QUICK_FILTERS: readonly QuickFilter[] = ['new', 'ending', 'upcoming', 'favourites', 'cheaper']

export interface BrowseFilters {
  query: string
  /** Empty = every store. */
  stores: ReadonlySet<string>
  aisle: string | null
  quick: ReadonlySet<QuickFilter>
  sort: OfferSort
  date: DateFilter
  /** Only anti-inflammatory offers… */
  antiInflam: boolean
  /** …of this group (with antiInflam). */
  aiGroup: string | null
  /** Only non-food offers. */
  nonFood: boolean
}

export const DEFAULT_BROWSE_FILTERS: BrowseFilters = {
  query: '',
  stores: new Set(),
  aisle: null,
  quick: new Set(),
  sort: 'smart',
  date: 'any',
  antiInflam: false,
  aiGroup: null,
  nonFood: false,
}

/** Nothing narrowed down: the browse front page (aisle tiles + newest). */
export function isBrowsing(f: BrowseFilters): boolean {
  return (
    !f.query.trim() &&
    f.aisle == null &&
    f.aiGroup == null &&
    f.quick.size === 0 &&
    f.stores.size === 0 &&
    f.date === 'any' &&
    f.sort === 'smart'
  )
}

export interface FilterContext {
  hidden: ReadonlySet<string>
  favourites: ReadonlySet<string>
  /** For the "cheaper" quick filter (see SameProductIndex.cheaperElsewhere). */
  hasCheaper?: (offer: Offer) => boolean
  today?: Day
  now?: number
}

/**
 * Live, non-hidden offers matching `f`, sorted. Search falls back to the forgiving (typo / English)
 * matcher when the strict one finds fewer than three.
 */
export function filterOffers(all: readonly IndexedOffer[], f: BrowseFilters, ctx: FilterContext): IndexedOffer[] {
  const { hidden, favourites, hasCheaper = () => false, today = todayDay(), now = Date.now() } = ctx
  const tokens = tokenize(f.query)
  const window = dateWindow(f.date, today)
  const pass = (o: IndexedOffer): boolean => {
    const offer = o.offer
    const v = offerValidity(offer, today)
    if (!v.live) return false
    if (isHidden(offer, hidden)) return false
    if (f.stores.size > 0 && !f.stores.has(offer.store_name)) return false
    if (f.aisle != null && o.aisle !== f.aisle) return false
    if (f.antiInflam && o.antiInflam == null) return false
    if (f.nonFood && !o.nonFood) return false
    if (f.antiInflam && f.aiGroup != null && o.antiInflam !== f.aiGroup) return false
    if (!overlaps(v, window)) return false
    if (f.quick.has('new') && !isNewOffer(offer, 48, now)) return false
    if (f.quick.has('ending') && !v.endsSoon) return false
    if (f.quick.has('upcoming') && !v.upcoming) return false
    if (f.quick.has('favourites') && !isFavourite(offer, favourites)) return false
    if (f.quick.has('cheaper') && !hasCheaper(offer)) return false
    return true
  }
  type Hit = { o: IndexedOffer; score: number }
  const base = all.filter(pass)
  const score = (fuzzy: boolean): Hit[] =>
    base.flatMap((o) => {
      const s = scoreOffer(tokens, o.nameNorm, o.haystack, fuzzy)
      return s > 0 ? [{ o, score: s }] : []
    })
  let hits = score(false)
  if (tokens.length > 0 && hits.length < 3) {
    const fuzzy = score(true)
    if (fuzzy.length > hits.length) hits = fuzzy
  }
  const newest = (a: Hit, b: Hit) => {
    const x = a.o.offer.created_at ?? ''
    const y = b.o.offer.created_at ?? ''
    return x < y ? 1 : x > y ? -1 : 0
  }
  const v = (h: Hit) => offerValidity(h.o.offer, today)
  const MAX = Number.MAX_VALUE
  const unit = (h: Hit) => {
    const u = bestUnitPrice(h.o.offer)
    return u && u.unit !== 'stk' ? u.value : MAX
  }
  const sorters: Record<OfferSort, (a: Hit, b: Hit) => number> = {
    price: (a, b) => (a.o.offer.price ?? MAX) - (b.o.offer.price ?? MAX),
    unit: (a, b) => unit(a) - unit(b),
    ending: (a, b) => (v(a).daysLeft ?? 9999) - (v(b).daysLeft ?? 9999),
    start: (a, b) => {
      const sa = v(a).start ?? ''
      const sb = v(b).start ?? ''
      if (sa !== sb) return sa < sb ? -1 : 1
      const ea = v(a).end ?? '￿'
      const eb = v(b).end ?? '￿'
      return ea < eb ? -1 : ea > eb ? 1 : 0
    },
    newest,
    name: (a, b) => daCollator.compare(a.o.offer.product_name, b.o.offer.product_name),
    smart: tokens.length > 0 ? (a, b) => b.score - a.score || newest(a, b) : newest,
  }
  return hits.sort(sorters[f.sort]).map((h) => h.o)
}

/** Live, visible offers per aisle id (aisle tile counts). */
export function aisleCounts(
  all: readonly IndexedOffer[],
  hidden: ReadonlySet<string>,
  today: Day = todayDay(),
): Map<string, number> {
  const out = new Map<string, number>()
  for (const o of all) {
    if (!offerValidity(o.offer, today).live || isHidden(o.offer, hidden)) continue
    out.set(o.aisle, (out.get(o.aisle) ?? 0) + 1)
  }
  return out
}

/** Live, visible anti-inflammatory offers per group id. */
export function antiInflamCounts(
  all: readonly IndexedOffer[],
  hidden: ReadonlySet<string>,
  today: Day = todayDay(),
): Map<string, number> {
  const out = new Map<string, number>()
  for (const o of all) {
    if (o.antiInflam == null || !offerValidity(o.offer, today).live || isHidden(o.offer, hidden)) continue
    out.set(o.antiInflam, (out.get(o.antiInflam) ?? 0) + 1)
  }
  return out
}

/** Saved tab: favourites currently on offer, and favourites with no live offer this week. */
export function splitSaved(
  all: readonly IndexedOffer[],
  actions: readonly ProductAction[],
  today: Day = todayDay(),
): { live: IndexedOffer[]; offOffer: ProductAction[] } {
  const favourites = actions.filter((a) => a.action === 'favorite')
  const keys = new Set(favourites.map((a) => favouriteKey(a.product_name, a.store_name)))
  const live = all.filter((o) => isFavourite(o.offer, keys) && offerValidity(o.offer, today).live)
  const liveNames = new Set(live.map((o) => normalize(o.offer.product_name)))
  return {
    live,
    offOffer: favourites.filter((a) => !liveNames.has(normalize(a.product_name))),
  }
}

/** Store names, most offers first, then A–Z. */
export function storeNames(all: readonly IndexedOffer[]): string[] {
  const counts = new Map<string, number>()
  for (const o of all)
    if (o.offer.store_name.trim()) counts.set(o.offer.store_name, (counts.get(o.offer.store_name) ?? 0) + 1)
  return [...counts.entries()].sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0)).map(([k]) => k)
}

/** First logo seen per store. */
export function storeLogos(all: readonly IndexedOffer[]): Map<string, string> {
  const out = new Map<string, string>()
  for (const o of all)
    if (o.offer.logo_url && !out.has(o.offer.store_name)) out.set(o.offer.store_name, o.offer.logo_url)
  return out
}

/** Deal row: how far under the monitor's limit (0–100), or null without a limit. */
export function percentUnder(price: number | null | undefined, limit: number | null | undefined): number | null {
  if (price == null || limit == null || limit <= 0) return null
  return Math.min(100, Math.max(0, Math.trunc((1 - price / limit) * 100)))
}
