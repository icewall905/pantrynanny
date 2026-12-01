import { beforeEach, describe, expect, it } from 'vitest'
import { QUICK_BAR_DEFAULT, getQuickBar, sanitizeQuickBar, setQuickBar, splitQuickBar } from './navItems'

describe('sanitizeQuickBar', () => {
  it('drops unknown, non-candidate and duplicate keys and keeps the order', () => {
    expect(sanitizeQuickBar(['stats', 'bogus', 'home', 'stats', 42, 'admin', 'offers'])).toEqual(['stats', 'home', 'offers'])
  })
  it('caps at four', () => {
    expect(sanitizeQuickBar(['plan', 'home', 'stats', 'activity', 'offers'])).toEqual(['plan', 'home', 'stats', 'activity'])
  })
  it('tops up to two from the defaults', () => {
    expect(sanitizeQuickBar(['plan'])).toEqual(['plan', 'inventory'])
    expect(sanitizeQuickBar(['inventory'])).toEqual(['inventory', 'shopping'])
    expect(sanitizeQuickBar('nonsense')).toEqual(['inventory', 'shopping'])
  })
  it('respects availability (e.g. assistant without AI)', () => {
    expect(sanitizeQuickBar(['assistant', 'home'], ['home', 'inventory', 'shopping'])).toEqual(['home', 'inventory'])
  })
})

describe('splitQuickBar', () => {
  it('splits around the centre button', () => {
    expect(splitQuickBar([1, 2])).toEqual([[1], [2]])
    expect(splitQuickBar([1, 2, 3])).toEqual([[1, 2], [3]])
    expect(splitQuickBar([1, 2, 3, 4])).toEqual([[1, 2], [3, 4]])
  })
})

describe('storage', () => {
  beforeEach(() => localStorage.clear())
  it('defaults, saves sanitised and resets', () => {
    expect(getQuickBar()).toEqual(QUICK_BAR_DEFAULT)
    setQuickBar(['home', 'nope' as never, 'stats'])
    expect(getQuickBar()).toEqual(['home', 'stats'])
    localStorage.setItem('pn-quickbar', '{broken')
    expect(getQuickBar()).toEqual(QUICK_BAR_DEFAULT)
    setQuickBar(null)
    expect(localStorage.getItem('pn-quickbar')).toBeNull()
  })
})
