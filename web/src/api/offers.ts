// Store offers, favourites / hidden products, LifeHub deal monitors and the offer → shopping-list
// bridge (docs/api-contract.md §9, docs/offers.md). Wire types mirror the backend JSON exactly;
// matching / grouping logic lives in src/lib/offers.

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, del, get, patch, post, put, qs } from './client'
import { keys } from './queries'
import type { ShoppingItem, UUID } from './types'
import { indexOffers, type IndexedOffer } from '../lib/offers/search'
import { actionMatches } from '../lib/offers/actions'

// ---- wire types ---------------------------------------------------------------------------

/** One offer from GET /offers/browse (snake_case, LifeHub's field names). */
export interface Offer {
  /** PantryNanny uuid: what `offer_id` on a shopping item and POST /shopping/from-offer refer to. */
  id: UUID
  /** The source's (LifeHub's) own id. */
  offer_id: string | null
  store_name: string
  product_name: string
  description: string | null
  price: number | null
  quantity: string | null
  /** timestamptz, e.g. "2026-12-04T23:00:00+00:00" (= Dec 5 in Copenhagen); read with dayOf(). */
  validity_start: string | null
  validity_end: string | null
  created_at: string | null
  /** Already proxied through this origin (/api/offers/image?url=…). */
  image_url: string | null
  logo_url: string | null
  price_per_kg: number | null
  price_per_l: number | null
  price_per_can: number | null
  price_per_item: number | null
  /** Aisle id chosen by the source's AI, when known (see AISLES). */
  ai_aisle: string | null
}

export interface BrowseResponse {
  offers: Offer[]
  /** store name → ISO time of its last import */
  freshness: Record<string, string | null>
  fetchedAt: string | null
}

export type OfferActionKind = 'favorite' | 'blacklist'

/** Household favourite / hidden product (GET /offers/actions). */
export interface ProductAction {
  id: UUID
  product_name: string
  store_name: string | null
  action: OfferActionKind
  created_at: string
}

/**
 * A monitor hit from GET /offers/deals (LifeHub passthrough). Ids are LifeHub numbers; numerics may
 * arrive as strings ("30.00") — read them with toNumber(). `offer_id` is LifeHub's source id, not a
 * PantryNanny uuid.
 */
export interface Deal {
  id: number | string
  monitor_id: number | string
  offer_id: string | null
  store_name: string
  product_name: string
  raw_price_dkk: number | string | null
  alert_price_dkk: number | string | null
  unit: string | null
  quantity: string | null
  validity_start: string | null
  validity_end: string | null
  first_seen_at: string | null
  ai_reason: string | null
  image_url: string | null
  logo_url: string | null
  monitor_name?: string | null
}

/** GET /offers/monitors (LifeHub passthrough, camelCase there). */
export interface Monitor {
  id: number | string
  name: string
  enabled: boolean
  targetUnit?: string | null
  maxPriceDkk?: number | string | null
  canonicalTerms?: string[]
  negativeTerms?: string[]
}

export interface FromOfferResult {
  status: 'added' | 'exists'
  item: ShoppingItem
}

export interface RefreshResult {
  count: number
  fetchedAt: string
}

/** Server error code when no offers source (LifeHub) is configured: show a setup hint, not an error. */
export const OFFERS_UNCONFIGURED = 'offers_unconfigured'
/** Server error code when LifeHub could not be reached (502). */
export const OFFERS_UNREACHABLE = 'offers_unreachable'

/** Only the server's own `offers_unconfigured` code counts; a bare 503 (proxy, restart) is an outage. */
export function isOffersUnconfigured(e: unknown): boolean {
  return e instanceof ApiError && e.status === 503 && e.code === OFFERS_UNCONFIGURED
}

/** Numbers that may arrive as strings ("30.00", "12,50"); null for anything else. */
export function toNumber(v: unknown): number | null {
  if (typeof v === 'number') return Number.isFinite(v) ? v : null
  if (typeof v === 'string' && v.trim()) {
    const n = Number(v.trim().replace(',', '.'))
    return Number.isFinite(n) ? n : null
  }
  return null
}

/** A deal as an Offer, so the offer helpers (validity, unit price, cards) work on it. */
export function dealAsOffer(d: Deal): Offer {
  return {
    id: String(d.id),
    offer_id: d.offer_id,
    store_name: d.store_name ?? '',
    product_name: d.product_name ?? '',
    description: null,
    price: toNumber(d.raw_price_dkk),
    quantity: d.quantity,
    validity_start: d.validity_start,
    validity_end: d.validity_end,
    created_at: d.first_seen_at,
    image_url: d.image_url,
    logo_url: d.logo_url,
    price_per_kg: null,
    price_per_l: null,
    price_per_can: null,
    price_per_item: null,
    ai_aisle: null,
  }
}

