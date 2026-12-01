import { describe, expect, it } from 'vitest'
import { convertedStock, opDelta, piecesPerPackage } from './packs'

describe('piecesPerPackage', () => {
  it('defaults to 1', () => {
    expect(piecesPerPackage(null)).toBe(1)
    expect(piecesPerPackage({ pieces_per_package: null })).toBe(1)
    expect(piecesPerPackage({ pieces_per_package: 0 })).toBe(1)
    expect(piecesPerPackage({ pieces_per_package: 5 })).toBe(5)
  })
})

describe('opDelta', () => {
  it('multiplies packs by pieces', () => {
    expect(opDelta({ type: 'add', packs: 1 }, 5)).toBe(5)
    expect(opDelta({ type: 'add', packs: 2 }, 1)).toBe(2)
    expect(opDelta({ type: 'remove', packs: 1 }, 5)).toBe(-5)
  })
  it('uses quantity as is', () => {
    expect(opDelta({ type: 'add', quantity: 3 }, 5)).toBe(3)
    expect(opDelta({ type: 'remove', quantity: 3 }, 5)).toBe(-3)
    expect(opDelta({ type: 'adjust', quantity: -2 }, 5)).toBe(-2)
    expect(opDelta({ type: 'move', quantity: 2 }, 5)).toBe(0)
  })
})

describe('convertedStock', () => {
  it('scales by new / old', () => {
    expect(convertedStock(2, null, 5)).toBe(10)
    expect(convertedStock(10, 5, null)).toBe(2)
    expect(convertedStock(3, 3, 3)).toBe(3)
    expect(convertedStock(1, 3, 4)).toBe(1.333)
  })
})
