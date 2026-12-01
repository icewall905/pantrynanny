// Same product at several stores: "Netto has this for 29 kr", and the cheapest shopping trip
// (port of the Android PriceCompare.kt).
//
// Two offers are the same product when their meaningful name words (no numbers, units, filler or
// chain names) are identical. An "X eller Y" bundle also matches a plain offer whose words it
// contains and whose pack is of a similar size (within a factor of two), never the other way round.
// Prices are compared per kg or per litre when both offers have one, otherwise only when the pack
// sizes read the same.

import type { Offer } from '../../api/offers'
import { offerAisle } from './aisles'
import { offerValidity, todayDay, type Day } from './dates'
import type { Entry } from './list'
import { normalize } from './normalize'
import type { IndexedOffer } from './search'

const COMPARE_STOP = new Set([
  'eller',
  'med',
  'og',
  'til',
  'fra',
  'uden',
  'dansk',
  'danske',
  'flere',
  'varianter',
  'pr',
  'stk',
  'pcs',
  'ass',
  'the',
  'for',
  'per',
  'mini',
  'maxi',
  'stor',
  'store',
  'lille',
  'gram',
  'liter',
  'pakke',
  'fx',
  'valgfri',
  'forskellige',
  'sorter',
  'frit',
  'valg',
])
const CHAIN_WORDS = new Set([
  'netto',
  'rema',
  'lidl',
  'føtex',
  'fotex',
  'bilka',
  'coop',
  '365discount',
  'kvickly',
  'superbrugsen',
  'brugsen',
  'meny',
  'spar',
  'aldi',
  'løvbjerg',
  'lovbjerg',
  'min',
  'købmand',
])

/** Store brands: a chain's own label says nothing about the product. Removed as whole phrases. */
const STORE_BRANDS = [
  // Lidl
  'madværket',
  'deluxe',
  'milbona',
  'favorina',
  'freshona',
  'pålægsslagteren',
  'chef select',
  'tastino',
  'belbake',
  'havblå',
  'combino',
  'bellarom',
  'alesto',
  'primadonna',
  'harvest basket',
  'cien',
  'ocean sea',
  'formil',
  'crownfield',
  'dulano selection',
  'dulano',
  'fin carré',
  'bon gelati',
  'gelatelli',
  'snack day',
  'solevita',
  'freeway',
  'pilos',
  'nixe',
  'vitasia',
  'kania',
  'italiamo',
  'eridanous',
  'mcennedy',
  'sondey',
  'baresa',
  'envia',
  'golden bridge',
  'trattoria alfredo',
  'w5',
  'livarno',
  'parkside',
  'silvercrest',
  'esmara',
  'lupilu',
  'floralys',
  // Netto, Coop, Salling
  'premieur',
  'princip',
  'øgo',
  'änglamark',
  'x tra',
  'salling',
  'budget',
].map((b) => ` ${normalize(b)} `)

/** The words that identify a product across stores. */
export function compareTokens(productName: string | null | undefined): Set<string> {
  let text = ` ${normalize(productName)} `
  for (const b of STORE_BRANDS) text = text.split(b).join(' ')
  return new Set(
    text
      .trim()
      .split(' ')
      .filter((w) => w.length >= 3 && !/\d/.test(w) && !COMPARE_STOP.has(w) && !CHAIN_WORDS.has(w)),
  )
}

const BUNDLE_SPLIT = /\s+eller\s+|\/|,/i

/** "X eller Y", "X, Y" or Lidl's "X/Y": the offer covers several products. */
function isBundle(productName: string | null | undefined): boolean {
  return (productName ?? '').split(BUNDLE_SPLIT).filter((p) => p.trim()).length > 1
}

const setEq = (a: ReadonlySet<string>, b: ReadonlySet<string>) => a.size === b.size && [...a].every((x) => b.has(x))

/**
 * The products a bundle stands for, as token sets: "KiMs chips eller snacks" → {kims, chips},
 * {snacks}. In a two-way bundle a one-word alternative borrows the name's first and last word.
 */
export function bundleVariants(productName: string | null | undefined): Set<string>[] {
  const parts = (productName ?? '')
    .split(BUNDLE_SPLIT)
    .map(compareTokens)
    .filter((p) => p.size > 0)
  if (parts.length < 2) return []
  const all = compareTokens(productName)
  const words = normalize(productName).split(' ')
  const first = words.find((w) => all.has(w))
  const last = [...words].reverse().find((w) => all.has(w))
  if (parts.length !== 2) return parts
  return parts.map((p) => (p.size === 1 ? new Set([...p, ...[first, last].filter((x): x is string => !!x)]) : p))
}

