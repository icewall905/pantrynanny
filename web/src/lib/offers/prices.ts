// Shopping-list prices and totals: real price (item, tag, linked offer) first, else the server's estimate.

import type { ShoppingItem } from '../../api/types'

type PriceFields = Pick<ShoppingItem, 'quantity' | 'unit'> &
  Partial<Pick<ShoppingItem, 'price' | 'store_offer_price' | 'estimated_price' | 'price_source' | 'line_total' | 'price_is_sale' | 'sale_ended'>>

/** Pieces, packages and unit-less items are priced per piece; weights and volumes as a whole. */
export function pricedPerPiece(item: Pick<ShoppingItem, 'unit'>): boolean {
  return item.unit == null || item.unit === 'pcs' || item.unit === 'pkg'
}

/** What a price is multiplied by to get the line's cost. */
export function qtyFactor(item: Pick<ShoppingItem, 'quantity' | 'unit'>): number {
  return pricedPerPiece(item) ? item.quantity : 1
}

/** The item's own (set) price; an ended sale price counts as no price. */
export function ownPrice(item: Pick<PriceFields, 'price' | 'sale_ended'>): number | null {
  return item.sale_ended ? null : (item.price ?? null)
}

/** What the item costs per unit: a current offer at its store, else its own price. */
export function realPrice(item: Pick<PriceFields, 'price' | 'sale_ended' | 'store_offer_price'>): number | null {
  return item.store_offer_price ?? ownPrice(item)
}

export interface LineTotal {
  value: number
  /** built on an estimate, not a real price */
  estimated: boolean
}

/**
 * What one list line costs. `shownPrice` is the price the row shows (item price, tag, or linked
 * offer). Prefers the server's `line_total`; without it (offline, just changed) the shown price or
 * the estimate counts per piece.
 */
export function lineTotal(item: PriceFields, shownPrice: number | null): LineTotal | null {
  const own = realPrice(item)
  const real = own != null || shownPrice != null
  if (item.line_total != null && (own != null || !real)) return { value: item.line_total, estimated: own == null }
  if (shownPrice != null) return { value: shownPrice * qtyFactor(item), estimated: false }
  if (item.estimated_price != null) return { value: item.estimated_price * qtyFactor(item), estimated: true }
  return null
}

/** Sum of line totals; `estimated` when any counted line is an estimate. */
export function sumLines(lines: readonly (LineTotal | null)[]): LineTotal {
  let value = 0
  let estimated = false
  for (const l of lines) {
    if (!l) continue
    value += l.value
    if (l.estimated) estimated = true
  }
  return { value, estimated }
}

/** The estimate to show on a row: only while there is no real price. */
export function estimateOf(item: PriceFields, shownPrice: number | null): { price: number; verified: boolean } | null {
  if (shownPrice != null || realPrice(item) != null || item.estimated_price == null) return null
  return { price: item.estimated_price, verified: item.price_source === 'verified' }
}

/** "12,5" / "12.50 kr" -> 12.5; "" -> null (no price); anything else -> undefined (invalid). */
export function parsePrice(raw: string): number | null | undefined {
  const s = raw.replace(/kr\.?/i, '').trim().replace(',', '.')
  if (s === '') return null
  if (!/^\d+(\.\d{1,2})?$/.test(s)) return undefined
  const n = Number(s)
  return n >= 0 && n < 100000 ? n : undefined
}
