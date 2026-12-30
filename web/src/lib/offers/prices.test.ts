import { describe, expect, it } from 'vitest'
import { enrichItems, groupEntries, entriesTotal } from './list'
import { estimateOf, lineTotal, ownPrice, parsePrice, sumLines } from './prices'

const item = (over: Record<string, unknown>) => ({ id: String(Math.random()), name: 'Skyr', checked: false, quantity: 1, unit: null, ...over })

describe('lineTotal', () => {
  it('prefers the server line_total', () => {
    expect(lineTotal({ quantity: 2, unit: null, price: 10, line_total: 20 }, 10)).toEqual({ value: 20, estimated: false })
    expect(lineTotal({ quantity: 2, unit: null, price: null, estimated_price: 12, line_total: 24 }, null)).toEqual({ value: 24, estimated: true })
  })
  it('falls back to the shown price per piece', () => {
    expect(lineTotal({ quantity: 2, unit: null, price: 10 }, 10)).toEqual({ value: 20, estimated: false })
    expect(lineTotal({ quantity: 2, unit: null }, 8)).toEqual({ value: 16, estimated: false })
  })
  it('offer price shown beats a stale estimate total', () => {
    expect(lineTotal({ quantity: 1, unit: null, price: null, estimated_price: 30, line_total: 30 }, 12)).toEqual({ value: 12, estimated: false })
  })
  it('uses the estimate x quantity without line_total, but not for weights', () => {
    expect(lineTotal({ quantity: 3, unit: 'pcs', estimated_price: 5 }, null)).toEqual({ value: 15, estimated: true })
    expect(lineTotal({ quantity: 500, unit: 'g', estimated_price: 20 }, null)).toEqual({ value: 20, estimated: true })
    expect(lineTotal({ quantity: 1, unit: null }, null)).toBeNull()
  })
})

describe('sums', () => {
  it('flags estimates', () => {
    expect(sumLines([{ value: 10, estimated: false }, null, { value: 5, estimated: true }])).toEqual({ value: 15, estimated: true })
    expect(sumLines([{ value: 10, estimated: false }]).estimated).toBe(false)
  })
  it('group and list totals use line_total and mark estimates', () => {
    const entries = enrichItems(
      [item({ price: 10, line_total: 20, quantity: 2 }), item({ price: null, estimated_price: 5, line_total: 5 }), item({ price: 4, checked: true, line_total: 4 })],
      [],
    )
    const [g] = groupEntries(entries, 'none', 'az')
    expect(g.sum).toBe(25)
    expect(g.sumEstimated).toBe(true)
    expect(entriesTotal(entries.slice(0, 1))).toEqual({ value: 20, estimated: false })
  })
})

describe('estimateOf', () => {
  it('only without a real price; verified flag', () => {
    expect(estimateOf({ quantity: 1, unit: null, estimated_price: 5, price_source: 'verified' }, null)).toEqual({ price: 5, verified: true })
    expect(estimateOf({ quantity: 1, unit: null, estimated_price: 5, price_source: 'ai' }, null)).toEqual({ price: 5, verified: false })
    expect(estimateOf({ quantity: 1, unit: null, estimated_price: 5 }, 9)).toBeNull()
  })
})

describe('parsePrice', () => {
  it('parses danish and plain', () => {
    expect(parsePrice('12,5')).toBe(12.5)
    expect(parsePrice(' 12.50 kr')).toBe(12.5)
    expect(parsePrice('')).toBeNull()
    expect(parsePrice('abc')).toBeUndefined()
    expect(parsePrice('-3')).toBeUndefined()
  })
})

describe('sale_ended', () => {
  const ended = { quantity: 2, unit: null, price: 9, price_is_sale: true, sale_ended: true, estimated_price: 15, line_total: 30 }
  it('ignores the old sale price and uses the estimate', () => {
    expect(ownPrice(ended)).toBeNull()
    expect(estimateOf(ended, null)).toEqual({ price: 15, verified: false })
    expect(lineTotal(ended, null)).toEqual({ value: 30, estimated: true })
    expect(lineTotal({ ...ended, line_total: undefined }, null)).toEqual({ value: 30, estimated: true })
  })
  it('keeps the sale price while the sale runs', () => {
    const live = { ...ended, sale_ended: false, line_total: 18 }
    expect(ownPrice(live)).toBe(9)
    expect(estimateOf(live, 9)).toBeNull()
    expect(lineTotal(live, 9)).toEqual({ value: 18, estimated: false })
  })
  it('enrichItems drops price and tag price, keeps the old price for display, totals use the estimate', () => {
    const entries = enrichItems(
      [item({ name: 'Skyr (Lidl - 12kr)', price: 9, sale_ended: true, estimated_price: 15, line_total: 15 }), item({ price: 9, line_total: 9 })],
      [],
    )
    expect(entries[0].price).toBeNull()
    expect(entries[0].oldSalePrice).toBe(9)
    expect(entries[1].price).toBe(9)
    expect(entriesTotal(entries)).toEqual({ value: 24, estimated: true })
  })
})