/** Never compared across stores: generic non-food names ("Hjemmesko", "Lanterne") are different products. */
const NO_COMPARE_AISLES = new Set(['home', 'clothes', 'tech', 'toys', 'flowers'])

const PACK = /(\d+(?:[.,]\d+)?)\s*(kg|g|l|cl|ml)\b/

/** Pack size in grams or millilitres, when the quantity text says it. */
export function packAmount(quantity: string | null | undefined): number | null {
  const m = PACK.exec((quantity ?? '').toLowerCase())
  if (!m) return null
  const n = Number(m[1].replace(',', '.'))
  if (!Number.isFinite(n)) return null
  return n * (m[2] === 'kg' || m[2] === 'l' ? 1000 : m[2] === 'cl' ? 10 : 1)
}

/** Packs within a factor of two of each other (unknown sizes don't block a match). */
function similarPack(a: string | null | undefined, b: string | null | undefined): boolean {
  const x = packAmount(a)
  const y = packAmount(b)
  if (x == null || y == null) return true
  return Math.max(x, y) <= 2 * Math.min(x, y)
}

export interface ComparablePrice {
  mine: number
  theirs: number
  unit: 'kg' | 'l' | null
}

/** Prices of two offers on the same footing, or null when they can't be compared fairly. */
export function comparePrices(a: Offer, b: Offer): ComparablePrice | null {
  if (a.price_per_kg != null && b.price_per_kg != null)
    return { mine: a.price_per_kg, theirs: b.price_per_kg, unit: 'kg' }
  if (a.price_per_l != null && b.price_per_l != null) return { mine: a.price_per_l, theirs: b.price_per_l, unit: 'l' }
  if (a.price == null || b.price == null) return null
  const qa = packAmount(a.quantity)
  const qb = packAmount(b.quantity)
  const samePack = qa != null && qb != null ? Math.abs(qa - qb) < 0.5 : normalize(a.quantity) === normalize(b.quantity)
  return samePack ? { mine: a.price, theirs: b.price, unit: null } : null
}

/** A cheaper offer for the same product at another store. `unit` is "kg", "l" or null (same pack). */
export interface CheaperElsewhere {
  offer: Offer
  price: number
  unit: 'kg' | 'l' | null
  saving: number
}

interface Item {
  offer: Offer
  tokens: Set<string>
}

/** Same-product lookups over the current offers. `today` decides which offers are still live. */
export class SameProductIndex {
  private items: Item[]
  private byWord = new Map<string, Item[]>()
  private today: Day

  constructor(offers: readonly Offer[], today: Day = todayDay()) {
    this.today = today
    this.items = offers
      .filter((o) => offerValidity(o, today).live && (o.price ?? 0) > 0 && !NO_COMPARE_AISLES.has(offerAisle(o)))
      .map((o) => ({ offer: o, tokens: compareTokens(o.product_name) }))
      .filter((i) => i.tokens.size > 0)
    for (const i of this.items)
      for (const w of i.tokens) {
        const l = this.byWord.get(w)
        if (l) l.push(i)
        else this.byWord.set(w, [i])
      }
  }

  private same(mine: Set<string>, variants: Set<string>[], mineOffer: Offer, other: Item): boolean {
    if (setEq(mine, other.tokens)) return true
    return (
      other.tokens.size >= 2 &&
      variants.some((v) => setEq(v, other.tokens)) &&
      !isBundle(other.offer.product_name) &&
      similarPack(mineOffer.quantity, other.offer.quantity)
    )
  }

  /** Offers for the same product at other stores than `offer`'s (any price). */
  matches(offer: Offer): Offer[] {
    const tokens = compareTokens(offer.product_name)
    if (tokens.size === 0 || NO_COMPARE_AISLES.has(offerAisle(offer))) return []
    const variants = bundleVariants(offer.product_name)
    const seen = new Set<Item>()
    const out: Offer[] = []
    for (const w of tokens)
      for (const c of this.byWord.get(w) ?? []) {
        if (seen.has(c)) continue
        seen.add(c)
        if (c.offer.store_name === offer.store_name) continue
        if (this.same(tokens, variants, offer, c)) out.push(c.offer)
      }
    return out
  }

