import { describe, expect, it } from 'vitest'
import { ANTI_INFLAM_GROUPS, antiInflammatoryGroup, antiInflammatoryVeto } from './antiInflammatory'
import { classifyAisle } from './aisles'
import cases from './antiInflammatory.cases.json'

const group = (name: string, desc = '') => antiInflammatoryGroup(name, desc, classifyAisle(name))?.id ?? null

describe('anti-inflammatory filter', () => {
  it('accepts plain whole foods', () => {
    expect(group('Fersk laksestykke', '250 g')).toBe('fish')
    expect(group('Kyllingebryst', '900 g')).toBe('poultry')
    expect(group('Græsk yoghurt naturel', '1 kg')).toBe('dairy')
    expect(group('Ekstra jomfru olivenolie', '500 ml')).toBe('olive')
    expect(group('Valnødder', '200 g')).toBe('nuts')
    expect(group('Kikærter', '400 g')).toBe('legumes')
    expect(group('Havregryn', '1 kg')).toBe('grains')
    expect(group('Broccoli', '1 stk')).toBe('vegetables')
    expect(group('Blåbær', '125 g')).toBe('fruit')
    expect(group('Sukkerærter', '150 g')).toBe('vegetables')
  })

  it('rejects processed, sweet and flavoured products', () => {
    expect(group('Laks eller fiskefrikadeller')).toBeNull()
    expect(group('Kyllingepålæg')).toBeNull()
    expect(group('Skyr', 'Vanilje')).toBeNull()
    expect(group('Olivenolie', '1 l')).toBeNull()
    expect(group('Saltede mandler')).toBeNull()
    expect(group('Jordbærmarmelade')).toBeNull()
    expect(group('Hakket oksekød')).toBeNull()
    expect(antiInflammatoryVeto('Hvidløgsolie')).toBe('compound:hvidløgsolie')
  })

  it('skips non-food aisles', () => {
    expect(antiInflammatoryGroup('Laks', '', 'pets')).toBeNull()
  })

  it('matches the Android (Kotlin) classifier on every audit case', () => {
    const ids = new Set(ANTI_INFLAM_GROUPS.map((g) => g.id))
    const rows = cases as [string, string, string][]
    expect(rows.length).toBeGreaterThan(1000)
    const diffs = rows
      .map(([name, desc, kt]) => ({ name, desc, kt, ts: group(name, desc) ?? '-' }))
      .filter((c) => c.ts !== c.kt)
    expect(diffs).toEqual([])
    expect(rows.every(([, , kt]) => kt === '-' || ids.has(kt))).toBe(true)
  })
})
