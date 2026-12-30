// Shopping list × offers (port of the Android ListUtils.kt). PantryNanny items are structured:
// store, price and the linked offer are fields, not a "(Store - 12kr)" tag in the name. Tagged
// names are still parsed, since items synced from LifeHub arrive that way.

import type { Offer } from '../../api/offers'
import type { ShoppingItem } from '../../api/types'
import { aisleRank, classifyAisle, iconAisle } from './aisles'
import { offerValidity, todayDay, validity, type Day, type Validity, type ValidityLabel } from './dates'
import { capitalize, daCollator, normalize } from './normalize'
import { lineTotal, sumLines } from './prices'
import type { IndexedOffer } from './search'

/** Group key for items without a store. The UI shows it as "Any store" / "Alle butikker". */
export const ANY_STORE_KEY = '*'

/** Store value meaning "buy it anywhere", overriding a store in a tagged name (LifeHub convention). */
export const ANY_STORE_VALUE = '*'

/** What the matching needs of a shopping item; a full ShoppingItem fits. */
export type ListItem = Pick<ShoppingItem, 'id' | 'name' | 'checked'> &
  Partial<
    Pick<
      ShoppingItem,
      'store' | 'price' | 'store_offer_id' | 'store_offer_price' | 'store_offer_until' | 'offer_id' | 'offer_valid_until' | 'icon' | 'created_at' | 'quantity' | 'unit' | 'estimated_price' | 'price_source' | 'line_total' | 'price_is_sale' | 'sale_ended'
    >
  >

// Offers in LifeHub add items as "Name (Store - 12.50kr)"; split that back into its parts.
const OFFER_TAG = /^(.*?)\s*\(([^()]*?)\s*-\s*([\d.,]+)\s*kr\)\s*$/i
const OFFER_TAG_TAIL = /\s*\([^)]*-\s*[\d.,]+\s*kr\)\s*$/i

export interface ParsedName {
  title: string
  store: string | null
  price: number | null
  tagged: boolean
}

/** "MAMMEN Hytteost (Lidl - 14.95kr)" → title, store, price; plain names come back capitalised. */
export function parseItemName(raw: string | null | undefined): ParsedName {
  const name = (raw ?? '').trim()
  const m = OFFER_TAG.exec(name)
  if (!m) return { title: capitalize(name), store: null, price: null, tagged: false }
  const p = Number(m[3].replace(',', '.'))
  return {
    title: capitalize(m[1].trim() || name),
    store: m[2].trim() || null,
    price: Number.isFinite(p) && p > 0 ? p : null,
    tagged: true,
  }
}

/** LifeHub's label for one-tap adds from offers (for matching items that came from LifeHub). */
export function offerItemName(offer: Pick<Offer, 'product_name' | 'store_name' | 'price'>): string {
  const price = offer.price
  const label = price != null && price > 0 ? (price === Math.floor(price) ? String(price) : price.toFixed(2)) : ''
  return offer.store_name.trim() && label
    ? `${offer.product_name} (${offer.store_name} - ${label}kr)`
    : offer.product_name
}

/** Product name without a "(Store - price)" tag, lower-cased and single-spaced. */
export function offerListKey(name: string | null | undefined): string {
  return (name ?? '').replace(OFFER_TAG_TAIL, '').replace(/\s+/g, ' ').trim().toLowerCase()
}

/** A list item matched up with what is on offer. */
export interface Entry<T extends ListItem = ListItem> {
  item: T
  /** Display name (tag stripped, capitalised). */
  title: string
  /** Current offer at the item's store, else item price, else the tag's, else the linked offer's. */
  price: number | null
  /** The ended sale price, or the set price a store offer beats (shown struck through), else null. */
  oldSalePrice: number | null
  /** null = any store. */
  store: string | null
  /** store ?? ANY_STORE_KEY */
  storeKey: string
  /** The exact offer the item was added from, when it is still in the catalogue. */
  offer: Offer | null
  /** For plain items without a store: the cheapest current offer matching every word. */
  deal: Offer | null
  aisle: string
  /** The linked offer has ended (or vanished from browse). */
  ended: boolean
  /** The linked offer ends within two days (and hasn't ended). */
  endsSoon: boolean
  /** The linked offer's dates, when known. */
  validity: Validity | null
  validityLabel: ValidityLabel
}

const nameStoreKey = (nameNorm: string, store: string | null | undefined) => `${nameNorm}|${normalize(store)}`

class OfferIndex {
  byId = new Map<string, Offer>()
  byNameStore = new Map<string, Offer>()
  byWord = new Map<string, IndexedOffer[]>()
  private today: Day

  constructor(offers: readonly IndexedOffer[], today: Day) {
    this.today = today
    for (const o of offers) {
      if (o.offer.id) this.byId.set(o.offer.id, o.offer)
      if (!o.nameNorm) continue
      this.byNameStore.set(nameStoreKey(o.nameNorm, o.offer.store_name), o.offer)
      for (const w of new Set(o.nameNorm.split(' '))) {
        if (w.length < 3) continue
        const list = this.byWord.get(w)
        if (list) list.push(o)
        else this.byWord.set(w, [o])
      }
    }
  }