  /** The cheapest same-product offer elsewhere, when it is at least 3 % and 1 kr cheaper. */
  cheaperElsewhere(offer: Offer): CheaperElsewhere | null {
    if (!((offer.price ?? 0) > 0)) return null
    let best: CheaperElsewhere | null = null
    for (const other of this.matches(offer)) {
      const c = comparePrices(offer, other)
      if (!c) continue
      if (c.theirs < c.mine * 0.97 && c.mine - c.theirs >= 1 && (!best || c.theirs < best.price))
        best = {
          offer: other,
          price: c.theirs,
          unit: c.unit,
          saving: c.mine - c.theirs,
        }
    }
    return best
  }

  /**
   * What `offer`'s pack would cost at each store (its own store included): another store's price
   * is scaled by the per-kg / per-litre ratio, so a 500 g pack isn't compared with a 1 kg one.
   */
  pricesByStore(offer: Offer): Map<string, number> {
    const out = new Map<string, number>()
    const base = offer.price
    if (base == null) return out
    if (offerValidity(offer, this.today).live) out.set(offer.store_name, base)
    for (const o of this.matches(offer)) {
      const c = comparePrices(offer, o)
      if (!c || !(c.mine > 0)) continue
      const equiv = (base * c.theirs) / c.mine
      if (equiv < (out.get(o.store_name) ?? Number.MAX_VALUE)) out.set(o.store_name, equiv)
    }
    return out
  }
}

// --- Cheapest trip ---------------------------------------------------------------------------

export interface StoreTrip {
  store: string
  total: number
  covered: number
  /** Titles of priced items this store has no offer for. */
  missing: string[]
}

export interface TripPlan {
  /** Items on the list that are on offer somewhere. */
  pricedItems: number
  /** Best first: most items covered, then lowest total. */
  stores: StoreTrip[]
  /** Buying each item where it is cheapest. */
  splitTotal: number
  splitStores: number
}

/**
 * What the open list costs at each store, based on current offers. An item tied to a specific
 * offer is priced at the same product's offers in other stores; a plain item ("Agurk") at each
 * store's cheapest offer containing its words.
 */
export function planTrip(
  entries: readonly Entry[],
  offers: readonly IndexedOffer[],
  today: Day = todayDay(),
): TripPlan | null {
  const open = entries.filter((e) => !e.item.checked)
  if (open.length === 0 || offers.length === 0) return null
  const same = new SameProductIndex(
    offers.map((o) => o.offer),
    today,
  )
  const live = offers.filter((o) => offerValidity(o.offer, today).live && (o.offer.price ?? 0) > 0)
  const byWord = new Map<string, IndexedOffer[]>()
  for (const o of live)
    for (const w of new Set(o.nameNorm.split(' ')))
      if (w.length >= 3) {
        const l = byWord.get(w)
        if (l) l.push(o)
        else byWord.set(w, [o])
      }

  const plainPrices = (title: string): Map<string, number> => {
    const out = new Map<string, number>()
    const words = normalize(title)
      .split(' ')
      .filter((w) => w.length >= 3)
    if (words.length === 0 || words.length > 3) return out
    let candidates = byWord.get(words[0])
    if (!candidates) return out
    for (const w of words.slice(1)) candidates = candidates.filter((c) => c.nameNorm.split(' ').includes(w))
    for (const c of candidates) {
      const p = c.offer.price!
      if (p < (out.get(c.offer.store_name) ?? Number.MAX_VALUE)) out.set(c.offer.store_name, p)
    }
    return out
  }

  const perItem = open
    .map((e) => ({
      title: e.title,
      prices: e.offer ? same.pricesByStore(e.offer) : plainPrices(e.title),
    }))
    .filter((x) => x.prices.size > 0)
  if (perItem.length === 0) return null

  const stores = new Set(perItem.flatMap((x) => [...x.prices.keys()]))
  const trips: StoreTrip[] = [...stores]
    .map((s) => {
      const have = perItem.filter((x) => x.prices.has(s))
      return {
        store: s,
        total: have.reduce((sum, x) => sum + x.prices.get(s)!, 0),
        covered: have.length,
        missing: perItem.filter((x) => !x.prices.has(s)).map((x) => x.title),
      }
    })
    .sort((a, b) => b.covered - a.covered || a.total - b.total)
  const picks = perItem.map((x) => [...x.prices.entries()].reduce((best, e) => (e[1] < best[1] ? e : best)))
  return {
    pricedItems: perItem.length,
    stores: trips,
    splitTotal: picks.reduce((s, [, p]) => s + p, 0),
    splitStores: new Set(picks.map(([s]) => s)).size,
  }
}
