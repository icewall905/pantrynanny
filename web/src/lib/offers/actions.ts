// Favourite / hidden product rules (same as LifeHub and the Android app).

import type { Offer, OfferActionKind, ProductAction } from '../../api/offers'
import { normalize } from './normalize'

/**
 * Does action `a` mark this product? Favourites match name + store exactly; a hide matches by
 * normalised name and store.
 */
export function actionMatches(
  a: Pick<ProductAction, 'product_name' | 'store_name' | 'action'>,
  productName: string,
  storeName: string | null | undefined,
  action: OfferActionKind,
): boolean {
  if (a.action !== action) return false
  if (action === 'favorite') return a.product_name === productName && (a.store_name ?? '') === (storeName ?? '')
  return normalize(a.product_name) === normalize(productName) && normalize(a.store_name) === normalize(storeName)
}

/** Favourite key: exact product name + store. */
export function favouriteKey(productName: string, storeName: string | null | undefined): string {
  return `${productName}|${storeName ?? ''}`
}

/** Hidden key: normalised name + normalised store, "*" for a hide that applies at every store. */
export function hiddenKey(productName: string, storeName: string | null | undefined): string {
  return `${normalize(productName)}|${storeName?.trim() ? normalize(storeName) : '*'}`
}

export function favouriteKeys(actions: readonly ProductAction[]): Set<string> {
  return new Set(actions.filter((a) => a.action === 'favorite').map((a) => favouriteKey(a.product_name, a.store_name)))
}

export function hiddenKeys(actions: readonly ProductAction[]): Set<string> {
  return new Set(actions.filter((a) => a.action === 'blacklist').map((a) => hiddenKey(a.product_name, a.store_name)))
}

export function isHidden(offer: Pick<Offer, 'product_name' | 'store_name'>, hidden: ReadonlySet<string>): boolean {
  return (
    hidden.size > 0 &&
    (hidden.has(hiddenKey(offer.product_name, offer.store_name)) || hidden.has(hiddenKey(offer.product_name, null)))
  )
}

export function isFavourite(
  offer: Pick<Offer, 'product_name' | 'store_name'>,
  favourites: ReadonlySet<string>,
): boolean {
  return favourites.has(favouriteKey(offer.product_name, offer.store_name))
}

/** Stable key for lists and React keys: "store|source id" (falls back to the uuid). */
export function offerKey(offer: Pick<Offer, 'store_name' | 'offer_id' | 'id'>): string {
  return `${offer.store_name}|${offer.offer_id ?? offer.id}`
}