  /** Plain items ("Agurk") get the cheapest current offer whose name contains every word (at most 3 words). */
  findDeal(title: string, store: string | null | undefined): Offer | null {
    const words = normalize(title)
      .split(' ')
      .filter((w) => w.length >= 3)
    if (words.length === 0 || words.length > 3) return null
    let candidates = this.byWord.get(words[0])
    if (!candidates) return null
    for (const w of words.slice(1)) candidates = candidates.filter((c) => c.nameNorm.split(' ').includes(w))
    let best: Offer | null = null
    for (const { offer } of candidates) {
      if (!offerValidity(offer, this.today).live || !((offer.price ?? 0) > 0)) continue
      if (store && offer.store_name !== store) continue
      if (!best || offer.price! < best.price!) best = offer
    }
    return best
  }
}

/**
 * The cheapest current offer for a plain item name, optionally at one `store`: every word of
 * `title` (words of 3+ letters, at most 3 of them) must be in the offer's product name.
 */
export function findDeal(
  title: string,
  offers: readonly IndexedOffer[],
  store?: string | null,
  today: Day = todayDay(),
): Offer | null {
  return new OfferIndex(offers, today).findDeal(title, store)
}

/**
 * Match list items with offers. An item with `offer_id` links to that offer; a legacy tagged name
 * ("Skyr (Lidl - 12kr)") links by name + store. Plain items without a store get the cheapest
 * matching `deal`, at `atStore` when given. An icon fixes the aisle.
 */
export function enrichItems<T extends ListItem>(
  items: readonly T[],
  offers: readonly IndexedOffer[],
  atStore?: string | null,
  today: Day = todayDay(),
): Entry<T>[] {
  const index = new OfferIndex(offers, today)
  return items.map((item) => {
    const parsed = parseItemName(item.name)
    const linked = item.offer_id ? (index.byId.get(item.offer_id) ?? null) : null
    const storeOffer = item.store_offer_price != null
    const atStoreOffer = storeOffer && item.store_offer_id ? index.byId.get(item.store_offer_id) : undefined
    const offer =
      linked ??
      atStoreOffer ??
      (parsed.tagged && parsed.store
        ? (index.byNameStore.get(nameStoreKey(normalize(parsed.title), parsed.store)) ?? null)
        : null)
    const store =
      item.store === ANY_STORE_VALUE
        ? null
        : (item.store?.trim() ? item.store : null) ||
          parsed.store ||
          (offer?.store_name.trim() ? offer.store_name : null)
    const saleEnded = item.sale_ended === true
    const deal = !offer && !store && offers.length > 0 ? index.findDeal(parsed.title, atStore) : null
    const aisle = iconAisle(item.icon) ?? classifyAisle(parsed.title, offer?.ai_aisle)
    const v = offer
      ? offerValidity(offer, today)
      : storeOffer && item.store_offer_until
        ? validity(null, item.store_offer_until, today)
        : item.offer_id && item.offer_valid_until
          ? validity(null, item.offer_valid_until, today)
          : null
    // Browse only lists current and upcoming offers: a linked offer that is gone has ended.
    const vanished = !storeOffer && v == null && !!item.offer_id && linked == null && offers.length > 0
    return {
      item,
      title: parsed.title,
      price: storeOffer ? item.store_offer_price! : saleEnded ? null : (item.price ?? parsed.price ?? offer?.price ?? null),
      oldSalePrice:
        storeOffer && !saleEnded
          ? item.price != null && item.price !== item.store_offer_price
            ? item.price
            : null
          : saleEnded
            ? (item.price ?? null)
            : null,
      store,
      storeKey: store ?? ANY_STORE_KEY,
      offer,
      deal,
      aisle,
      ended: vanished || v?.ended === true,
      endsSoon: v != null && v.endsSoon && v.live,
      validity: v,
      validityLabel: v?.label ?? { kind: 'none' },
    }
  })
}

/** The item follows an offer: linked by id, by LifeHub's tag, by a sale price, or by name at its store. */
export function isLinked(entry: Entry): boolean {
  return !!entry.offer || !!entry.item.offer_id || !!entry.item.price_is_sale || parseItemName(entry.item.name).tagged
}

/**
 * PATCH body that makes a linked item a plain one: no offer, and not the offer's store or price.
 * A store the user chose that isn't the offer's stays, and so does their own price on an item
 * that only follows its store's offer.
 */
export function unlinkPatch(entry: Entry): { offer_id: null; name?: string; store?: null; price?: null } {
  const { item, offer, title } = entry
  const { tagged } = parseItemName(item.name)
  const own = item.store?.trim()
  const keepStore = !!own && !!offer && normalize(own) !== normalize(offer.store_name)
  return {
    offer_id: null,
    ...(tagged ? { name: title } : {}),
    ...(keepStore ? {} : { store: null }),
    ...(item.offer_id || item.price_is_sale || tagged ? { price: null } : {}),
  }
}

