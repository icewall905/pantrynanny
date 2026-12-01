import { describe, expect, it } from 'vitest'
import type { InventoryItem } from '../api/types'
import { filterHiddenCategories, groupInventory, parseHiddenCategories, parseTakeOut, primaryLocation, toggleInSet } from './inventoryView'

const locs = [
  { id: 'fridge', sort_order: 1 },
  { id: 'pantry', sort_order: 0 },
]
const cats = [
  { id: 'dairy', sort_order: 1 },
  { id: 'dry', sort_order: 0 },
]

function item(name: string, over: { loc?: string | null; cat?: string | null; last?: boolean; batchLoc?: string } = {}): InventoryItem {
  return {
    product: { id: name, name, category_id: over.cat ?? null } as InventoryItem['product'],
    total_quantity: 1,
    batches: over.batchLoc ? [{ location_id: over.batchLoc, quantity: 1 } as InventoryItem['batches'][number]] : [],
    next_expiry: null,
    low_stock: false,
    location_id: over.loc ?? null,
    group_last: over.last,
  }
}
const names = (g: { items: InventoryItem[] }) => g.items.map((i) => i.product.name)

describe('groupInventory', () => {
  const items = [
    item('milk', { loc: 'fridge', cat: 'dairy' }),
    item('rice', { loc: 'pantry', cat: 'dry' }),
    item('pepper', { loc: 'pantry', cat: 'dry', last: true }),
    item('mystery'),
    item('butter', { loc: 'fridge', cat: 'dairy' }),
  ]

  it('storage: locations by sort_order, then none, spices last', () => {
    const g = groupInventory(items, 'storage', locs, cats)
    expect(g.map((x) => x.kind)).toEqual(['location', 'location', 'none', 'spices'])
    expect(g.map((x) => x.id)).toEqual(['pantry', 'fridge', null, null])
    expect(names(g[0])).toEqual(['rice'])
    expect(names(g[1])).toEqual(['milk', 'butter'])
    expect(names(g[3])).toEqual(['pepper'])
  })

  it('storage: falls back to the first batch with stock', () => {
    const it = item('x', { batchLoc: 'fridge' })
    expect(primaryLocation(it)).toBe('fridge')
    expect(groupInventory([it], 'storage', locs, cats)[0].id).toBe('fridge')
  })

  it('category: by category order, uncategorised last', () => {
    const g = groupInventory(items, 'category', locs, cats)
    expect(g.map((x) => x.id)).toEqual(['dry', 'dairy', null])
    expect(names(g[0])).toEqual(['rice', 'pepper'])
  })

  it('other sorts: by every location holding stock', () => {
    const multi = { ...item('both'), batches: [{ location_id: 'fridge', quantity: 1 }, { location_id: 'pantry', quantity: 2 }, { location_id: 'pantry', quantity: 0 }] } as InventoryItem
    const g = groupInventory([multi, item('none')], 'name', locs, cats)
    expect(g.map((x) => x.id)).toEqual(['pantry', 'fridge', null])
    expect(names(g[2])).toEqual(['none'])
  })
})

describe('filterHiddenCategories', () => {
  const items = [item('a', { cat: 'dairy' }), item('b', { cat: 'dry' }), item('c')]
  it('hides items of hidden categories, never uncategorised ones', () => {
    const r = filterHiddenCategories(items, new Set(['dairy']), false)
    expect(r.items.map((i) => i.product.name)).toEqual(['b', 'c'])
    expect(r.hiddenCount).toBe(1)
  })
  it('shows everything while searching', () => {
    const r = filterHiddenCategories(items, new Set(['dairy', 'dry']), true)
    expect(r.items).toHaveLength(3)
    expect(r.hiddenCount).toBe(0)
  })
})

describe('hidden category storage', () => {
  it('parses defensively', () => {
    expect([...parseHiddenCategories('["a","b",3]')]).toEqual(['a', 'b'])
    expect(parseHiddenCategories('nope').size).toBe(0)
    expect(parseHiddenCategories('{"a":1}').size).toBe(0)
    expect(parseHiddenCategories(null).size).toBe(0)
  })
  it('toggles without mutating', () => {
    const s = new Set(['a'])
    expect([...toggleInSet(s, 'b')]).toEqual(['a', 'b'])
    expect([...toggleInSet(s, 'a')]).toEqual([])
    expect([...s]).toEqual(['a'])
  })
})

describe('parseTakeOut', () => {
  it('accepts up to the stock', () => {
    expect(parseTakeOut('2,5', 3, false)).toBe(2.5)
    expect(parseTakeOut('4', 3, false)).toBeNull()
    expect(parseTakeOut('4', 3, true)).toBe(4)
    expect(parseTakeOut('0', 3, true)).toBeNull()
    expect(parseTakeOut('abc', 3, true)).toBeNull()
  })
})