// ---- query keys ---------------------------------------------------------------------------

export const offerKeys = {
  all: ['offers'] as const,
  browse: ['offers', 'browse'] as const,
  actions: ['offers', 'actions'] as const,
  deals: (days: number) => ['offers', 'deals', days] as const,
  monitors: ['offers', 'monitors'] as const,
}

// ---- plain fetchers -----------------------------------------------------------------------

export const fetchBrowse = () => get<BrowseResponse>('/offers/browse')
export const fetchOfferActions = () => get<ProductAction[]>('/offers/actions')
export const fetchDeals = (days = 30) => get<Deal[]>(`/offers/deals${qs({ days })}`)
export const fetchMonitors = () => get<Monitor[]>('/offers/monitors')
export const putMonitor = (id: Monitor['id'], enabled: boolean) =>
  put<Monitor>(`/offers/monitors/${encodeURIComponent(String(id))}`, {
    enabled,
  })
export const postOfferAction = (product_name: string, store_name: string, action: OfferActionKind) =>
  post<ProductAction>('/offers/actions', { product_name, store_name, action })
export const deleteOfferAction = (id: UUID) => del<void>(`/offers/actions/${id}`)
export const addOfferToList = (offerId: UUID) => post<FromOfferResult>('/shopping/from-offer', { offer_id: offerId })
export const removeOfferFromList = (offerId: UUID) => post<void>('/shopping/remove-offer', { offer_id: offerId })
/** Link a shopping item to an offer (store/price filled from it), or unlink with null. Optimistic concurrency. */
export const linkShoppingItemToOffer = (item: Pick<ShoppingItem, 'id' | 'version'>, offerId: UUID | null) =>
  patch<ShoppingItem>(`/shopping/${item.id}`, { offer_id: offerId }, { headers: { 'If-Match': String(item.version) } })
export const refreshOffers = () => post<RefreshResult>('/offers/refresh')

// ---- hooks --------------------------------------------------------------------------------

export interface OffersData extends BrowseResponse {
  /** Offers with search text, aisle and anti-inflammatory group precomputed. */
  indexed: IndexedOffer[]
  /**
   * No offers source on the server: browse is empty, nothing was ever fetched and the monitors
   * endpoint answers 503 `offers_unconfigured`. Show a setup hint instead of "no offers".
   */
  unconfigured: boolean
}

async function loadOffers(): Promise<OffersData> {
  const body = await fetchBrowse()
  let unconfigured = false
  if (body.offers.length === 0 && !body.fetchedAt) {
    try {
      await fetchMonitors()
    } catch (e) {
      unconfigured = isOffersUnconfigured(e)
    }
  }
  return {
    ...body,
    freshness: body.freshness ?? {},
    indexed: indexOffers(body.offers),
    unconfigured,
  }
}

/** GET /offers/browse, indexed for search; cached 10 minutes. */
export const useOffers = () =>
  useQuery({
    queryKey: offerKeys.browse,
    queryFn: loadOffers,
    staleTime: 10 * 60_000,
  })

/** Household favourites and hidden products. */
export const useOfferActions = () =>
  useQuery({
    queryKey: offerKeys.actions,
    queryFn: fetchOfferActions,
    staleTime: 60_000,
  })

export interface SetOfferActionVars {
  productName: string
  /** Required to turn a mark on (the server keys actions on product + store). */
  storeName: string | null
  action: OfferActionKind
  /** true = mark, false = remove every matching entry. */
  on: boolean
}

const TEMP_PREFIX = 'temp-'

/**
 * Turn a favourite / hidden mark on or off, optimistically (rolled back on failure). Turning one on
 * without a store name rejects with an Error('store_required'). Off removes every matching entry;
 * a 404 on delete counts as done.
 */