/**
 * Ids (Offer.id) of offers already on the open list: linked by offer id, by a legacy tagged name,
 * or by the same product name and store (the server's "exists" rule for POST /shopping/from-offer).
 */
export function offersOnList(items: readonly ListItem[], offers: readonly IndexedOffer[]): Set<string> {
  const open = items.filter((i) => !i.checked)
  if (open.length === 0) return new Set()
  const linked = new Set(open.flatMap((i) => (i.offer_id ? [i.offer_id] : [])))
  const keys = new Set(
    open.map((item) => {
      const parsed = parseItemName(item.name)
      const store = item.store?.trim() && item.store !== ANY_STORE_VALUE ? item.store : parsed.store
      return nameStoreKey(normalize(parsed.title), store)
    }),
  )
  return new Set(
    offers
      .filter((o) => linked.has(o.offer.id) || keys.has(nameStoreKey(o.nameNorm, o.offer.store_name)))
      .map((o) => o.offer.id),
  )
}

export type GroupBy = 'store' | 'aisle' | 'none'
export const GROUP_BYS: readonly GroupBy[] = ['store', 'aisle', 'none']

/** aisle = walking order (then A–Z). */
export type SortBy = 'aisle' | 'newest' | 'az' | 'price'
export const SORT_BYS: readonly SortBy[] = ['aisle', 'newest', 'az', 'price']

/** `key` is a store name, ANY_STORE_KEY, an aisle id, or "all" for groupBy "none". */
export interface Group<T extends ListItem = ListItem> {
  key: string
  /** Open entries first, then ticked ones, each sorted. */
  entries: Entry<T>[]
  open: number
  total: number
  done: number
  /** 0..1, ticked share of the group. */
  progress: number
  /** Sum of the open entries' line totals (price or estimate x quantity). */
  sum: number
  /** the sum includes estimated prices */
  sumEstimated: boolean
  isAnyStore: boolean
}

/** Line total of one entry (null = no price at all). */
export function entryLine<T extends ListItem>(e: Entry<T>) {
  return lineTotal({ quantity: 1, unit: null, ...e.item }, e.price)
}

/** Sum of the entries' line totals, flagged when it contains estimates. */
export function entriesTotal<T extends ListItem>(entries: readonly Entry<T>[]) {
  return sumLines(entries.map(entryLine))
}

function sorter(sort: SortBy): (a: Entry, b: Entry) => number {
  switch (sort) {
    case 'aisle':
      return (a, b) => aisleRank(a.aisle) - aisleRank(b.aisle) || daCollator.compare(a.title, b.title)
    case 'newest':
      return (a, b) => {
        const x = a.item.created_at ?? ''
        const y = b.item.created_at ?? ''
        return x < y ? 1 : x > y ? -1 : 0
      }
    case 'az':
      return (a, b) => daCollator.compare(a.title, b.title)
    case 'price':
      return (a, b) => (b.price ?? -1) - (a.price ?? -1)
  }
}

/**
 * Group and sort list entries; ticked entries go last in each group. Aisle groups follow the
 * walking order; store groups put "any store" first, then the most open items, then by name.
 */
export function groupEntries<T extends ListItem>(
  entries: readonly Entry<T>[],
  groupBy: GroupBy,
  sort: SortBy,
): Group<T>[] {
  const cmp = sorter(sort)
  const groups = new Map<string, Entry<T>[]>()
  for (const e of entries) {
    const key = groupBy === 'store' ? e.storeKey : groupBy === 'aisle' ? e.aisle : 'all'
    const list = groups.get(key)
    if (list) list.push(e)
    else groups.set(key, [e])
  }
  const out: Group<T>[] = [...groups.entries()].map(([key, list]) => {
    const open = list.filter((e) => !e.item.checked).sort(cmp)
    const done = list.filter((e) => e.item.checked).sort(cmp)
    const total = entriesTotal(open)
    return {
      key,
      entries: [...open, ...done],
      open: open.length,
      total: list.length,
      done: done.length,
      progress: list.length === 0 ? 0 : done.length / list.length,
      sum: total.value,
      sumEstimated: total.estimated,
      isAnyStore: groupBy === 'store' && key === ANY_STORE_KEY,
    }
  })
  if (groupBy === 'aisle') return out.sort((a, b) => aisleRank(a.key) - aisleRank(b.key))
  return out.sort(
    (a, b) =>
      Number(b.key === ANY_STORE_KEY) - Number(a.key === ANY_STORE_KEY) ||
      b.open - a.open ||
      (a.key < b.key ? -1 : a.key > b.key ? 1 : 0),
  )
}

/** Overall list progress. */
export function listProgress(entries: readonly Entry[]): {
  done: number
  total: number
} {
  return {
    done: entries.filter((e) => e.item.checked).length,
    total: entries.length,
  }
}
