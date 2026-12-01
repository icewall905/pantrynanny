import type { Offer } from '../../api/offers'
import { formatKr } from './normalize'

export interface UnitPrice {
  value: number
  unit: 'kg' | 'l' | 'stk'
}

/** The most useful comparable price: per kg, per litre, then per item for multipacks. */
export function bestUnitPrice(
  offer: Pick<Offer, 'price' | 'price_per_kg' | 'price_per_l' | 'price_per_item'>,
): UnitPrice | null {
  if (offer.price_per_kg != null) return { value: offer.price_per_kg, unit: 'kg' }
  if (offer.price_per_l != null) return { value: offer.price_per_l, unit: 'l' }
  const each = offer.price_per_item
  const price = offer.price
  if (each != null && price != null && each < price - 0.005) return { value: each, unit: 'stk' }
  return null
}

/** "96 kr/kg", "12,50 kr/stk" (Danish "stk" is kept in English too, as on the price tags). */
export function unitPriceText(u: UnitPrice): string {
  return `${formatKr(u.value)} kr/${u.unit}`
}