export function useSetOfferAction() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: async ({ productName, storeName, action, on }: SetOfferActionVars) => {
      if (on) {
        if (!storeName?.trim()) throw new Error('store_required')
        return [await postOfferAction(productName, storeName, action)]
      }
      // The cache was already cleared optimistically: delete what the server has.
      const server = await fetchOfferActions()
      await Promise.all(
        server
          .filter((a) => actionMatches(a, productName, storeName, action))
          .map((a) =>
            deleteOfferAction(a.id).catch((e: unknown) => {
              if (!(e instanceof ApiError && e.status === 404)) throw e
            }),
          ),
      )
      return []
    },
    onMutate: async ({ productName, storeName, action, on }) => {
      await qc.cancelQueries({ queryKey: offerKeys.actions })
      const prev = qc.getQueryData<ProductAction[]>(offerKeys.actions) ?? []
      const without = prev.filter((a) => !actionMatches(a, productName, storeName, action))
      const next: ProductAction[] = on
        ? storeName?.trim() && without.length === prev.length
          ? [
              ...prev,
              {
                id: `${TEMP_PREFIX}${Date.now()}`,
                product_name: productName,
                store_name: storeName,
                action,
                created_at: new Date().toISOString(),
              },
            ]
          : prev
        : without
      qc.setQueryData<ProductAction[]>(offerKeys.actions, next)
      return { prev }
    },
    onError: (_e, _v, ctx) => {
      if (ctx) qc.setQueryData(offerKeys.actions, ctx.prev)
    },
    onSettled: () => qc.invalidateQueries({ queryKey: offerKeys.actions }),
  })
}

/** Monitor hits; `unconfigured` instead of an error when no offers source is set up. */
export const useDeals = (days = 30) =>
  useQuery({
    queryKey: offerKeys.deals(days),
    queryFn: async (): Promise<{ deals: Deal[]; unconfigured: boolean }> => {
      try {
        return { deals: await fetchDeals(days), unconfigured: false }
      } catch (e) {
        if (isOffersUnconfigured(e)) return { deals: [], unconfigured: true }
        throw e
      }
    },
    staleTime: 5 * 60_000,
  })

/** LifeHub price monitors; `unconfigured` instead of an error when no offers source is set up. */
export const useMonitors = () =>
  useQuery({
    queryKey: offerKeys.monitors,
    queryFn: async (): Promise<{
      monitors: Monitor[]
      unconfigured: boolean
    }> => {
      try {
        return { monitors: await fetchMonitors(), unconfigured: false }
      } catch (e) {
        if (isOffersUnconfigured(e)) return { monitors: [], unconfigured: true }
        throw e
      }
    },
    staleTime: 5 * 60_000,
  })

/** Enable / disable a monitor (optimistic). */
export function useSetMonitor() {
  const qc = useQueryClient()
  type Data = { monitors: Monitor[]; unconfigured: boolean }
  return useMutation({
    mutationFn: ({ id, enabled }: { id: Monitor['id']; enabled: boolean }) => putMonitor(id, enabled),
    onMutate: async ({ id, enabled }) => {
      await qc.cancelQueries({ queryKey: offerKeys.monitors })
      const prev = qc.getQueryData<Data>(offerKeys.monitors)
      if (prev)
        qc.setQueryData<Data>(offerKeys.monitors, {
          ...prev,
          monitors: prev.monitors.map((m) => (String(m.id) === String(id) ? { ...m, enabled } : m)),
        })
      return { prev }
    },
    onError: (_e, _v, ctx) => {
      if (ctx?.prev) qc.setQueryData(offerKeys.monitors, ctx.prev)
    },
    onSettled: () =>
      Promise.all([
        qc.invalidateQueries({ queryKey: offerKeys.monitors }),
        qc.invalidateQueries({ queryKey: ['offers', 'deals'] }),
      ]),
  })
}

function useInvalidateShopping() {
  const qc = useQueryClient()
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: keys.shopping }),
      qc.invalidateQueries({ queryKey: keys.dashboard }),
      qc.invalidateQueries({ queryKey: keys.suggestions }),
    ])
}

/** POST /shopping/from-offer → {status: 'added' | 'exists', item}. Variables: the offer's uuid (Offer.id). */
export function useAddOfferToList() {
  const invalidate = useInvalidateShopping()
  return useMutation({
    mutationFn: (offerId: UUID) => addOfferToList(offerId),
    onSettled: invalidate,
  })
}

/** Removes open shopping items linked to the offer (Offer.id). */
export function useRemoveOfferFromList() {
  const invalidate = useInvalidateShopping()
  return useMutation({
    mutationFn: (offerId: UUID) => removeOfferFromList(offerId),
    onSettled: invalidate,
  })
}

/** PATCH /shopping/{id} {offer_id} with If-Match: link (uuid) or unlink (null). 409 on a stale version. */
export function useLinkShoppingItemToOffer() {
  const invalidate = useInvalidateShopping()
  return useMutation({
    mutationFn: ({ item, offerId }: { item: Pick<ShoppingItem, 'id' | 'version'>; offerId: UUID | null }) =>
      linkShoppingItemToOffer(item, offerId),
    onSettled: invalidate,
  })
}

/** Admin: fetch offers from the source now. */
export function useRefreshOffers() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: refreshOffers,
    onSuccess: () => qc.invalidateQueries({ queryKey: offerKeys.all }),
  })
}
