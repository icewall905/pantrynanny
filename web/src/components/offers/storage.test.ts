import { describe, expect, it } from 'vitest'
import { loadFlag, loadRecent, MAX_RECENT, pushRecent, saveFlag, saveRecent } from './storage'

describe('offer preferences', () => {
  it('keeps recent searches newest first, de-duplicated and capped', () => {
    let list: string[] = []
    for (let i = 0; i < 10; i++) list = pushRecent(list, `ord${i}`)
    list = pushRecent(list, 'ORD5')
    expect(list[0]).toBe('ORD5')
    expect(list).toHaveLength(MAX_RECENT)
    expect(list.filter((s) => s.toLowerCase() === 'ord5')).toHaveLength(1)
    expect(pushRecent(list, ' a ')).toEqual(list)
    saveRecent(list)
    expect(loadRecent()).toEqual(list)
  })

  it('survives junk in storage', () => {
    localStorage.setItem('pn.offers.recent', '{nope')
    localStorage.setItem('pn.offers.nonFood', '"yes"')
    expect(loadRecent()).toEqual([])
    expect(loadFlag('nonFood')).toBe(false)
    saveFlag('nonFood', true)
    expect(loadFlag('nonFood')).toBe(true)
  })
})
