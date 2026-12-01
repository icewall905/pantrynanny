// Inventory page view logic: grouping by storage / category, hidden categories, "take out" input.

import type { Category, InventoryItem, Location } from '../api/types'

export type InventorySort = 'name' | 'quantity' | 'expiry' | 'updated' | 'storage' | 'category'
export const INVENTORY_SORTS: readonly InventorySort[] = ['name', 'quantity', 'expiry', 'updated', 'storage', 'category']

export interface InventoryGroup {
  /** unique within a list */
  key: string
  kind: 'location' | 'category' | 'spices' | 'none'
  /** the location / category of the group (null for none and spices) */
  id: string | null
  items: InventoryItem[]
}

const NONE = ''
const SPICES = '__spices__'
const order = (o: number | undefined) => o ?? Number.MAX_SAFE_INTEGER

/** Primary location of an item: the server's `location_id`, else the first batch holding stock. */
export function primaryLocation(it: InventoryItem): string | null {
  return it.location_id ?? it.batches.find((b) => b.quantity > 0)?.location_id ?? null
}

/**
 * Sections for the grouped view. Storage sort: one group per primary location (by sort_order),
 * the no-location group, then the spices group (`group_last`). Category sort: by category order,
 * uncategorised last. Other sorts: by location holding stock (an item can be in several).
 */
export function groupInventory(
  items: readonly InventoryItem[],
  sort: InventorySort,
  locations: readonly Pick<Location, 'id' | 'sort_order'>[],
  categories: readonly Pick<Category, 'id' | 'sort_order'>[],
): InventoryGroup[] {
  const out = new Map<string, InventoryGroup>()
  const put = (key: string, kind: InventoryGroup['kind'], id: string | null, it: InventoryItem) => {
    const g = out.get(key) ?? { key, kind, id, items: [] }
    g.items.push(it)
    out.set(key, g)
  }
  const locOrder = new Map(locations.map((l) => [l.id, l.sort_order]))
  const catOrder = new Map(categories.map((c) => [c.id, c.sort_order]))

  if (sort === 'category') {
    for (const it of items) {
      const cid = it.product.category_id
      if (cid && catOrder.has(cid)) put(cid, 'category', cid, it)
      else put(NONE, 'none', null, it)
    }
    return [...out.values()].sort((a, b) => order(a.id ? catOrder.get(a.id) : undefined) - order(b.id ? catOrder.get(b.id) : undefined))
  }

  if (sort === 'storage') {
    for (const it of items) {
      if (it.group_last) {
        put(SPICES, 'spices', null, it)
        continue
      }
      const lid = primaryLocation(it)
      if (lid && locOrder.has(lid)) put(lid, 'location', lid, it)
      else put(NONE, 'none', null, it)
    }
    const rank = (g: InventoryGroup) => (g.kind === 'spices' ? 2 : g.kind === 'none' ? 1 : 0)
    return [...out.values()].sort((a, b) => rank(a) - rank(b) || order(a.id ? locOrder.get(a.id) : undefined) - order(b.id ? locOrder.get(b.id) : undefined))
  }

  for (const it of items) {
    const lids = [...new Set(it.batches.filter((b) => b.quantity > 0).map((b) => b.location_id))].filter((l) => locOrder.has(l))
    if (lids.length === 0) put(NONE, 'none', null, it)
    for (const lid of lids) put(lid, 'location', lid, it)
  }
  return [...out.values()].sort((a, b) => order(a.id ? locOrder.get(a.id) : undefined) - order(b.id ? locOrder.get(b.id) : undefined))
}

/** Drop items in hidden categories. While searching nothing is hidden, so a search finds everything. */
export function filterHiddenCategories(
  items: readonly InventoryItem[],
  hidden: ReadonlySet<string>,
  searching: boolean,
): { items: InventoryItem[]; hiddenCount: number } {
  if (searching || hidden.size === 0) return { items: [...items], hiddenCount: 0 }
  const shown = items.filter((i) => !(i.product.category_id && hidden.has(i.product.category_id)))
  return { items: shown, hiddenCount: items.length - shown.length }
}

export const HIDDEN_CATEGORIES_KEY = 'pn.inventory.hiddenCategories'

export function parseHiddenCategories(raw: string | null | undefined): Set<string> {
  try {
    const v: unknown = raw ? JSON.parse(raw) : []
    return new Set(Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [])
  } catch {
    return new Set()
  }
}

export function toggleInSet<T>(set: ReadonlySet<T>, value: T): Set<T> {
  const next = new Set(set)
  if (!next.delete(value)) next.add(value)
  return next
}

/**
 * Amount typed into "Tag ud": positive, at most the stock unless negative stock is allowed.
 * Returns null when it is not acceptable.
 */
export function parseTakeOut(raw: string, stock: number, allowNegative: boolean): number | null {
  const n = Number(raw.trim().replace(',', '.'))
  if (!Number.isFinite(n) || n <= 0) return null
  const q = Math.round(n * 1000) / 1000
  return !allowNegative && q > stock ? null : q
}
