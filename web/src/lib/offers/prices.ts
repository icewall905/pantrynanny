// Shopping-list prices and totals: real price (item, tag, linked offer) first, else the server's estimate.

import type { ShoppingItem } from '../../api/types'

type PriceFields = Pick<ShoppingItem, 'quantity' | 'unit'> &
  Partial<Pick<ShoppingItem, 'price' | 'estimated_price' | 'price_source' | 'line_total'>>

/** Weights and volumes are priced as a whole; pieces, packages and unit-less items per piece. */
export function qtyFactor(item: Pick<ShoppingItem, 'quantity' | 'unit'>): number {
  return item.unit == null || item.unit === 'pcs' || item.unit === 'pkg' ? item.quantity : 1
}

export interface LineTotal {
  value: number
  /** built on an estimate, not a real price */
  estimated: boolean
}

/**
 * What one list line costs. `shownPrice` is the price the row shows (item price, tag, or linked
 * offer). Prefers the server's `line_total`; offline-cached items without it fall back to the
 * shown price as is (as before), or the estimate x quantity.
 */
export function lineTotal(item: PriceFields, shownPrice: number | null): LineTotal | null {
  const real = item.price != null || shownPrice != null
  if (item.line_total != null && (item.price != null || !real)) return { value: item.line_total, estimated: item.price == null }
  if (shownPrice != null) return { value: shownPrice, estimated: false }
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
  if (shownPrice != null || item.price != null || item.estimated_price == null) return null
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
